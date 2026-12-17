package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.net.AtmospherePayload;
import dev.polnoch.net.LightSourcesPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.stealth.LightField;

/**
 * The picture of a round (stage 9): what the round tells its players' clients so they can draw the zone —
 *
 * <ul>
 * <li><b>the atmosphere</b> of the trial ({@link Atmosphere}: fog, sky, the colour of the lamps, the darkness, faulty
 *     lamps) when a player comes into the pavilion;</li>
 * <li><b>the sources of the light field</b> ({@link LightField}: the lamps of the hosts, spotlights, emergency lamps)
 *     when the player comes in and whenever they change, at most every {@value #SEND_EVERY} ticks — the clients light
 *     the world with them, so what a player sees is the light the visibility is counted by;</li>
 * <li><b>the emergency lights</b>: when a power section that had light loses it (the blackout, a breaker pulled down),
 *     every so many of its lamps become dim coloured point sources of the light field ({@link Atmosphere.Emergency});
 *     the power coming back puts them out.</li>
 * <li><b>the department</b> (v0.6.1, stage 24): the colour of the lamps and the sounds of the building of the department
 *     the player is in ({@link Atmosphere#departmentLight}, {@link Atmosphere#departmentSounds}), sent again when they
 *     cross into another one — looked at every {@value #DEPARTMENT_EVERY} ticks; in a doorway, out of every room, the
 *     last one stays;</li>
 * <li><b>the strips of light under the doors</b> (v0.5.1): a shut door of the Institute keeps the light of the room
 *     behind it, so where one side of a shut door is lit ({@value #STRIP_FROM} and up) and the other is much darker, a
 *     dim point of light lies on the floor of the dark side, at the door — the light that gets out under it. Only the
 *     picture: it goes to the clients with the sources of the light field (ids below zero), the visibility counts the
 *     light of the blocks as it is. Looked at every {@value #STRIPS_EVERY} ticks; the door opening or the room going
 *     dark takes it away.</li>
 * </ul>
 */
public final class RoundAtmosphere {
	/** The sources go to the clients at most this often, ticks. */
	static final int SEND_EVERY = 2;
	/** v0.6.1: which department each player is in is looked at this often, ticks. */
	static final int DEPARTMENT_EVERY = 10;
	/** v0.5.1: the strips of light under the doors are looked at this often, ticks. */
	static final int STRIPS_EVERY = 10;
	/** The lit side of a shut door has at least this block light… */
	static final int STRIP_FROM = 8;
	/** …and the dark side this much less. */
	static final int STRIP_CONTRAST = 5;
	/**
	 * How far the strip lights the floor in front of the door, blocks: the cell at the door only (smooth lighting blurs its
	 * edges into the cells round it). Two blocks lit a pool round the door, not a strip under it (the client frame
	 * {@code rooms-door-strip} of v0.5.1).
	 */
	static final double STRIP_RANGE = 1.0;
	/** The light of a strip: the light of the lit side less this, at most {@link #STRIP_MAX}. */
	static final int STRIP_LOSS = 3;
	static final int STRIP_MAX = 8;
	/** At most this many strips at once (the light the clients get is limited, net.LightSourcesPayload). */
	static final int MAX_STRIPS = 48;
	/** Sides a lamp's emergency light may shine from, the first open one wins: ceiling lamps light the floor. */
	private static final Direction[] SIDES = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP};

	private final Round round;
	/** The emergency sources of each dark section, by the section's id. */
	private final Map<String, List<Integer>> emergency = new LinkedHashMap<>();
	/** Sections that have had light in this round: only they can lose it. */
	private final Set<String> hadLight = new HashSet<>();
	private long sentChanges = -1;
	private int ticks;
	/** v0.5.1: the doors of the Institute on the map (lower halves, world positions); null until the round plays. */
	private List<BlockPos> doors;
	/** The strips of light under the doors now: the door and its light. */
	private final Map<BlockPos, Strip> strips = new LinkedHashMap<>();
	/** The next id of a strip (below zero: the ids of the light field are above it). */
	private int nextStrip = -1;
	/** Counts every change of the strips, as the light field counts its own. */
	private long stripChanges;
	private long sentStripChanges = -1;
	/** v0.6.1: the department each player was last sent ("" — none). */
	private final Map<UUID, String> sentDepartment = new HashMap<>();

	/** A strip of light under a door: its id for the clients, its level, the side of the door it lies on. */
	private record Strip(int id, int level, Direction side, Vec3 pos) {
	}

	RoundAtmosphere(Round round) {
		this.round = round;
	}

	public Atmosphere atmosphere() {
		return this.round.definition().atmosphere();
	}

	/** What a client is told about the look of the zone. */
	public AtmospherePayload payload() {
		return AtmospherePayload.of(atmosphere());
	}

	/** The sources of the round's light as a client gets them, the strips of light under the doors with them. */
	public LightSourcesPayload lights() {
		List<LightSourcesPayload.Light> strips = new ArrayList<>();

		for (Strip strip : this.strips.values()) {
			strips.add(new LightSourcesPayload.Light(strip.id(), false, strip.pos(), Vec3.ZERO, 0.0F, (float) STRIP_RANGE, strip.level(), LightField.WHITE));
		}

		return LightSourcesPayload.of(this.round.light().sources(), strips);
	}

	/** The emergency sources of a section that has lost its light (empty when it has light or has none). */
	public List<Integer> emergency(String section) {
		return List.copyOf(this.emergency.getOrDefault(section, List.of()));
	}

	/** What a player is told about the look of the zone: its lamps and its sounds those of the department they are in. */
	public AtmospherePayload payload(ServerPlayer player) {
		String department = departmentOf(player);
		this.sentDepartment.put(player.getUUID(), department);
		Optional<String> in = department.isEmpty() ? Optional.empty() : Optional.of(department);
		return payload().withDepartment(atmosphere().lightTintIn(in), atmosphere().soundsIn(in));
	}

	/** The department where the player stands; out of every room (a doorway), the one they were last sent ("" — none). */
	String departmentOf(ServerPlayer player) {
		Optional<String> department = this.round.instance().filter(instance -> player.level() == instance.level()).flatMap(instance -> {
			BlockPos origin = instance.origin();
			BlockPos feet = player.blockPosition();
			return this.round.map().departmentAt(feet.getX() - origin.getX(), feet.getY() - origin.getY(), feet.getZ() - origin.getZ());
		});
		return department.orElseGet(() -> this.sentDepartment.getOrDefault(player.getUUID(), ""));
	}

	/** A player came into the pavilion (or back into it): the look of the zone and its light. */
	void enter(ServerPlayer player) {
		PolnochNetwork.send(player, payload(player));
		PolnochNetwork.send(player, lights());
	}

	void tick() {
		this.ticks++;

		if (this.ticks % STRIPS_EVERY == 0) {
			updateStrips();
		}

		if (this.ticks % DEPARTMENT_EVERY == 0 && !(atmosphere().departmentLight().isEmpty() && atmosphere().departmentSounds().isEmpty())) {
			for (ServerPlayer player : inside()) {
				String sent = this.sentDepartment.get(player.getUUID());

				if (sent == null || !sent.equals(departmentOf(player))) {
					PolnochNetwork.send(player, payload(player));
				}
			}
		}

		if (this.ticks % SEND_EVERY != 0) {
			return;
		}

		long changes = this.round.light().changes();

		if (changes == this.sentChanges && this.stripChanges == this.sentStripChanges) {
			return;
		}

		this.sentChanges = changes;
		this.sentStripChanges = this.stripChanges;
		LightSourcesPayload payload = lights();

		for (ServerPlayer player : inside()) {
			PolnochNetwork.send(player, payload);
		}
	}

	/** The online players in the pavilion, whatever their role: the watchers see the light too. */
	private List<ServerPlayer> inside() {
		List<ServerPlayer> players = new ArrayList<>();
		this.round.instance().ifPresent(instance -> {
			for (ServerPlayer player : this.round.connectedPlayers()) {
				if (player.level() == instance.level()) {
					players.add(player);
				}
			}
		});
		return players;
	}

	/**
	 * A power section got its light or lost it ({@link RoundPower}). Lost, after it had it: its emergency lamps come on;
	 * got: they go out.
	 */
	void powerChanged(String section, List<RoundObject> lamps, boolean lit) {
		List<Integer> on = this.emergency.remove(section);

		if (on != null) {
			on.forEach(this.round.light()::remove);
		}

		if (lit) {
			this.hadLight.add(section);
			return;
		}

		Atmosphere.Emergency rule = atmosphere().emergency();

		if (!rule.on() || !this.hadLight.contains(section)) {
			return;
		}

		ServerLevel level = this.round.level();
		List<RoundObject> ordered = lamps.stream().sorted(Comparator.comparing(RoundObject::id)).toList();
		List<Integer> ids = new ArrayList<>();

		for (int i = 0; i < ordered.size(); i += rule.every()) {
			Vec3 at = lightPoint(level, ordered.get(i).pos());
			ids.add(this.round.light().addPoint(at, rule.level(), rule.range(), rule.color()).id());
		}

		this.emergency.put(section, ids);
	}

	/**
	 * Where the light of a lamp block comes from: just outside its first open side (a lamp is a solid block — a ray from
	 * inside it would see nothing).
	 */
	static Vec3 lightPoint(ServerLevel level, BlockPos lamp) {
		Vec3 middle = Vec3.atCenterOf(lamp);

		for (Direction side : SIDES) {
			BlockPos next = lamp.relative(side);

			if (level.getBlockState(next).getCollisionShape(level, next).isEmpty()) {
				return middle.add(side.getStepX() * 0.75, side.getStepY() * 0.75, side.getStepZ() * 0.75);
			}
		}

		return middle;
	}

	// --- v0.5.1: the strips of light under the doors ------------------------------------------------------

	/** The strips of light under the shut doors of the Institute, as the light on their two sides is now. */
	private void updateStrips() {
		ServerLevel level = this.round.level();

		if (this.doors == null) {
			this.doors = doors(this.round.definition().mapTemplate()).stream().map(this.round::toWorld).toList();
		}

		for (BlockPos door : this.doors) {
			Strip wanted = strip(level, door);
			Strip now = this.strips.get(door);

			if (now != null && wanted != null && now.level() == wanted.level() && now.side() == wanted.side()) {
				continue;
			}

			if (now != null) {
				this.strips.remove(door);
				this.stripChanges++;
			}

			if (wanted != null && this.strips.size() < MAX_STRIPS) {
				Vec3 at = Vec3.atBottomCenterOf(door).add(wanted.side().getStepX() * 0.62, 0.08, wanted.side().getStepZ() * 0.62);
				this.strips.put(door, new Strip(this.nextStrip--, wanted.level(), wanted.side(), at));
				this.stripChanges++;
			}
		}
	}

	/** The strip a door wants now (its source not made yet): null for an open door, or one with no light behind it. */
	static Strip strip(ServerLevel level, BlockPos door) {
		BlockState state = level.getBlockState(door);

		if (!(state.getBlock() instanceof InstituteDoorBlock) || state.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER || !InstituteDoorBlock.shut(state)) {
			return null;
		}

		Direction facing = state.getValue(DoorBlock.FACING);
		int front = level.getBrightness(LightLayer.BLOCK, door.relative(facing));
		int back = level.getBrightness(LightLayer.BLOCK, door.relative(facing.getOpposite()));
		int bright = Math.max(front, back);
		int dark = Math.min(front, back);

		if (bright < STRIP_FROM || dark > bright - STRIP_CONTRAST) {
			return null;
		}

		Direction side = front < back ? facing : facing.getOpposite();
		// The first client frame of v0.5.1 (a ward lit at 15 behind its door): at (light − 4) / 2 the cell at the door was
		// barely lighter than the dark floor round it. A light under a door is the brightest thing of a dark corridor.
		return new Strip(0, Math.min(bright - STRIP_LOSS, STRIP_MAX), side, Vec3.ZERO);
	}

	/** The strips of light under the doors now, by door (tests). */
	public Map<BlockPos, Integer> doorStrips() {
		Map<BlockPos, Integer> levels = new LinkedHashMap<>();
		this.strips.forEach((door, strip) -> levels.put(door, strip.level()));
		return levels;
	}

	/** The lower halves of the doors of the Institute on the map, in a fixed order. */
	private static List<BlockPos> doors(MapTemplate map) {
		List<BlockPos> doors = new ArrayList<>();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);

					if (state.getBlock() instanceof InstituteDoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
						doors.add(new BlockPos(x, y, z));
					}
				}
			}
		}

		return doors;
	}

	/** The round ends: the light field goes with it, and so do its emergency lamps and the strips under the doors. */
	void clear() {
		for (List<Integer> ids : this.emergency.values()) {
			ids.forEach(this.round.light()::remove);
		}

		this.emergency.clear();
		this.hadLight.clear();
		this.strips.clear();
		this.doors = null;
		this.stripChanges++;
		this.sentChanges = -1;
		this.sentStripChanges = -1;
		this.sentDepartment.clear();
	}
}
