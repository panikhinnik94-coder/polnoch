package dev.polnoch.client.atmosphere;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import dev.polnoch.client.fx.FxSettings;

/**
 * Faulty lamps (stage 9): a share of the lit lamps of the zone ({@code atmosphere.flicker}) stutter now and then — out
 * for a few ticks, on, out again — the way a worn tube does. It is the client's own picture: the lamp's block goes out
 * in this client's world only for those ticks and its light with it, so the room really darkens; the server, and so the
 * visibility of the players, never knows. Which lamps are faulty and when they stutter comes from their place and the
 * game time, so every player of a round sees the same lamps fail at the same moments.
 *
 * <p>The server's word wins: a lamp the server changes (the power of its section, a blackout) is left as the server
 * sent it ({@code ClientLevelMixin}). «Без мерцания» ({@link FxSettings#noFlicker()}) turns faulty lamps off — they
 * just burn.
 */
public final class LampFlicker {
	/** How far from the player lamps are looked for, blocks. */
	private static final int RANGE = 20;
	/** The lamps around are looked for again this often, ticks. */
	private static final int SCAN_EVERY = 20;
	/** A faulty lamp's cycle, ticks: it stutters in the first {@value #BAD_TICKS} of it. */
	private static final int CYCLE = 140;
	private static final int BAD_TICKS = 18;

	/** Faulty lamps near the player, by position: the state they burn in. */
	private static final Map<BlockPos, BlockState> FAULTY = new HashMap<>();
	/** Lamps this client has put out: the state it put them out in. */
	private static final Map<BlockPos, BlockState> OUT = new HashMap<>();
	private static int ticks;
	private static int flickers;
	/** The client test makes more lamps faulty than the zone does (−1: the zone's share). */
	private static float forcedShare = -1.0F;

	private LampFlicker() {
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(LampFlicker::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			FAULTY.clear();
			OUT.clear();
		});
	}

	/** How many times a lamp went out (the client test: lamps flicker, and not with «без мерцания»). */
	public static int flickers() {
		return flickers;
	}

	/** Faulty lamps near the player now. */
	public static int faulty() {
		return FAULTY.size();
	}

	/** Lamps this client has put out now. */
	public static int out() {
		return OUT.size();
	}

	/** The client test: so many of the lamps are faulty (−1: the zone's own share). The lamps are looked for again. */
	public static void forceShare(float share) {
		forcedShare = share;
		FAULTY.clear();
		ticks = 0;
	}

	/** The server set this block: its word wins, a lamp put out here is not lit again by this client. */
	public static void serverSet(BlockPos pos) {
		if (!OUT.isEmpty()) {
			OUT.remove(pos);
		}

		if (!FAULTY.isEmpty()) {
			FAULTY.remove(pos);
		}
	}

	private static void tick(Minecraft client) {
		ClientLevel level = client.level;

		if (level == null || client.player == null || client.isPaused()) {
			return;
		}

		boolean on = ClientZone.inside(client) && !FxSettings.noFlicker() && ClientZone.atmosphere().flicker() > 0.0F;

		if (!on) {
			restoreAll(level);
			FAULTY.clear();
			return;
		}

		if (++ticks % SCAN_EVERY == 1) {
			scan(level, client.player.blockPosition(), forcedShare >= 0.0F ? forcedShare : ClientZone.atmosphere().flicker());
		}

		long time = level.getGameTime();

		for (Map.Entry<BlockPos, BlockState> lamp : FAULTY.entrySet()) {
			BlockPos pos = lamp.getKey();
			boolean dark = dark(pos, time);
			BlockState out = OUT.get(pos);

			if (dark && out == null) {
				BlockState current = level.getBlockState(pos);

				if (current == lamp.getValue()) {
					BlockState off = current.setValue(BlockStateProperties.LIT, false);
					level.setBlock(pos, off, Block.UPDATE_ALL);
					OUT.put(pos.immutable(), off);
					flickers++;
				}
			} else if (!dark && out != null) {
				restore(level, pos, out, lamp.getValue());
			}
		}

		// Lamps that are no longer faulty near the player (it walked away) burn again.
		Iterator<Map.Entry<BlockPos, BlockState>> it = OUT.entrySet().iterator();

		while (it.hasNext()) {
			Map.Entry<BlockPos, BlockState> entry = it.next();

			if (!FAULTY.containsKey(entry.getKey())) {
				BlockState current = level.getBlockState(entry.getKey());

				if (current == entry.getValue()) {
					level.setBlock(entry.getKey(), current.setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
				}

				it.remove();
			}
		}
	}

	/** Whether a faulty lamp is out at this tick: stutters in a bad stretch of its cycle, its own for each lamp. */
	static boolean dark(BlockPos pos, long time) {
		long hash = mix(pos.asLong());
		long phase = Math.floorMod(time + (hash & 0x3FF), CYCLE);

		if (phase >= BAD_TICKS) {
			return false;
		}

		// Out, on, out-out, on, out-out-out...: a pattern of the lamp's own.
		long bits = hash >>> 20;
		return (bits >>> phase & 1L) == 1L;
	}

	/**
	 * The lamps around the player. v0.6.3 (Issue #24): over the sections of the chunks, and only those whose palette holds
	 * a lit lamp — the box of 41 × 13 × 41 blocks was read block by block, a lookup in two maps each, once a second.
	 */
	private static void scan(ClientLevel level, BlockPos around, float share) {
		FAULTY.entrySet().removeIf(entry -> entry.getKey().distManhattan(around) > RANGE * 3);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int minX = around.getX() - RANGE;
		int maxX = around.getX() + RANGE;
		int minY = around.getY() - 6;
		int maxY = around.getY() + 6;
		int minZ = around.getZ() - RANGE;
		int maxZ = around.getZ() + RANGE;

		for (int chunkX = minX >> 4; chunkX <= maxX >> 4; chunkX++) {
			for (int chunkZ = minZ >> 4; chunkZ <= maxZ >> 4; chunkZ++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);

				if (chunk == null) {
					continue;
				}

				LevelChunkSection[] sections = chunk.getSections();
				int bottom = chunk.getMinY() >> 4;

				for (int sectionY = minY >> 4; sectionY <= maxY >> 4; sectionY++) {
					int index = sectionY - bottom;

					if (index < 0 || index >= sections.length) {
						continue;
					}

					LevelChunkSection section = sections[index];

					if (section == null || section.hasOnlyAir() || !section.maybeHas(LampFlicker::lamp)) {
						continue;
					}

					for (int y = Math.max(minY, sectionY << 4); y <= Math.min(maxY, (sectionY << 4) + 15); y++) {
						for (int z = Math.max(minZ, chunkZ << 4); z <= Math.min(maxZ, (chunkZ << 4) + 15); z++) {
							for (int x = Math.max(minX, chunkX << 4); x <= Math.min(maxX, (chunkX << 4) + 15); x++) {
								BlockState state = section.getBlockState(x & 15, y & 15, z & 15);

								if (!lamp(state)) {
									continue;
								}

								pos.set(x, y, z);

								if (!FAULTY.containsKey(pos) && !OUT.containsKey(pos) && faulty(pos, share)) {
									FAULTY.put(pos.immutable(), state);
								}
							}
						}
					}
				}
			}
		}
	}

	/** A lit lamp: it gives light and can go out. */
	private static boolean lamp(BlockState state) {
		return state.getLightEmission() > 0 && state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT);
	}

	/** Whether the lamp at this place is one of the faulty ones (the same answer on every client). */
	static boolean faulty(BlockPos pos, float share) {
		return (mix(pos.asLong() * 31L + 7L) & 0xFFFF) < share * 0x10000;
	}

	private static void restore(ClientLevel level, BlockPos pos, BlockState out, BlockState lit) {
		BlockState current = level.getBlockState(pos);

		if (current == out) {
			level.setBlock(pos, lit, Block.UPDATE_ALL);
		}

		OUT.remove(pos);
	}

	private static void restoreAll(ClientLevel level) {
		for (Map.Entry<BlockPos, BlockState> entry : OUT.entrySet()) {
			BlockState current = level.getBlockState(entry.getKey());

			if (current == entry.getValue()) {
				level.setBlock(entry.getKey(), current.setValue(BlockStateProperties.LIT, true), Block.UPDATE_ALL);
			}
		}

		OUT.clear();
	}

	private static long mix(long value) {
		long z = value + 0x9E3779B97F4A7C15L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
