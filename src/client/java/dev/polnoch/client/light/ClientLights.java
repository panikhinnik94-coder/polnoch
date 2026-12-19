package dev.polnoch.client.light;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.longs.Long2ByteMap;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.net.LightSourcesPayload;
import dev.polnoch.stealth.LightField;

/**
 * Dynamic light on the client (stage 9): the sources of the round's light field ({@link LightField} — the lamp of
 * Доктор Шелест, spotlights, emergency lamps), as the server sends them ({@link LightSourcesPayload}), light the world
 * the way the server counts the visibility by: a point source gives its level at itself and one less per block, a
 * cone its level anywhere in its cone and range, and only where the ray from the source to the middle of the block is
 * clear (the same blocks that stop it on the server).
 *
 * <p>The light goes where the game takes the light of a block from ({@code LightCoordsUtil.BrightnessGetter}, mixin
 * {@code BrightnessGetterMixin}): terrain and entities are lit as by a lamp block, in the game's own lighting, with
 * Sodium as without it. When a source moves, the sections whose light changed are built again. The map of lit blocks
 * is computed on the client thread whenever the sources change and read by the threads that build the sections.
 *
 * <p>v0.6.3 (Issue #24, «займись плотно оптимизацией»): a moving lamp is computed without an object per block of its
 * cube, and its rays read each block once ({@link Occluders}: the same test as {@code level.clip}, over the same blocks,
 * the shapes kept for the computation) — the lamp of Доктор Шелест asked the level for a block at every step of a ray
 * per lit block, ten times a second.
 */
public final class ClientLights {
	/** The lit blocks are computed again at most this often, ticks (Доктор Шелест's lamp moves every tick). */
	private static final int RECOMPUTE_EVERY = 2;
	/** A moved source is computed again only if it moved this far or turned this much: the rest is not seen. */
	private static final double MOVE_EPSILON = 0.2;
	private static final double TURN_EPSILON = 0.03;

	private static volatile List<LightSourcesPayload.Light> sources = List.of();
	private static volatile Long2ByteMap lit = new Long2ByteOpenHashMap();
	private static final Map<Integer, Computed> COMPUTED = new HashMap<>();
	private static boolean dirty;
	private static int ticks;
	private static int computes;

	private ClientLights() {
	}

	/** The lit blocks of one source, and the place and direction they were computed for. */
	private record Computed(LightSourcesPayload.Light light, Long2ByteMap blocks) {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(LightSourcesPayload.TYPE, (payload, context) -> {
			sources = payload.sources();
			dirty = true;
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			sources = List.of();
			COMPUTED.clear();
			lit = new Long2ByteOpenHashMap();
		});
		ClientTickEvents.END_CLIENT_TICK.register(ClientLights::tick);
	}

	/** The sources as the server last sent them. */
	public static List<LightSourcesPayload.Light> sources() {
		return sources;
	}

	/** How many blocks the sources light now (the client test checks the lamp lights the corridor). */
	public static int litBlocks() {
		return lit.size();
	}

	/** How many times the lit blocks were computed (the client test waits for a change). */
	public static int computes() {
		return computes;
	}

	/** The dynamic light of a block, 0–15. Safe from any thread. */
	public static int at(BlockPos pos) {
		Long2ByteMap map = lit;
		return map.isEmpty() ? 0 : map.get(pos.asLong());
	}

	/**
	 * The packed light of a block with the dynamic light in it (the mixin of the game's brightness getter): the brighter
	 * of the block light and the sources'; the sky light as it is.
	 */
	public static int withDynamicLight(BlockAndLightGetter level, BlockPos pos, int packed) {
		Long2ByteMap map = lit;

		if (map.isEmpty()) {
			return packed;
		}

		int dynamic = map.get(pos.asLong());

		if (dynamic <= 0 || dynamic <= LightCoordsUtil.block(packed)) {
			return packed;
		}

		return LightCoordsUtil.pack(dynamic, LightCoordsUtil.sky(packed));
	}

	/**
	 * How much of a coloured light (not white: an emergency lamp) is at a point, 0..1, and its colour — the world's
	 * post effect tints the picture with it.
	 */
	public static float tint(Vec3 at, int[] color) {
		ClientLevel level = Minecraft.getInstance().level;
		float best = 0.0F;

		if (level == null) {
			return 0.0F;
		}

		for (LightSourcesPayload.Light light : sources) {
			if ((light.color() & 0xFFFFFF) == LightField.WHITE || light.cone()) {
				continue;
			}

			double distance = light.pos().distanceTo(at);

			if (distance >= light.range()) {
				continue;
			}

			float near = (float) (1.0 - distance / light.range());

			if (near > best && new Occluders(level).clear(light.pos(), at)) {
				best = near;
				color[0] = light.color() & 0xFFFFFF;
			}
		}

		return best;
	}

	private static void tick(Minecraft client) {
		if (client.level == null) {
			return;
		}

		if (++ticks % RECOMPUTE_EVERY != 0 || !dirty) {
			return;
		}

		dirty = false;
		recompute(client.level);
	}

	/** The lit blocks of every source, the ones that did not move taken as they were; the changed sections rebuilt. */
	static void recompute(ClientLevel level) {
		List<LightSourcesPayload.Light> now = sources;
		Map<Integer, Computed> kept = new HashMap<>();

		for (LightSourcesPayload.Light light : now) {
			Computed before = COMPUTED.get(light.id());

			if (before != null && same(before.light(), light)) {
				kept.put(light.id(), before);
			} else {
				kept.put(light.id(), new Computed(light, light(level, light)));
			}
		}

		COMPUTED.clear();
		COMPUTED.putAll(kept);
		Long2ByteOpenHashMap merged = new Long2ByteOpenHashMap();

		for (Computed computed : kept.values()) {
			for (Long2ByteMap.Entry entry : computed.blocks().long2ByteEntrySet()) {
				byte level2 = entry.getByteValue();

				if (level2 > merged.get(entry.getLongKey())) {
					merged.put(entry.getLongKey(), level2);
				}
			}
		}

		Long2ByteMap before = lit;
		lit = merged;
		computes++;
		rebuild(before, merged);
	}

	private static boolean same(LightSourcesPayload.Light a, LightSourcesPayload.Light b) {
		return a.cone() == b.cone() && a.level() == b.level() && Math.abs(a.range() - b.range()) < 1.0e-3 && Math.abs(a.halfAngle() - b.halfAngle()) < 1.0e-3
				&& a.pos().distanceToSqr(b.pos()) < MOVE_EPSILON * MOVE_EPSILON && a.direction().distanceToSqr(b.direction()) < TURN_EPSILON * TURN_EPSILON;
	}

	/** The blocks one source lights, with their light, by the rules of the server's light field. */
	static Long2ByteMap light(ClientLevel level, LightSourcesPayload.Light light) {
		Long2ByteOpenHashMap blocks = new Long2ByteOpenHashMap();
		double range = light.range();
		int reach = (int) Math.ceil(range);
		Vec3 source = light.pos();
		BlockPos centre = BlockPos.containing(source);
		double cos = Math.cos(Math.toRadians(light.halfAngle()));
		Vec3 direction = light.direction();
		Occluders occluders = new Occluders(level);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

		for (int dx = -reach; dx <= reach; dx++) {
			for (int dy = -reach; dy <= reach; dy++) {
				for (int dz = -reach; dz <= reach; dz++) {
					int x = centre.getX() + dx;
					int y = centre.getY() + dy;
					int z = centre.getZ() + dz;
					// The middle of the block, from the source (no object made for a block that is not lit).
					double mx = x + 0.5 - source.x;
					double my = y + 0.5 - source.y;
					double mz = z + 0.5 - source.z;
					double distance = Math.sqrt(mx * mx + my * my + mz * mz);

					if (distance > range) {
						continue;
					}

					int value;

					if (light.cone()) {
						if (distance > 1.0e-6 && (mx * direction.x + my * direction.y + mz * direction.z) / distance < cos) {
							continue;
						}

						value = light.level();
					} else {
						value = light.level() - (int) Math.floor(distance);
					}

					pos.set(x, y, z);

					// Inside a solid block the light is never read: the faces take it from the air in front of them.
					if (value <= 0 || occluders.state(pos).isSolidRender()) {
						continue;
					}

					if (occluders.clear(source, new Vec3(x + 0.5, y + 0.5, z + 0.5))) {
						blocks.put(pos.asLong(), (byte) Math.min(LightField.FULL, value));
					}
				}
			}
		}

		return blocks;
	}

	/**
	 * v0.6.3: what stands in the way of the light, for one computation: the blocks and their shapes as the rays meet them,
	 * each read from the level once. {@link #clear} is the server's test ({@code LightField}: {@code level.clip} with the
	 * shapes of collision and no fluids, the hit within 5 cm of the place not counting), over the same blocks in the same
	 * order ({@link BlockGetter#traverseBlocks}).
	 */
	private static final class Occluders {
		private final ClientLevel level;
		private final Long2ObjectOpenHashMap<BlockState> states = new Long2ObjectOpenHashMap<>();
		private final Long2ObjectOpenHashMap<VoxelShape> shapes = new Long2ObjectOpenHashMap<>();
		private Vec3 from;
		private Vec3 to;

		Occluders(ClientLevel level) {
			this.level = level;
		}

		BlockState state(BlockPos pos) {
			long key = pos.asLong();
			BlockState state = this.states.get(key);

			if (state == null) {
				state = this.level.getBlockState(pos);
				this.states.put(key, state);
			}

			return state;
		}

		private VoxelShape shape(BlockPos pos) {
			long key = pos.asLong();
			VoxelShape shape = this.shapes.get(key);

			if (shape == null) {
				shape = state(pos).getCollisionShape(this.level, pos, CollisionContext.empty());
				this.shapes.put(key, shape);
			}

			return shape;
		}

		/** Whether nothing solid stands between the source and the place. */
		boolean clear(Vec3 from, Vec3 to) {
			this.from = from;
			this.to = to;
			BlockHitResult hit = BlockGetter.traverseBlocks(from, to, this, Occluders::hit, occluders -> null);
			return hit == null || hit.getLocation().distanceTo(from) >= from.distanceTo(to) - 0.05;
		}

		private static BlockHitResult hit(Occluders occluders, BlockPos pos) {
			VoxelShape shape = occluders.shape(pos);
			return shape.isEmpty() ? null : shape.clip(occluders.from, occluders.to, pos);
		}
	}

	/** The sections where the light changed are built again. */
	private static void rebuild(Long2ByteMap before, Long2ByteMap after) {
		LongSet sections = new LongOpenHashSet();
		collect(before, after, sections);
		collect(after, before, sections);
		Minecraft minecraft = Minecraft.getInstance();

		for (long section : sections) {
			minecraft.levelExtractor.setSectionDirty(SectionPos.x(section), SectionPos.y(section), SectionPos.z(section));
		}
	}

	private static void collect(Long2ByteMap from, Long2ByteMap other, LongSet sections) {
		for (Long2ByteMap.Entry entry : from.long2ByteEntrySet()) {
			long key = entry.getLongKey();

			if (other.get(key) != entry.getByteValue()) {
				sections.add(SectionPos.asLong(SectionPos.blockToSectionCoord(BlockPos.getX(key)), SectionPos.blockToSectionCoord(BlockPos.getY(key)),
						SectionPos.blockToSectionCoord(BlockPos.getZ(key))));
			}
		}
	}

	/** Everything lit is dark again (the client test: «before» the light). */
	public static void clear() {
		sources = List.of();
		dirty = true;
	}
}
