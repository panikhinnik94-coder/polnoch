package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.Motion;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.institute.FloorMarkBlock;
import dev.polnoch.institute.InstituteEnums;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.MapObject;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.objective.UseResult;
import dev.polnoch.prop.GurneyBlock;
import dev.polnoch.prop.Gurneys;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.Exposure;
import dev.polnoch.stealth.LightField;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Sight;
import dev.polnoch.stealth.block.LockerBlock;
import dev.polnoch.trap.BearTrapBlock;
import dev.polnoch.trap.DoorBellBlock;
import dev.polnoch.trap.DoorSpringBlock;
import dev.polnoch.trap.MotionSensorBlock;
import dev.polnoch.trap.NoiseBookBlock;
import dev.polnoch.trap.SignalDollBlock;
import dev.polnoch.trap.TrapDefinition;
import dev.polnoch.trap.TrapKind;
import dev.polnoch.trap.TripwireBlock;
import dev.polnoch.trap.WallPhoneBlock;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The traps of a round. Stage 6 hung the tripwires — «растяжки»; stage 7 brings the rest of the Bible's traps, each with
 * the numbers of its file ({@link TrapDefinition}, content type {@code trap}).
 *
 * <ul>
 * <li>How many: the trial says it per kind ({@code tripwires}, {@code threat.traps.<kind>}: base + per_player ×
 *     players), the difficulty of the round multiplies it ({@link DifficultyDefinition#traps}); the round picks the
 *     places by its seed.</li>
 * <li>Where: a map names places of its own for a kind — objects {@code trap_<kind>_<n>} ({@link #PLACE_PREFIX}); a map
 *     without them lends the places it has: a bear trap or gas stands in a tripwire's place, a firecracker hangs on a
 *     tripwire's line, a doll sits at a point enemies search, a bell hangs over a plain door.</li>
 * <li>Tripwire: a player in play whose feet go into the wire, walking or running, sets it off: the bottles clatter
 *     ({@link NoiseKind#TRIPWIRE}, the noise is the player's, so enemies come) and the wire falls. Crouching or crawling
 *     over it, or a jump, does not; a slide takes it along. Cut with a silent hold.</li>
 * <li>Firecracker («хлопушка»): a wire like the tripwire, but the bang ({@link NoiseKind#TRAP}) is louder and stuns the
 *     one who set it off — {@code stun_seconds} slowed and in the dark.</li>
 * <li>Bear trap («капкан»): steel jaws on the floor. Feet in them: they snap shut ({@code damage_percent}, a noise) and
 *     hold the player where they stand — until a teammate opens them (a hold on the trap or on the player), or the player
 *     picks them open with a lock pick ({@code lockpick_seconds}), or — v0.5.1, the playtest of v0.5.0: nobody is stuck
 *     for good — works them apart alone with bare hands, three times as long as a teammate takes and loud
 *     ({@code self_release_seconds}, a rattle of {@code struggle_noise} every half second). An enemy that grabs the
 *     player tears them out. An armed trap is sprung harmlessly by a brick or a bottle thrown on it (a loud clang: the
 *     snap's noise, the thrower's) or by hand with the hands key, slowly and quietly ({@code hands_seconds}).</li>
 * <li>Gas: a valve on a pipe. A player within {@code range} lets it out: a hiss, and for {@code seconds} a cloud of
 *     {@code radius} clouds everyone in it ({@code cloud_seconds}, like the trial's gas). Turned shut in time with a hold,
 *     it stays quiet. Its look and colours are stage 9's business.</li>
 * <li>Signal doll: screams ({@code noise}) when a player walks up within {@code range}, or creeps up crouching within
 *     {@code crouch_range}; then it is quiet for {@code cooldown_seconds}. A hold silences it for good.</li>
 * <li>Bell: rings over its door every time the door opens (the noise is that of the nearest player). A hold takes it
 *     down.</li>
 * </ul>
 * v0.6.4 (stage 24, «свои ловушки больницы») — the hospital's own, on places of its map only:
 * <ul>
 * <li>Tray («поднос с инструментами на краю каталки»): a gurney with a tray of instruments on its edge. Brushed by a player
 *     upright, vaulted over, pushed — or shoved out of an enemy's way, or tipped over —, it clatters to the floor
 *     ({@code noise}; the noise of the player who did it, or of nobody). Taken off by hand, the hands key, it is quiet
 *     ({@code hands_seconds}).</li>
 * <li>Spring door («дверь на пружине»): a spring over a door. Opened, the door creaks as the spring stretches, and once
 *     nobody stands in it any more — {@code seconds} after it was opened — it slams shut by itself ({@code noise}, the
 *     noise of whoever opened it). Closed by hand in time, it stays quiet; unhooked with a hold, it is a door again.</li>
 * <li>Motion sensor («датчик движения»): under the ceiling, looking out of its wall. Whoever moves in front of it within
 *     {@code range} ({@code crouch_range} creeping; right under it nothing) gets its lamp lit over them — a source of
 *     {@link LightField#FULL} light reaching {@code radius} in the round's light field, so the enemies see them — until it
 *     has seen nothing move for {@code seconds}. Its wire cut with a hold, it is dark for good.</li>
 * <li>Phone («телефон на посту»): a wall phone of a post rings when a player walks up within {@code range}
 *     ({@code crouch_range} creeping): {@code noise} every two seconds for {@code seconds}, and the nearest calm enemy
 *     within {@code radius} comes running to it; then it is quiet for {@code cooldown_seconds}. The receiver taken off its
 *     hook (a hold) stops it ringing for good.</li>
 * <li>Doll locker («шкаф с сигнальной куклой внутри»): a locker of the map with a rag doll in it — its leg shows from under
 *     the door. Whoever hides there sets it screaming ({@code noise}): the hiding place gives them away (as if an enemy had
 *     seen them get in); quiet for {@code cooldown_seconds} after. Taken out by hand from outside, the hands key, it is
 *     a locker again ({@code hands_seconds}).</li>
 * </ul>
 * Stage 17, the archive's own: a book with a clapper («книга-шумелка») lies on the floor by a rack or a table; a foot on it,
 * walking or running, sets it off — a bang ({@code noise}, the noise of that player), then it lies open and harmless. Crept
 * over or jumped, it stays shut; a hold eases the clapper out. The Librarian leaves more of them behind her ({@link #drop}).
 *
 * <p>v0.6.5 (stage 24, «...а иногда и обратить против врага»): some traps work on enemies too.
 * <ul>
 * <li>An armed bear trap holds an enemy whose feet land in its jaws for {@code enemy_seconds} (it snaps: the noise is
 *     nobody's) and is spent. A calm enemy steps round an armed bear trap ({@link #enemiesStepRound}), as round a snare it
 *     sees; one that rushes — chasing, running to a noise, fleeing — runs straight into it. Lead a chase over it.</li>
 * <li>Gas clouds an enemy too: in the cloud it loses everyone at once (as in the smoke of «Туман») and goes at half its
 *     speed, until {@code enemy_seconds} after its last breath.</li>
 * <li>A firecracker's wire, which a calm enemy steps over, goes off under one that rushes: the bang stuns it for
 *     {@code stun_seconds} (it only slows «Громила»).</li>
 * </ul>
 * «Эхо» of the second level shows traps as it shows snares ({@link #isTrap}). Every trap set off and disarmed counts in
 * the results («Ловушки») and goes onto the round's bus ({@link EventKind#TRAP}, {@link EventKind#TRAP_DISARMED}) —
 * the threat director feels it. v0.6.4: the test bots ask what a careful player keeps out of ({@link #avoided}), where
 * they go low ({@link #wary}) and what hangs over a door they open ({@link #overDoor}).
 */
public final class Traps {
	/** Feet this far above the floor of the trap's block are over it (a jump). */
	static final double CLEAR_HEIGHT = 0.4;
	/** A bear trap catches feet this close (across) to the middle of its block. */
	static final double JAWS = 0.45;
	/** A caught player drifting farther than this from the jaws is put back. */
	static final double HOLD_SLACK = 0.3;
	/** The player this close to a door when it opens is the one its bell rings for. */
	static final double BELL_REACH = 3.5;
	/** v0.6.4: a player's middle this near (along x and z) to the middle of a gurney brushes it: the tray goes. */
	static final double TRAY_TOUCH = 0.9;
	/** v0.6.4: who is this near a tray that fell (the gurney moved) set it off. */
	static final double TRAY_REACH = 2.5;
	/** v0.6.4: right under a motion sensor, nearer than this along the floor, it sees nothing. */
	static final double SENSOR_BLIND = 1.0;
	/** v0.6.4: a motion sensor looks this many degrees to either side of where its wall faces... */
	static final double SENSOR_HALF_ANGLE = 60.0;
	/** ...and this many blocks down. */
	static final double SENSOR_DEPTH = 6.0;
	/** v0.6.4: a phone rings every so many ticks while it rings. */
	static final int RING_EVERY = 40;
	/** v0.6.4: how many enemies a phone calls. */
	static final int PHONE_CALLS = 1;
	/**
	 * v0.6.4: the margin round a trap's reach a careful walker keeps — half the diagonal of a cell and a little: whatever
	 * point of a cell outside the margin a body is on, it is out of the reach (tools/maplib.py, {@code TRAP_ZONE_MARGIN}).
	 */
	static final double CAREFUL_MARGIN = 0.75;
	/** v0.6.4: half the diagonal of a cell, a hair over (for the zones a careful walker keeps out of). */
	static final double CELL_HALF_DIAGONAL = 0.71;
	/** The gas clouds whoever is in it every so many ticks. */
	static final int GAS_EVERY = 10;
	/** v0.6.5: an enemy's feet this close (across) to the middle of an armed bear trap are in its jaws. */
	static final double ENEMY_JAWS = 0.5;
	/** v0.6.5: an enemy that breathed gas goes at this part of its speed. */
	static final double GAS_ENEMY_SLOW = 0.5;
	/** v0.6.5: players this near hear what a trap did to an enemy (a line over the hotbar). */
	static final double ENEMY_NEWS = 24.0;
	/**
	 * Map objects named {@code trap_<kind>_<n>} are places for traps of that kind (v0.6.4: {@code <n>} a number — so
	 * {@code trap_doll_locker_1} is no place of a doll).
	 */
	public static final String PLACE_PREFIX = "trap_";
	private static final long SEED_SALT = 0x5452495057495245L;
	/** The modifiers that keep a caught player's feet in the jaws. */
	private static final Identifier CAUGHT = Polnoch.id("bear_trap");
	/** v0.5.1: a thrown thing landing this close (across) to the middle of an armed bear trap springs it. */
	static final double SPRING_REACH = 0.9;
	/** ...and no farther above or below the floor of its block. */
	static final double SPRING_HEIGHT = 1.2;
	/** v0.5.1: jaws worked apart alone rattle every so many ticks. */
	static final int STRUGGLE_EVERY = 10;
	/**
	 * v0.5.1: the key of the hands (the inventory key, closed in a round — ClientGear sends it held): the hint shows it as
	 * the player has it bound.
	 */
	static final String HANDS_KEY = "key.inventory";

	private final Round round;
	/** Every block of a hung wire → its wire (the blocks of its whole line). */
	private final Map<BlockPos, Wire> wires = new HashMap<>();
	/** The traps of stage 7 that stand in one block, by their block in the world. */
	private final Map<BlockPos, Trap> traps = new LinkedHashMap<>();
	private final Map<TrapKind, Integer> placed = new EnumMap<>(TrapKind.class);
	/** v0.6.4: the doors a bell or a spring hangs over (a door carries one of them, not both). */
	private final Set<BlockPos> trappedDoors = new HashSet<>();
	private int hung;
	private int triggered;
	private int disarmed;
	/** v0.6.5: enemies a trap took out — held in jaws, gassed, stunned by a firecracker. */
	private int turned;

	Traps(Round round) {
		this.round = round;
	}

	// --- Setting up -----------------------------------------------------------------------------------------

	/** Hangs and sets the round's traps. Called once, when the map is placed and before the players come in. */
	void setUp(int players) {
		DifficultyDefinition difficulty = this.round.difficulty();
		MapTemplate map = this.round.map();
		Random random = new Random(this.round.seed() ^ SEED_SALT);
		List<List<BlockPos>> lines = new ArrayList<>(map.tripwires());
		Collections.shuffle(lines, random);
		int wires = Math.min(difficulty.traps(this.round.definition().tripwiresFor(players)), lines.size());

		for (List<BlockPos> place : lines.subList(0, wires)) {
			hang(place.stream().map(this.round::toWorld).toList(), axisOf(map, place), Optional.empty());
		}

		if (wires > 0) {
			Polnoch.LOGGER.info("Round #{}: {} tripwire(s) hung of {} places", this.round.id(), wires, lines.size());
		}

		// What is left of the tripwires' places the other traps may take.
		List<List<BlockPos>> spare = new ArrayList<>(lines.subList(wires, lines.size()));

		for (TrapKind kind : TrapKind.values()) {
			int count = difficulty.traps(this.round.definition().trapsFor(kind, players));

			if (count <= 0) {
				continue;
			}

			Optional<TrapDefinition> definition = ContentManager.TRAP.get(Polnoch.id(kind.id()));

			if (definition.isEmpty()) {
				Polnoch.LOGGER.warn("Round #{}: no file for traps of kind {}; none set", this.round.id(), kind.id());
				continue;
			}

			List<Place> places = places(kind, map, spare);
			Collections.shuffle(places, random);
			int set = 0;

			for (Place place : places) {
				if (set >= count) {
					break;
				}

				if (put(kind, definition.get(), place)) {
					set++;
					spare.removeIf(line -> line.contains(place.cells().getFirst()));
				}
			}

			Polnoch.LOGGER.info("Round #{}: {} trap(s) of kind {} set of {} places", this.round.id(), set, kind.id(), places.size());
		}
	}

	/**
	 * A place for a trap of {@code kind}, relative to the map: its block (a firecracker: the blocks of its line), which way
	 * it faces, and the door of a bell.
	 */
	record Place(List<BlockPos> cells, Direction facing, Direction.Axis axis, Optional<BlockPos> door) {
	}

	/** The places the map has for traps of {@code kind}: its own objects, otherwise what it lends. */
	private List<Place> places(TrapKind kind, MapTemplate map, List<List<BlockPos>> spare) {
		List<Place> places = new ArrayList<>();
		String prefix = PLACE_PREFIX + kind.id() + "_";

		for (MapObject object : map.objects().values()) {
			if (object.id().startsWith(prefix) && isNumber(object.id().substring(prefix.length()))) {
				place(kind, map, object.pos()).ifPresent(places::add);
			}
		}

		if (!places.isEmpty()) {
			return places;
		}

		switch (kind) {
			case BEAR_TRAP, GAS -> {
				for (List<BlockPos> line : spare) {
					place(kind, map, line.get(line.size() / 2)).ifPresent(places::add);
				}
			}
			case FIRECRACKER -> {
				for (List<BlockPos> line : spare) {
					places.add(new Place(line, Direction.NORTH, axisOf(map, line), Optional.empty()));
				}
			}
			case DOLL -> {
				for (BlockPos point : map.searchPoints()) {
					place(kind, map, point).ifPresent(places::add);
				}
			}
			case BELL -> {
				for (BlockPos door : doors(map)) {
					bellOver(map, door).ifPresent(places::add);
				}
			}
			// v0.6.4: the hospital's own traps stand only where a map names places for them.
			default -> {
			}
		}

		return places;
	}

	private static boolean isNumber(String text) {
		return !text.isEmpty() && text.chars().allMatch(Character::isDigit);
	}

	/**
	 * A place at one cell of the map: a bell (v0.6.4: and a door spring) takes the wall it hangs on over its door, a doll
	 * faces away from the nearest wall (so do the wall's motion sensor and phone); v0.6.4: a tray takes a gurney of the map,
	 * a doll locker a locker (its lower half), facing as they face.
	 */
	private static Optional<Place> place(TrapKind kind, MapTemplate map, BlockPos cell) {
		if (kind == TrapKind.TRAY || kind == TrapKind.DOLL_LOCKER) {
			if (!inside(map, cell)) {
				return Optional.empty();
			}

			BlockState state = map.getState(cell.getX(), cell.getY(), cell.getZ());

			if (kind == TrapKind.TRAY && state.getBlock() instanceof GurneyBlock) {
				return Optional.of(new Place(List.of(cell), state.getValue(GurneyBlock.FACING), Direction.Axis.X, Optional.empty()));
			}

			if (kind == TrapKind.DOLL_LOCKER && state.getBlock() instanceof LockerBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER) {
				return Optional.of(new Place(List.of(cell), state.getValue(DoorBlock.FACING), Direction.Axis.X, Optional.empty()));
			}

			return Optional.empty();
		}

		if (kind == TrapKind.BELL || kind == TrapKind.SPRING_DOOR) {
			for (Direction toWall : Direction.Plane.HORIZONTAL) {
				BlockPos door = cell.relative(toWall).below(2);

				if (isSolid(map, cell.relative(toWall)) && isDoor(map, door)) {
					return Optional.of(new Place(List.of(cell), toWall.getOpposite(), Direction.Axis.X, Optional.of(door)));
				}
			}

			return Optional.empty();
		}

		Direction facing = Direction.NORTH;

		for (Direction toWall : Direction.Plane.HORIZONTAL) {
			if (isSolid(map, cell.relative(toWall))) {
				facing = toWall.getOpposite();
				break;
			}
		}

		return Optional.of(new Place(List.of(cell), facing, axisOf(map, List.of(cell)), Optional.empty()));
	}

	/** The lower halves of the map's plain doors (no lock), in a fixed order. */
	private static List<BlockPos> doors(MapTemplate map) {
		List<BlockPos> doors = new ArrayList<>();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);

					if (state.getBlock() instanceof InstituteDoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
							&& state.getValue(InstituteDoorBlock.LOCK) == DoorLock.NONE) {
						doors.add(new BlockPos(x, y, z));
					}
				}
			}
		}

		return doors;
	}

	/** Over a door, on the wall above it, on one side or the other: the first side with air. */
	private static Optional<Place> bellOver(MapTemplate map, BlockPos door) {
		BlockPos wall = door.above(2);

		if (!isSolid(map, wall)) {
			return Optional.empty();
		}

		Direction facing = map.getState(door.getX(), door.getY(), door.getZ()).getValue(DoorBlock.FACING);

		for (Direction side : List.of(facing, facing.getOpposite())) {
			BlockPos cell = wall.relative(side);

			if (inside(map, cell) && map.getState(cell.getX(), cell.getY(), cell.getZ()).isAir()) {
				return Optional.of(new Place(List.of(cell), side, Direction.Axis.X, Optional.of(door)));
			}
		}

		return Optional.empty();
	}

	/** Sets a trap of {@code kind} at a place of the map. False when its blocks are taken in the world. */
	private boolean put(TrapKind kind, TrapDefinition definition, Place place) {
		List<BlockPos> cells = place.cells().stream().map(this.round::toWorld).toList();
		ServerLevel level = this.round.level();

		for (BlockPos pos : cells) {
			if (!fits(kind, level, pos, place.facing()) || this.wires.containsKey(pos) || this.traps.containsKey(pos)) {
				return false;
			}
		}

		Optional<BlockPos> door = place.door().map(this.round::toWorld);

		if (door.isPresent() && (this.trappedDoors.contains(door.get()) || Doors.lock(level, door.get()).orElse(DoorLock.NONE) != DoorLock.NONE)) {
			// v0.6.4: a door carries one bell or one spring, and a door the round locked or boarded (by its seed) none.
			return false;
		}

		if (kind == TrapKind.FIRECRACKER) {
			hang(cells, place.axis(), Optional.of(definition));
		} else {
			set(kind, definition, cells.getFirst(), place.facing(), door);
		}

		return true;
	}

	/**
	 * v0.6.4: whether the world has room for a trap of {@code kind} at {@code pos}: air for most; a gurney without a tray
	 * for a tray; for a doll locker, the lower half of a locker with a free floor (or only a mark on it) in front.
	 */
	private boolean fits(TrapKind kind, ServerLevel level, BlockPos pos, Direction facing) {
		BlockState state = level.getBlockState(pos);
		return switch (kind) {
			case TRAY -> state.getBlock() instanceof GurneyBlock && !state.getValue(GurneyBlock.TRAY);
			case DOLL_LOCKER -> {
				BlockPos front = pos.relative(facing);
				BlockState there = level.getBlockState(front);
				yield state.getBlock() instanceof LockerBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
						&& (there.isAir() || there.getBlock() instanceof FloorMarkBlock) && !this.traps.containsKey(front);
			}
			default -> state.isAir();
		};
	}

	/** Hangs a wire (a tripwire, or a firecracker's when {@code firecracker} is given) on blocks of the world. */
	private void hang(List<BlockPos> line, Direction.Axis axis, Optional<TrapDefinition> firecracker) {
		BlockState state = (firecracker.isPresent() ? PolnochBlocks.FIRECRACKER : PolnochBlocks.TRIPWIRE).defaultBlockState()
				.setValue(TripwireBlock.AXIS, axis);
		Wire wire = new Wire(List.copyOf(line), firecracker);

		for (BlockPos pos : line) {
			this.round.level().setBlock(pos, state, Block.UPDATE_CLIENTS);
			this.wires.put(pos, wire);
		}

		this.hung++;
		firecracker.ifPresent(definition -> this.placed.merge(TrapKind.FIRECRACKER, 1, Integer::sum));
	}

	/**
	 * Sets a trap that stands in one block of the world. v0.6.4: a tray goes onto the gurney there; a doll locker keeps the
	 * locker as it is and lays the doll's leg on the floor in front of it.
	 */
	private Trap set(TrapKind kind, TrapDefinition definition, BlockPos pos, Direction facing, Optional<BlockPos> door) {
		ServerLevel level = this.round.level();
		BlockState state = switch (kind) {
			case BEAR_TRAP -> PolnochBlocks.BEAR_TRAP.defaultBlockState();
			case GAS -> PolnochBlocks.GAS_VALVE.defaultBlockState();
			case DOLL -> PolnochBlocks.SIGNAL_DOLL.defaultBlockState().setValue(SignalDollBlock.FACING, facing);
			case BELL -> PolnochBlocks.DOOR_BELL.defaultBlockState().setValue(DoorBellBlock.FACING, facing);
			case TRAY -> level.getBlockState(pos).getBlock() instanceof GurneyBlock ? level.getBlockState(pos).setValue(GurneyBlock.TRAY, true) : null;
			case SPRING_DOOR -> PolnochBlocks.DOOR_SPRING.defaultBlockState().setValue(DoorSpringBlock.FACING, facing);
			case MOTION_SENSOR -> PolnochBlocks.MOTION_SENSOR.defaultBlockState().setValue(MotionSensorBlock.FACING, facing);
			case PHONE -> PolnochBlocks.WALL_PHONE.defaultBlockState().setValue(WallPhoneBlock.FACING, facing);
			case DOLL_LOCKER -> null;
			case NOISE_BOOK -> PolnochBlocks.NOISE_BOOK.defaultBlockState().setValue(NoiseBookBlock.FACING, facing);
			case FIRECRACKER -> throw new IllegalArgumentException("a firecracker hangs on a wire");
		};

		if (state != null) {
			level.setBlock(pos, state, Block.UPDATE_CLIENTS);
		}

		BlockPos mark = null;

		if (kind == TrapKind.DOLL_LOCKER) {
			// The doll's leg out from under the locker's door: the top of its mark is the locker's side.
			mark = pos.relative(facing);
			level.setBlock(mark, PolnochBlocks.FLOOR_MARK.defaultBlockState().setValue(FloorMarkBlock.MARK, InstituteEnums.FloorMark.DOLL)
					.setValue(FloorMarkBlock.FACING, facing.getOpposite()), Block.UPDATE_CLIENTS);
		}

		Trap trap = new Trap(kind, definition, pos, door.orElse(null), facing, mark);

		if (trap.door != null) {
			trap.doorShut = doorShut(trap.door);
			this.trappedDoors.add(trap.door);
		}

		this.traps.put(pos, trap);
		this.hung++;
		this.placed.merge(kind, 1, Integer::sum);
		return trap;
	}

	/**
	 * Sets a trap of {@code kind} at a block of the world, whatever the trial says (the menagerie's gallery, tests): a
	 * firecracker hangs across the block, a bell (v0.6.4: a door spring) needs the lower half of its door; v0.6.4: a tray
	 * needs the gurney at {@code pos}, a doll locker the lower half of the locker there (facing as it faces). Empty when the
	 * kind has no file.
	 */
	public Optional<Trap> setAt(TrapKind kind, BlockPos pos, Direction facing, Optional<BlockPos> door) {
		Optional<TrapDefinition> definition = ContentManager.TRAP.get(Polnoch.id(kind.id()));

		if (definition.isEmpty()) {
			return Optional.empty();
		}

		if (kind == TrapKind.FIRECRACKER) {
			hang(List.of(pos), facing.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X, definition);
			return Optional.empty();
		}

		return Optional.of(set(kind, definition.get(), pos, facing, door));
	}

	/**
	 * The way a wire runs. A line of several blocks runs along itself; a single block hangs across the way in: behind a
	 * door it runs along the wall the door is in, otherwise between the two walls it touches.
	 */
	static Direction.Axis axisOf(MapTemplate map, List<BlockPos> place) {
		if (place.size() > 1) {
			return place.get(0).getX() != place.get(1).getX() ? Direction.Axis.X : Direction.Axis.Z;
		}

		BlockPos cell = place.getFirst();
		boolean doorNorthSouth = isDoor(map, cell.north()) || isDoor(map, cell.south());
		boolean doorWestEast = isDoor(map, cell.west()) || isDoor(map, cell.east());

		if (doorNorthSouth != doorWestEast) {
			return doorNorthSouth ? Direction.Axis.X : Direction.Axis.Z;
		}

		boolean wallsWestEast = isSolid(map, cell.west()) && isSolid(map, cell.east());
		boolean wallsNorthSouth = isSolid(map, cell.north()) && isSolid(map, cell.south());
		return wallsNorthSouth && !wallsWestEast ? Direction.Axis.Z : Direction.Axis.X;
	}

	private static boolean inside(MapTemplate map, BlockPos pos) {
		return pos.getX() >= 0 && pos.getY() >= 0 && pos.getZ() >= 0 && pos.getX() < map.sizeX() && pos.getY() < map.sizeY() && pos.getZ() < map.sizeZ();
	}

	private static boolean isDoor(MapTemplate map, BlockPos pos) {
		return inside(map, pos) && map.getState(pos.getX(), pos.getY(), pos.getZ()).getBlock() instanceof InstituteDoorBlock;
	}

	private static boolean isSolid(MapTemplate map, BlockPos pos) {
		return inside(map, pos) && map.getState(pos.getX(), pos.getY(), pos.getZ()).canOcclude();
	}

	// --- Every tick -------------------------------------------------------------------------------------------

	/** Every tick of the playing state: whoever walks into a trap sets it off; a caught player stays caught. */
	void tick() {
		if (!this.wires.isEmpty()) {
			tickWires();
		}

		if (this.traps.isEmpty()) {
			return;
		}

		int now = this.round.playTicks();

		for (Trap trap : List.copyOf(this.traps.values())) {
			switch (trap.kind) {
				case BEAR_TRAP -> tickBearTrap(trap);
				case GAS -> tickGas(trap, now);
				case DOLL -> tickDoll(trap, now);
				case BELL -> tickBell(trap);
				case TRAY -> tickTray(trap);
				case SPRING_DOOR -> tickSpring(trap, now);
				case MOTION_SENSOR -> tickSensor(trap, now);
				case PHONE -> tickPhone(trap, now);
				case DOLL_LOCKER -> tickDollLocker(trap, now);
				case NOISE_BOOK -> tickBook(trap);
				case FIRECRACKER -> {
				}
			}
		}
	}

	private void tickWires() {
		for (ServerPlayer player : this.round.playersInReach()) {
			BlockPos feet = player.blockPosition();
			Wire wire = this.wires.get(feet);

			if (wire == null || player.getY() - feet.getY() > CLEAR_HEIGHT || careful(player)) {
				continue;
			}

			trigger(player, feet, wire);
		}

		// v0.6.5: a firecracker's wire goes off under an enemy that rushes on; a calm one steps over it, as over a tripwire.
		for (EnemyBrain brain : this.round.enemies().brains()) {
			Vec3 at = brain.mob().position();
			BlockPos feet = BlockPos.containing(at);
			Wire wire = this.wires.get(feet);

			if (wire == null || wire.firecracker().isEmpty() || !brain.rushing() || at.y - feet.getY() > CLEAR_HEIGHT) {
				continue;
			}

			bang(brain, feet, wire);
		}
	}

	/** v0.6.5: an enemy rushing on ran into a firecracker's wire: the bang, and it is stunned. */
	private void bang(EnemyBrain brain, BlockPos at, Wire wire) {
		remove(wire);
		TrapDefinition definition = wire.firecracker().orElseThrow();
		Vec3 where = Vec3.atCenterOf(at);
		ServerLevel level = this.round.level();
		Sfx.play(level, at, Sfx.FIRECRACKER_BANG, SoundSource.BLOCKS);
		level.sendParticles(ParticleTypes.EXPLOSION, where.x, where.y, where.z, 1, 0.0, 0.0, 0.0, 0.0);
		level.sendParticles(ParticleTypes.SMOKE, where.x, where.y, where.z, 12, 0.3, 0.2, 0.3, 0.02);
		noise(Optional.empty(), definition.noiseRadius(), where);
		brain.stun(definition.stunTicks());
		turnedOn(brain, TrapKind.FIRECRACKER, where, "message.polnoch.trap.firecracker.enemy");
	}

	/** v0.6.5: a trap took an enemy out: counted, told to the players near, logged. */
	private void turnedOn(EnemyBrain brain, TrapKind kind, Vec3 where, String message) {
		this.turned++;
		Component name = brain.mob().getDisplayName();

		for (ServerPlayer player : this.round.playersInReach()) {
			if (player.position().distanceTo(where) <= ENEMY_NEWS) {
				this.round.actionBar(player, Component.translatable(message, name));
			}
		}

		Polnoch.LOGGER.info("Round #{}: a {} at {} took enemy {} out", this.round.id(), kind.id(), BlockPos.containing(where).toShortString(), brain.kind());
	}

	/** Crouching or crawling: the player lifts the wire over themselves or steps over it. A slide takes it along. */
	private boolean careful(ServerPlayer player) {
		Optional<BodyState> body = this.round.body(player.getUUID()).map(Body::state);

		if (body.map(state -> state.motion() == Motion.SLIDE).orElse(false)) {
			return false;
		}

		Pose pose = player.getPose();
		return body.map(BodyState::prone).orElse(false) || player.isShiftKeyDown() || pose == Pose.CROUCHING || pose == Pose.SWIMMING;
	}

	private void trigger(ServerPlayer player, BlockPos at, Wire wire) {
		remove(wire);
		this.triggered++;
		Vec3 where = Vec3.atCenterOf(at);
		ServerLevel level = this.round.level();

		if (wire.firecracker().isPresent()) {
			TrapDefinition definition = wire.firecracker().get();
			Sfx.play(level, at, Sfx.FIRECRACKER_BANG, SoundSource.BLOCKS);
			level.sendParticles(ParticleTypes.EXPLOSION, where.x, where.y, where.z, 1, 0.0, 0.0, 0.0, 0.0);
			level.sendParticles(ParticleTypes.SMOKE, where.x, where.y, where.z, 12, 0.3, 0.2, 0.3, 0.02);
			this.round.noise(player, NoiseKind.TRAP, definition.noiseRadius(), where);
			int ticks = definition.stunTicks();
			player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, ticks, 3, false, false, true));
			player.addEffect(new MobEffectInstance(MobEffects.DARKNESS, ticks, 0, false, false, true));
			this.round.actionBar(player, Component.translatable("message.polnoch.trap.firecracker.triggered"));
			setOff(TrapKind.FIRECRACKER, player, where);
			return;
		}

		Sfx.play(level, at, Sfx.TRIPWIRE_CLATTER, SoundSource.BLOCKS);
		this.round.noise(player, NoiseKind.TRIPWIRE, where);
		this.round.actionBar(player, Component.translatable("message.polnoch.tripwire.triggered"));
		this.round.post(new TrialEvent(EventKind.TRAP, "tripwire", Optional.of(player.getUUID()), Optional.of(where), -1));
		Polnoch.LOGGER.info("Round #{}: {} set off a tripwire at {}", this.round.id(), player.getName().getString(), at.toShortString());
	}

	private void remove(Wire wire) {
		ServerLevel level = this.round.level();

		for (BlockPos pos : wire.line()) {
			this.wires.remove(pos);
			BlockState state = level.getBlockState(pos);

			if (state.is(PolnochBlocks.TRIPWIRE) || state.is(PolnochBlocks.FIRECRACKER)) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
		}
	}

	/** A trap went off: the event for the bus (the director, the record), the log. */
	private void setOff(TrapKind kind, ServerPlayer player, Vec3 where) {
		setOff(kind, Optional.of(player), where);
	}

	/** v0.6.4: a trap went off, maybe with nobody to blame (an enemy shoved a gurney, opened a spring door). */
	private void setOff(TrapKind kind, Optional<ServerPlayer> player, Vec3 where) {
		this.round.post(new TrialEvent(EventKind.TRAP, kind.id(), player.map(ServerPlayer::getUUID), Optional.of(where), -1));
		Polnoch.LOGGER.info("Round #{}: {} set off a {} at {}", this.round.id(), player.map(who -> who.getName().getString()).orElse("nobody"), kind.id(),
				BlockPos.containing(where).toShortString());
	}

	/** v0.6.4: a trap's noise, the player's when there is one, otherwise nobody's (the enemies still hear it). */
	private void noise(Optional<ServerPlayer> player, double radius, Vec3 where) {
		if (radius <= 0) {
			return;
		}

		this.round.noise(where, NoiseKind.TRAP, radius, player.map(ServerPlayer::getUUID));
	}

	/** v0.6.4: counted once in the results however often it goes off (a spring door, a sensor, a phone, a doll in a locker). */
	private void countOnce(Trap trap) {
		if (!trap.setOff) {
			trap.setOff = true;
			this.triggered++;
		}
	}

	// --- The bear trap ----------------------------------------------------------------------------------------

	private void tickBearTrap(Trap trap) {
		if (trap.caught != null) {
			holdCaught(trap);
			return;
		}

		if (!trap.armed) {
			return;
		}

		Vec3 middle = Vec3.atBottomCenterOf(trap.pos);

		for (ServerPlayer player : this.round.playersInReach()) {
			double dx = player.getX() - middle.x;
			double dz = player.getZ() - middle.z;
			double above = player.getY() - trap.pos.getY();

			if (dx * dx + dz * dz > JAWS * JAWS || above > CLEAR_HEIGHT || above < -0.5 || !this.round.onFeet(player.getUUID())
					|| caught(player.getUUID()).isPresent() || grabbed(player)) {
				continue;
			}

			snap(trap, player);
			return;
		}

		// v0.6.5: an enemy whose feet land in the jaws (a calm one steps round the trap; one that rushes does not).
		for (EnemyBrain brain : this.round.enemies().brains()) {
			Vec3 feet = brain.mob().position();
			double dx = feet.x - middle.x;
			double dz = feet.z - middle.z;
			double above = feet.y - trap.pos.getY();

			if (dx * dx + dz * dz > ENEMY_JAWS * ENEMY_JAWS || above > CLEAR_HEIGHT || above < -0.5 || brain.immobilized()) {
				continue;
			}

			snap(trap, brain);
			return;
		}
	}

	/** v0.6.5: the jaws shut on an enemy: they hold it for {@code enemy_seconds}, and the trap is spent. */
	private void snap(Trap trap, EnemyBrain brain) {
		trap.armed = false;
		this.traps.remove(trap.pos);
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(trap.pos);

		if (state.is(PolnochBlocks.BEAR_TRAP)) {
			level.setBlock(trap.pos, state.setValue(BearTrapBlock.OPEN, false), Block.UPDATE_CLIENTS);
		}

		Vec3 where = Vec3.atBottomCenterOf(trap.pos);
		Sfx.play(level, trap.pos, Sfx.BEARTRAP_SNAP, SoundSource.BLOCKS);
		level.sendParticles(ParticleTypes.CRIT, where.x, where.y + 0.3, where.z, 12, 0.3, 0.2, 0.3, 0.1);
		noise(Optional.empty(), trap.definition.noiseRadius(), where);
		brain.immobilize(trap.definition.enemyTicks());
		turnedOn(brain, TrapKind.BEAR_TRAP, where, "message.polnoch.trap.bear_trap.enemy");
	}

	private void snap(Trap trap, ServerPlayer player) {
		trap.armed = false;
		trap.caught = player.getUUID();
		this.triggered++;
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(trap.pos);

		if (state.is(PolnochBlocks.BEAR_TRAP)) {
			level.setBlock(trap.pos, state.setValue(BearTrapBlock.OPEN, false), Block.UPDATE_CLIENTS);
		}

		Vec3 where = Vec3.atBottomCenterOf(trap.pos);
		Sfx.play(level, trap.pos, Sfx.BEARTRAP_SNAP, SoundSource.BLOCKS);
		this.round.hurt(player, trap.definition.damagePercent().orElse(0.0));
		this.round.noise(player, NoiseKind.TRAP, trap.definition.noiseRadius(), where);
		feet(player, true);
		this.round.actionBar(player, Component.translatable("message.polnoch.trap.bear_trap.caught"));
		setOff(TrapKind.BEAR_TRAP, player, where);
	}

	/** Keeps the caught player in the jaws; lets go when they are out of play, down, or torn out by an enemy. */
	private void holdCaught(Trap trap) {
		Optional<ServerPlayer> player = this.round.player(trap.caught);

		if (player.isEmpty() || !this.round.onFeet(trap.caught) || grabbed(player.get()) || Round.ghost(player.get())) {
			letGo(trap, player);
			return;
		}

		ServerPlayer held = player.get();
		Vec3 jaws = Vec3.atBottomCenterOf(trap.pos);

		if (held.position().distanceTo(jaws) > HOLD_SLACK) {
			held.teleport(new TeleportTransition(this.round.level(), jaws, Vec3.ZERO, held.getYRot(), held.getXRot(), TeleportTransition.DO_NOTHING));
		}
	}

	/** The jaws let go of their player (freed, or out of play): the trap is spent. */
	private void letGo(Trap trap, Optional<ServerPlayer> player) {
		trap.caught = null;
		this.traps.remove(trap.pos);
		player.ifPresent(held -> feet(held, false));
	}

	/** An enemy holds the player (it tears them out of a trap). */
	private boolean grabbed(ServerPlayer player) {
		return this.round.body(player.getUUID()).map(body -> body.state().grabbed()).orElse(false);
	}

	/** Takes the speed and the jump of the feet in the jaws away, or gives them back. */
	private static void feet(ServerPlayer player, boolean caught) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		AttributeInstance jump = player.getAttribute(Attributes.JUMP_STRENGTH);

		for (AttributeInstance attribute : new AttributeInstance[] {speed, jump}) {
			if (attribute == null) {
				continue;
			}

			attribute.removeModifier(CAUGHT);

			if (caught) {
				attribute.addOrUpdateTransientModifier(new AttributeModifier(CAUGHT, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			}
		}
	}

	/** Opens the jaws on their player: a teammate did, or the player with a lock pick. */
	private void free(Trap trap, ServerPlayer by) {
		if (trap.caught == null || this.traps.get(trap.pos) != trap) {
			return;
		}

		Optional<ServerPlayer> player = this.round.player(trap.caught);
		letGo(trap, player);
		this.disarmed++;
		ServerLevel level = this.round.level();
		Sfx.play(level, trap.pos, Sfx.BEARTRAP_OPEN, SoundSource.BLOCKS);
		level.setBlock(trap.pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		player.ifPresent(freed -> this.round.actionBar(freed, Component.translatable("message.polnoch.trap.bear_trap.freed", by.getName())));

		if (player.map(freed -> freed != by).orElse(false)) {
			this.round.actionBar(by, Component.translatable("message.polnoch.trap.bear_trap.freed_other", player.get().getName()));
			this.round.creditTask(by.getUUID());
		}

		this.round.post(new TrialEvent(EventKind.TRAP_DISARMED, TrapKind.BEAR_TRAP.id(), Optional.of(by.getUUID()),
				Optional.of(Vec3.atBottomCenterOf(trap.pos)), -1));
	}

	// --- Gas ----------------------------------------------------------------------------------------------------

	private void tickGas(Trap trap, int now) {
		Vec3 valve = Vec3.atBottomCenterOf(trap.pos);

		if (trap.armed) {
			double range = trap.definition.range().orElse(1.5);

			for (ServerPlayer player : this.round.playersInReach()) {
				if (this.round.onFeet(player.getUUID()) && player.position().distanceTo(valve) <= range) {
					letOut(trap, player, now);
					return;
				}
			}

			return;
		}

		if (now > trap.cloudUntil) {
			this.traps.remove(trap.pos);
			return;
		}

		ServerLevel level = this.round.level();
		double radius = trap.definition.radius().orElse(3.0);
		Vec3 cloud = valve.add(0, 1.0, 0);

		if (now % 4 == 0) {
			level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cloud.x, cloud.y - 0.5, cloud.z, 3, radius * 0.4, 0.4, radius * 0.4, 0.005);
			level.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR, cloud.x, cloud.y, cloud.z, 6, radius * 0.5, 0.6, radius * 0.5, 0.0);
		}

		if (now % GAS_EVERY != 0) {
			return;
		}

		double seconds = trap.definition.cloudSeconds().orElse(8.0);

		for (ServerPlayer player : this.round.playersInReach()) {
			if (player.position().add(0, 1.0, 0).distanceTo(cloud) <= radius) {
				this.round.gear().cloud(player, seconds);
			}
		}

		// v0.6.5: an enemy in the cloud loses everyone at once, and goes slowly while it breathes it and a while after.
		for (EnemyBrain brain : this.round.enemies().brains()) {
			if (brain.mob().position().add(0, 1.0, 0).distanceTo(cloud) > radius) {
				continue;
			}

			brain.slow(GAS_ENEMY_SLOW, trap.definition.enemyTicks());

			if (trap.gassed.add(brain.mob().getId())) {
				brain.blind();
				turnedOn(brain, TrapKind.GAS, valve, "message.polnoch.trap.gas.enemy");
			}
		}
	}

	private void letOut(Trap trap, ServerPlayer player, int now) {
		trap.armed = false;
		trap.cloudUntil = now + trap.definition.cloudTicks();
		this.triggered++;
		Vec3 where = Vec3.atBottomCenterOf(trap.pos);
		Sfx.play(this.round.level(), trap.pos, Sfx.GAS_HISS, SoundSource.BLOCKS);
		this.round.noise(player, NoiseKind.TRAP, trap.definition.noiseRadius(), where);
		this.round.actionBar(player, Component.translatable("message.polnoch.trap.gas.triggered"));
		setOff(TrapKind.GAS, player, where);
	}

	// --- The signal doll ------------------------------------------------------------------------------------------

	private void tickDoll(Trap trap, int now) {
		if (!trap.armed || now < trap.quietUntil) {
			return;
		}

		Vec3 doll = Vec3.atBottomCenterOf(trap.pos);
		double walk = trap.definition.range().orElse(3.0);
		double crouch = trap.definition.crouchRange().orElse(1.25);

		for (ServerPlayer player : this.round.playersInReach()) {
			double dx = player.getX() - doll.x;
			double dz = player.getZ() - doll.z;
			double reach = careful(player) ? crouch : walk;

			if (Math.abs(player.getY() - doll.y) < 2.0 && dx * dx + dz * dz <= reach * reach && this.round.onFeet(player.getUUID())) {
				scream(trap, player, now);
				return;
			}
		}
	}

	private void scream(Trap trap, ServerPlayer player, int now) {
		trap.quietUntil = now + trap.definition.cooldownTicks();

		if (!trap.setOff) {
			trap.setOff = true;
			this.triggered++;
		}

		Vec3 where = Vec3.atBottomCenterOf(trap.pos).add(0, 0.4, 0);
		ServerLevel level = this.round.level();
		Sfx.play(level, trap.pos, Sfx.DOLL_SCREAM, SoundSource.BLOCKS);
		this.round.noise(player, NoiseKind.TRAP, trap.definition.noiseRadius(), where);
		this.round.actionBar(player, Component.translatable("message.polnoch.trap.doll.triggered"));
		setOff(TrapKind.DOLL, player, where);
	}

	// --- The bell over a door -------------------------------------------------------------------------------------

	private void tickBell(Trap trap) {
		if (!trap.armed || trap.door == null) {
			return;
		}

		BlockState door = this.round.level().getBlockState(trap.door);

		if (!(door.getBlock() instanceof InstituteDoorBlock)) {
			return;
		}

		boolean shut = doorShut(trap.door);

		if (trap.doorShut && !shut) {
			nearestTo(Vec3.atCenterOf(trap.door), BELL_REACH).ifPresent(player -> ring(trap, player));
		}

		trap.doorShut = shut;
	}

	private boolean doorShut(BlockPos door) {
		BlockState state = this.round.level().getBlockState(door);
		return !(state.getBlock() instanceof InstituteDoorBlock) || InstituteDoorBlock.opening(state) == DoorOpening.CLOSED;
	}

	private void ring(Trap trap, ServerPlayer player) {
		if (!trap.setOff) {
			trap.setOff = true;
			this.triggered++;
		}

		Vec3 where = Vec3.atCenterOf(trap.pos);
		ServerLevel level = this.round.level();
		Sfx.play(level, trap.pos, Sfx.BELL_RING, SoundSource.BLOCKS);
		this.round.noise(player, NoiseKind.TRAP, trap.definition.noiseRadius(), where);
		this.round.actionBar(player, Component.translatable("message.polnoch.trap.bell.triggered"));
		setOff(TrapKind.BELL, player, where);
	}

	private Optional<ServerPlayer> nearestTo(Vec3 pos, double reach) {
		ServerPlayer nearest = null;
		double best = reach;

		for (ServerPlayer player : this.round.playersInReach()) {
			double distance = player.position().distanceTo(pos);

			if (distance <= best) {
				best = distance;
				nearest = player;
			}
		}

		return Optional.ofNullable(nearest);
	}

	// --- Stage 17: the book with a clapper ------------------------------------------------------------------------

	private void tickBook(Trap trap) {
		if (!trap.armed) {
			return;
		}

		for (ServerPlayer player : this.round.playersInReach()) {
			if (!player.blockPosition().equals(trap.pos) || player.getY() - trap.pos.getY() > CLEAR_HEIGHT || careful(player)
					|| !this.round.onFeet(player.getUUID())) {
				continue;
			}

			// It bangs shut and lies open: nothing more to go off.
			trap.armed = false;
			this.triggered++;
			ServerLevel level = this.round.level();
			BlockState state = level.getBlockState(trap.pos);

			if (state.getBlock() instanceof NoiseBookBlock) {
				level.setBlock(trap.pos, state.setValue(NoiseBookBlock.SPRUNG, true), Block.UPDATE_CLIENTS);
			}

			Vec3 where = Vec3.atBottomCenterOf(trap.pos).add(0.0, 0.2, 0.0);
			Sfx.play(level, trap.pos, Sfx.ARCHIVE_BOOK, SoundSource.BLOCKS);
			this.round.noise(player, NoiseKind.TRAP, trap.definition.noiseRadius(), where);
			this.round.actionBar(player, Component.translatable("message.polnoch.trap.noise_book.triggered"));
			setOff(TrapKind.NOISE_BOOK, player, where);
			return;
		}
	}

	/**
	 * Stage 17: an enemy leaves a trap behind it (the Librarian, her books). It is no trap the round set: it does not count
	 * among those hung at the start. False when the kind has no file.
	 */
	public boolean drop(TrapKind kind, BlockPos pos, Direction facing) {
		Optional<TrapDefinition> definition = ContentManager.TRAP.get(Polnoch.id(kind.id()));

		if (definition.isEmpty() || this.traps.containsKey(pos)) {
			return false;
		}

		set(kind, definition.get(), pos.immutable(), facing, Optional.empty());
		this.hung--;
		this.placed.merge(kind, -1, Integer::sum);
		return true;
	}

	// --- v0.6.4: the tray on a gurney ---------------------------------------------------------------------------

	private void tickTray(Trap trap) {
		if (!trap.armed) {
			return;
		}

		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(trap.pos);

		if (!(state.getBlock() instanceof GurneyBlock) || !state.getValue(GurneyBlock.TRAY)) {
			// The gurney went (pushed, shoved out of an enemy's way, tipped over): the tray fell where it stood.
			clatter(trap, nearestTo(Vec3.atCenterOf(trap.pos), TRAY_REACH));
			return;
		}

		Vec3 middle = Vec3.atBottomCenterOf(trap.pos);

		for (ServerPlayer player : this.round.playersInReach()) {
			double above = player.getY() - trap.pos.getY();

			if (Math.abs(player.getX() - middle.x) > TRAY_TOUCH || Math.abs(player.getZ() - middle.z) > TRAY_TOUCH || above < -0.5 || above > 1.2
					|| careful(player) || !this.round.onFeet(player.getUUID())) {
				continue;
			}

			// Brushed upright, or vaulted over: the tray slides off the sheet on the far side.
			level.setBlock(trap.pos, state.setValue(GurneyBlock.TRAY, false), Block.UPDATE_CLIENTS);
			Direction away = Gurneys.away(trap.pos, player.position());
			BlockPos fall = trap.pos.relative(away);

			if (level.getBlockState(fall).isAir() && level.getBlockState(fall.below()).isFaceSturdy(level, fall.below(), Direction.UP)) {
				level.setBlock(fall, Gurneys.spilled(fall), Block.UPDATE_CLIENTS);
			}

			clatter(trap, Optional.of(player));
			return;
		}
	}

	private void clatter(Trap trap, Optional<ServerPlayer> player) {
		trap.armed = false;
		this.traps.remove(trap.pos);
		this.triggered++;
		Vec3 where = Vec3.atCenterOf(trap.pos);
		Sfx.play(this.round.level(), trap.pos, Sfx.TRAY_CLATTER, SoundSource.BLOCKS);
		noise(player, trap.definition.noiseRadius(), where);
		player.ifPresent(who -> this.round.actionBar(who, Component.translatable("message.polnoch.trap.tray.triggered")));
		setOff(TrapKind.TRAY, player, where);
	}

	// --- v0.6.4: the spring over a door ---------------------------------------------------------------------------

	private void tickSpring(Trap trap, int now) {
		if (!trap.armed || trap.door == null || !(this.round.level().getBlockState(trap.door).getBlock() instanceof InstituteDoorBlock)) {
			return;
		}

		boolean shut = doorShut(trap.door);

		if (trap.doorShut && !shut) {
			// Opened: the spring stretches with a creak — the warning — and will pull the door back.
			trap.openedAt = now;
			trap.by = nearestTo(Doors.centre(trap.door), BELL_REACH).map(ServerPlayer::getUUID).orElse(null);
			Sfx.play(this.round.level(), trap.pos, Sfx.SPRING_CREAK, SoundSource.BLOCKS);
		}

		trap.doorShut = shut;

		if (shut || now - trap.openedAt < trap.definition.durationTicks() || inDoorway(trap.door)) {
			return;
		}

		ServerLevel level = this.round.level();
		Doors.set(level, trap.door, DoorOpening.CLOSED);
		trap.doorShut = true;
		Vec3 where = Doors.centre(trap.door);
		Sfx.play(level, where, Sfx.DOOR_SLAM, SoundSource.BLOCKS);
		Optional<ServerPlayer> player = Optional.ofNullable(trap.by).flatMap(this.round::player).or(() -> nearestTo(where, BELL_REACH * 2));
		noise(player, trap.definition.noiseRadius(), where);
		countOnce(trap);
		player.ifPresent(who -> this.round.actionBar(who, Component.translatable("message.polnoch.trap.spring_door.triggered")));
		setOff(TrapKind.SPRING_DOOR, player, where);
	}

	/** Somebody — a player or an enemy — stands in the doorway: the spring waits. */
	private boolean inDoorway(BlockPos door) {
		AABB doorway = new AABB(door).expandTowards(0.0, 1.0, 0.0);
		return !this.round.level().getEntitiesOfClass(LivingEntity.class, doorway, LivingEntity::isAlive).isEmpty();
	}

	// --- v0.6.4: the motion sensor --------------------------------------------------------------------------------

	private void tickSensor(Trap trap, int now) {
		if (!trap.armed) {
			return;
		}

		if (trap.lightId >= 0 && now >= trap.cloudUntil) {
			lightOff(trap);
		}

		Vec3 eye = sensorEye(trap);
		double range = trap.definition.range().orElse(6.0);
		double creep = trap.definition.crouchRange().orElse(1.5);

		for (ServerPlayer player : this.round.playersInReach()) {
			if (!this.round.onFeet(player.getUUID()) || !moving(player) || !sees(trap, eye, player.position(), careful(player) ? creep : range)) {
				continue;
			}

			if (!clear(eye, player.getEyePosition()) && !clear(eye, player.position().add(0.0, 0.3, 0.0))) {
				continue;
			}

			trap.cloudUntil = now + trap.definition.durationTicks();

			if (trap.lightId < 0) {
				lightOn(trap, player);
			}

			return;
		}
	}

	/** Where the sensor looks from: a little out of its box. */
	private static Vec3 sensorEye(Trap trap) {
		return Vec3.atCenterOf(trap.pos).add(trap.facing.getStepX() * 0.4, 0.2, trap.facing.getStepZ() * 0.4);
	}

	/** Whether a place is within {@code reach} of the sensor along the floor, in front of it, below it and not right under it. */
	private static boolean sees(Trap trap, Vec3 eye, Vec3 at, double reach) {
		double dx = at.x - eye.x;
		double dz = at.z - eye.z;
		double flat = Math.sqrt(dx * dx + dz * dz);
		double below = eye.y - at.y;

		if (flat < SENSOR_BLIND || flat > reach || below < 0.0 || below > SENSOR_DEPTH) {
			return false;
		}

		return (dx * trap.facing.getStepX() + dz * trap.facing.getStepZ()) / flat >= Math.cos(Math.toRadians(SENSOR_HALF_ANGLE));
	}

	/** A player who walks or runs (still for half a second — standing — is not motion). */
	private boolean moving(ServerPlayer player) {
		return this.round.concealment(player.getUUID()).map(concealment -> concealment.exposure().motion() != Exposure.Motion.STILL).orElse(true);
	}

	/** v0.6.5: a motion sensor sees as an eye does — not through a curtain or a sheet ({@link Sight}). */
	private boolean clear(Vec3 from, Vec3 to) {
		return Sight.clear(this.round.level(), from, to, 0.05);
	}

	private void lightOn(Trap trap, ServerPlayer player) {
		ServerLevel level = this.round.level();
		// The caged lamp under the box, a little out from the wall: the light of a bright lamp over whoever moved.
		Vec3 lamp = Vec3.atCenterOf(trap.pos).add(trap.facing.getStepX() * 0.3, -0.3, trap.facing.getStepZ() * 0.3);
		trap.lightId = this.round.light().addPoint(lamp, LightField.FULL, trap.definition.radius().orElse(8.0)).id();
		BlockState state = level.getBlockState(trap.pos);

		if (state.getBlock() instanceof MotionSensorBlock) {
			level.setBlock(trap.pos, state.setValue(MotionSensorBlock.LIT, true), Block.UPDATE_CLIENTS);
		}

		Sfx.play(level, trap.pos, Sfx.SENSOR_CLICK, SoundSource.BLOCKS);
		countOnce(trap);
		this.round.actionBar(player, Component.translatable("message.polnoch.trap.motion_sensor.triggered"));
		setOff(TrapKind.MOTION_SENSOR, player, Vec3.atCenterOf(trap.pos));
	}

	private void lightOff(Trap trap) {
		if (trap.lightId < 0) {
			return;
		}

		this.round.light().remove(trap.lightId);
		trap.lightId = -1;
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(trap.pos);

		if (state.getBlock() instanceof MotionSensorBlock && state.getValue(MotionSensorBlock.LIT)) {
			level.setBlock(trap.pos, state.setValue(MotionSensorBlock.LIT, false), Block.UPDATE_CLIENTS);
			Sfx.play(level, trap.pos, Sfx.SENSOR_CLICK, SoundSource.BLOCKS);
		}
	}

	// --- v0.6.4: the phone of a post ----------------------------------------------------------------------------

	private void tickPhone(Trap trap, int now) {
		if (!trap.armed) {
			return;
		}

		if (trap.ringing) {
			if (now >= trap.cloudUntil) {
				ringing(trap, false);
				trap.quietUntil = now + trap.definition.cooldownTicks();
				return;
			}

			if (now >= trap.nextRing) {
				trap.nextRing = now + RING_EVERY;
				Sfx.play(this.round.level(), trap.pos, Sfx.PHONE_RING, SoundSource.BLOCKS);
				noise(Optional.ofNullable(trap.by).flatMap(this.round::player), trap.definition.noiseRadius(), Vec3.atCenterOf(trap.pos));
			}

			return;
		}

		if (now < trap.quietUntil) {
			return;
		}

		Vec3 phone = Vec3.atBottomCenterOf(trap.pos);
		double walk = trap.definition.range().orElse(4.0);
		double crouch = trap.definition.crouchRange().orElse(1.5);

		for (ServerPlayer player : this.round.playersInReach()) {
			double dx = player.getX() - phone.x;
			double dz = player.getZ() - phone.z;
			double reach = careful(player) ? crouch : walk;

			if (Math.abs(player.getY() + 1.0 - phone.y) < 2.5 && dx * dx + dz * dz <= reach * reach && this.round.onFeet(player.getUUID())) {
				call(trap, player, now);
				return;
			}
		}
	}

	private void call(Trap trap, ServerPlayer player, int now) {
		trap.by = player.getUUID();
		trap.cloudUntil = now + trap.definition.durationTicks();
		trap.nextRing = now;
		ringing(trap, true);
		Vec3 where = Vec3.atBottomCenterOf(trap.pos);
		int called = this.round.enemies().summon(where, trap.definition.radius().orElse(48.0), PHONE_CALLS);
		countOnce(trap);
		this.round.actionBar(player, Component.translatable("message.polnoch.trap.phone.triggered"));
		setOff(TrapKind.PHONE, player, where);
		Polnoch.LOGGER.info("Round #{}: the phone at {} rings; {} enemy(ies) called", this.round.id(), trap.pos.toShortString(), called);
	}

	private void ringing(Trap trap, boolean on) {
		trap.ringing = on;
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(trap.pos);

		if (state.getBlock() instanceof WallPhoneBlock) {
			level.setBlock(trap.pos, state.setValue(WallPhoneBlock.RINGING, on), Block.UPDATE_CLIENTS);
		}
	}

	// --- v0.6.4: the doll in a locker -----------------------------------------------------------------------------

	private void tickDollLocker(Trap trap, int now) {
		if (!trap.armed || now < trap.quietUntil) {
			return;
		}

		for (ServerPlayer player : this.round.playersInPlay()) {
			Optional<Concealment> concealment = this.round.concealment(player.getUUID());

			if (concealment.isEmpty() || !concealment.get().hiding().enclosed() || !trap.pos.equals(concealment.get().spot())) {
				continue;
			}

			trap.quietUntil = now + trap.definition.cooldownTicks();
			countOnce(trap);
			Vec3 where = Vec3.atCenterOf(trap.pos).add(0.0, 0.5, 0.0);
			Sfx.play(this.round.level(), trap.pos, Sfx.DOLL_SCREAM, SoundSource.BLOCKS);
			this.round.noise(player, NoiseKind.TRAP, trap.definition.noiseRadius(), where);
			// The hiding place gives its player away: a search of it is as likely to find them as if someone saw them get in.
			concealment.get().setSeenEntering(true);
			this.round.actionBar(player, Component.translatable("message.polnoch.trap.doll_locker.triggered"));
			setOff(TrapKind.DOLL_LOCKER, player, where);
			return;
		}
	}

	// --- Using traps --------------------------------------------------------------------------------------------

	/**
	 * What a player can do with the trap they look at: cut a wire, free a caught player (a teammate opens the jaws, the
	 * caught one picks them with a lock pick), spring an armed bear trap, shut a gas valve, silence a doll, take a bell
	 * down. Empty when the block is not a trap of this round.
	 */
	Optional<Interaction> interaction(ServerPlayer player, BlockPos pos) {
		Wire wire = this.wires.get(pos);

		if (wire != null) {
			return cut(wire);
		}

		Trap trap = this.traps.get(pos);

		if (trap == null) {
			return Optional.empty();
		}

		if (trap.kind == TrapKind.BEAR_TRAP && trap.caught != null) {
			return freeing(player, trap);
		}

		if (!trap.armed || trap.kind == TrapKind.TRAY || trap.kind == TrapKind.DOLL_LOCKER) {
			// v0.6.4: the gurney of a tray is still pushed with the use key, the locker of a doll still hidden in: their traps
			// are dealt with by hand (the hands key, hands()).
			return Optional.empty();
		}

		if (trap.kind == TrapKind.PHONE) {
			// v0.6.4: the receiver off its hook — it stops ringing, and rings no more.
			String hint = trap.ringing ? "hud.polnoch.hint.trap.phone.ringing" : "hud.polnoch.hint.trap.phone";
			return Interaction.hold("trap:" + pos.asLong(), Component.translatable(hint), Component.translatable("hud.polnoch.action.trap.phone"),
							trap.definition.holdTicks(), holder -> disarm(holder, trap))
					.valid(holder -> this.traps.get(pos) == trap && trap.armed)
					.optional();
		}

		if (trap.kind == TrapKind.BEAR_TRAP) {
			// v0.5.1: an armed bear trap is sprung by hand with the hands key, or by a brick or a bottle thrown on it; the use
			// key only says so.
			return Interaction.instant("trap:" + pos.asLong(), handsHint(), clicker -> UseResult.CONSUME)
					.optional();
		}

		String id = trap.kind.id();
		int ticks = trap.definition.holdTicks();
		return Interaction.hold("trap:" + pos.asLong(), Component.translatable("hud.polnoch.hint.trap." + id),
						Component.translatable("hud.polnoch.action.trap." + id), ticks, holder -> disarm(holder, trap))
				.valid(holder -> this.traps.get(pos) == trap && trap.armed)
				.optional();
	}

	/** v0.5.1: what an armed bear trap says: the hands key (as the player has it bound) springs it, so does a throw. */
	private static Component handsHint() {
		return Component.translatable("hud.polnoch.hint.trap.bear_trap", Component.keybind(HANDS_KEY));
	}

	/** A teammate looking at a player caught in a bear trap opens the jaws: the same as holding on the trap. */
	Optional<Interaction> interaction(ServerPlayer player, Entity entity) {
		if (!(entity instanceof ServerPlayer target) || target == player) {
			return Optional.empty();
		}

		return caught(target.getUUID()).flatMap(trap -> freeing(player, trap));
	}

	private Optional<Interaction> freeing(ServerPlayer player, Trap trap) {
		String key = "bear_trap:" + trap.pos.asLong();

		if (player.getUUID().equals(trap.caught)) {
			if (!RoundGear.carries(player, PolnochItems.LOCKPICK)) {
				// v0.5.1: alone and without a lock pick the jaws are worked apart by hand — three times as long as a teammate
				// takes, and every half second they rattle, a noise of the player's.
				int ticks = trap.definition.selfReleaseTicks();
				return Interaction.hold(key, Component.translatable("hud.polnoch.hint.trap.bear_trap.struggle"),
								Component.translatable("hud.polnoch.action.trap.bear_trap.struggle"), ticks, holder -> free(trap, holder))
						.progress((holder, fraction) -> struggle(trap, holder, (int) Math.round(fraction * ticks)))
						.valid(holder -> trap.caught != null && holder.getUUID().equals(trap.caught))
						.optional();
			}

			return Interaction.hold(key, Component.translatable("hud.polnoch.hint.trap.bear_trap.pick"),
							Component.translatable("hud.polnoch.action.trap.bear_trap.pick"), trap.definition.lockpickTicks(), holder -> free(trap, holder))
					.valid(holder -> trap.caught != null && RoundGear.carries(holder, PolnochItems.LOCKPICK))
					.optional();
		}

		ServerPlayer caught = this.round.player(trap.caught).orElse(null);

		if (caught == null) {
			return Optional.empty();
		}

		return Interaction.hold(key, Component.translatable("hud.polnoch.hint.trap.bear_trap.free", caught.getName()),
						Component.translatable("hud.polnoch.action.trap.bear_trap.free", caught.getName()), trap.definition.holdTicks(),
						holder -> free(trap, holder))
				.valid(holder -> trap.caught != null && holder.distanceTo(caught) <= 3.0)
				.range(4.5)
				.optional();
	}

	/** v0.5.1: the jaws worked at alone rattle — a noise of the player's — every {@value #STRUGGLE_EVERY} ticks of the hold. */
	private void struggle(Trap trap, ServerPlayer player, int ticks) {
		if (ticks <= 0 || ticks % STRUGGLE_EVERY != 0 || trap.caught == null) {
			return;
		}

		Sfx.play(this.round.level(), trap.pos, Sfx.BEARTRAP_STRUGGLE, SoundSource.BLOCKS);
		double radius = trap.definition.struggleRadius();

		if (radius > 0) {
			this.round.noise(player, NoiseKind.TRAP, radius, Vec3.atBottomCenterOf(trap.pos).add(0.0, 0.2, 0.0));
		}
	}

	/**
	 * v0.5.1: what the hands key does with the trap the player looks at — an armed bear trap is sprung by hand, slowly and
	 * quietly ({@code hands_seconds}). Empty for anything else.
	 */
	Optional<Interaction> hands(ServerPlayer player, BlockPos pos) {
		Trap trap = this.traps.get(pos);

		if (trap == null && this.round.level().getBlockState(pos).getBlock() instanceof LockerBlock) {
			// v0.6.4: a locker is two blocks high; its doll's trap is at the lower half.
			trap = this.traps.get(pos.below());
		}

		if (trap == null || !trap.armed || trap.caught != null) {
			return Optional.empty();
		}

		Trap held = trap;
		BlockPos at = trap.pos;

		return switch (trap.kind) {
			case BEAR_TRAP -> Interaction.hold("trap_hands:" + at.asLong(), handsHint(),
							Component.translatable("hud.polnoch.action.trap.bear_trap"), trap.definition.handsTicks(), holder -> disarm(holder, held))
					.valid(holder -> this.traps.get(at) == held && held.armed)
					.optional();
			// v0.6.4: the tray lifted off the gurney, the doll pulled out of the locker — slowly, quietly.
			case TRAY, DOLL_LOCKER -> Interaction.hold("trap_hands:" + at.asLong(),
							Component.translatable("hud.polnoch.hint.trap." + trap.kind.id(), Component.keybind(HANDS_KEY)),
							Component.translatable("hud.polnoch.action.trap." + trap.kind.id()), trap.definition.handsTicks(), holder -> disarm(holder, held))
					.valid(holder -> this.traps.get(at) == held && held.armed)
					.optional();
			default -> Optional.empty();
		};
	}

	/**
	 * v0.5.1 (the playtest of v0.5.0): a brick or a bottle that comes down on an armed bear trap springs it — the jaws slam
	 * shut on nothing with a loud clang, the snap's noise, put down to the thrower (enemies come to see). True when a trap
	 * went.
	 */
	public boolean springAt(Vec3 at, Optional<UUID> thrower) {
		for (Trap trap : List.copyOf(this.traps.values())) {
			if (trap.kind != TrapKind.BEAR_TRAP || !trap.armed || trap.caught != null) {
				continue;
			}

			Vec3 middle = Vec3.atBottomCenterOf(trap.pos);
			double dx = at.x - middle.x;
			double dz = at.z - middle.z;

			if (dx * dx + dz * dz > SPRING_REACH * SPRING_REACH || Math.abs(at.y - middle.y) > SPRING_HEIGHT) {
				continue;
			}

			trap.armed = false;
			this.traps.remove(trap.pos);
			this.disarmed++;
			ServerLevel level = this.round.level();
			BlockState state = level.getBlockState(trap.pos);

			if (state.is(PolnochBlocks.BEAR_TRAP)) {
				level.setBlock(trap.pos, state.setValue(BearTrapBlock.OPEN, false), Block.UPDATE_CLIENTS);
			}

			Sfx.play(level, trap.pos, Sfx.BEARTRAP_SNAP, SoundSource.BLOCKS);
			this.round.noise(middle.add(0.0, 0.2, 0.0), NoiseKind.TRAP, trap.definition.noiseRadius(), thrower);
			this.round.post(new TrialEvent(EventKind.TRAP_DISARMED, TrapKind.BEAR_TRAP.id(), thrower, Optional.of(middle), -1));
			thrower.flatMap(this.round::player).ifPresent(player -> this.round.actionBar(player, Component.translatable("message.polnoch.trap.bear_trap.sprung")));
			Polnoch.LOGGER.info("Round #{}: a thrown thing sprang the bear trap at {}", this.round.id(), trap.pos.toShortString());
			return true;
		}

		return false;
	}

	private Optional<Interaction> cut(Wire wire) {
		BlockPos first = wire.line().getFirst();
		boolean firecracker = wire.firecracker().isPresent();
		int ticks = firecracker ? wire.firecracker().get().holdTicks() : (int) Math.round(this.round.balance().stealth().tripwireDisarmSeconds() * 20);
		String what = firecracker ? "trap.firecracker" : "tripwire";
		return Interaction.hold("tripwire:" + first.asLong(), Component.translatable("hud.polnoch.hint." + what),
						Component.translatable("hud.polnoch.action." + what), ticks, holder -> cutDone(holder, wire))
				.valid(holder -> this.wires.get(first) == wire)
				.optional();
	}

	private void cutDone(ServerPlayer player, Wire wire) {
		if (this.wires.get(wire.line().getFirst()) != wire) {
			return;
		}

		remove(wire);
		this.disarmed++;
		Sfx.play(this.round.level(), wire.line().getFirst(), Sfx.TRIPWIRE_CUT, SoundSource.BLOCKS);
		boolean firecracker = wire.firecracker().isPresent();
		this.round.actionBar(player, Component.translatable(firecracker ? "message.polnoch.trap.firecracker.disarmed" : "message.polnoch.tripwire.disarmed"));
		this.round.post(new TrialEvent(EventKind.TRAP_DISARMED, firecracker ? TrapKind.FIRECRACKER.id() : "tripwire", Optional.of(player.getUUID()),
				Optional.of(Vec3.atCenterOf(wire.line().getFirst())), -1));
	}

	/** v0.6.4: the doll's leg goes from the floor in front of its locker (the doll taken out). */
	private void removeDoll(Trap trap) {
		ServerLevel level = this.round.level();

		if (trap.mark != null && level.getBlockState(trap.mark).getBlock() instanceof FloorMarkBlock
				&& level.getBlockState(trap.mark).getValue(FloorMarkBlock.MARK) == InstituteEnums.FloorMark.DOLL) {
			level.setBlock(trap.mark, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}
	}

	/**
	 * An armed trap made harmless by a hold: the jaws sprung, the valve shut, the doll and the bell taken; v0.6.4: the tray
	 * lifted off, the spring unhooked, the sensor's wire cut, the receiver off its hook, the doll out of the locker.
	 */
	private void disarm(ServerPlayer player, Trap trap) {
		if (this.traps.get(trap.pos) != trap || !trap.armed) {
			return;
		}

		trap.armed = false;
		this.traps.remove(trap.pos);
		this.disarmed++;
		ServerLevel level = this.round.level();

		switch (trap.kind) {
			case BEAR_TRAP -> {
				level.setBlock(trap.pos, PolnochBlocks.BEAR_TRAP.defaultBlockState().setValue(BearTrapBlock.OPEN, false), Block.UPDATE_CLIENTS);
				Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			}
			case GAS -> Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			case DOLL, BELL, SPRING_DOOR, NOISE_BOOK -> {
				level.setBlock(trap.pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
				Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			}
			case TRAY -> {
				BlockState gurney = level.getBlockState(trap.pos);

				if (gurney.getBlock() instanceof GurneyBlock) {
					level.setBlock(trap.pos, gurney.setValue(GurneyBlock.TRAY, false), Block.UPDATE_CLIENTS);
				}

				Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			}
			case MOTION_SENSOR -> {
				// Its wire cut: dark for good (the box stays on the wall).
				lightOff(trap);
				Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			}
			case PHONE -> {
				BlockState phone = level.getBlockState(trap.pos);

				if (phone.getBlock() instanceof WallPhoneBlock) {
					level.setBlock(trap.pos, phone.setValue(WallPhoneBlock.RINGING, false).setValue(WallPhoneBlock.OFF_HOOK, true), Block.UPDATE_CLIENTS);
				}

				trap.ringing = false;
				Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			}
			case DOLL_LOCKER -> {
				removeDoll(trap);
				Sfx.play(level, trap.pos, Sfx.TRAP_DISARM, SoundSource.BLOCKS);
			}
			case FIRECRACKER -> {
			}
		}

		this.round.actionBar(player, Component.translatable("message.polnoch.trap." + trap.kind.id() + ".disarmed"));
		this.round.post(new TrialEvent(EventKind.TRAP_DISARMED, trap.kind.id(), Optional.of(player.getUUID()), Optional.of(Vec3.atCenterOf(trap.pos)), -1));
	}

	// --- The end of the round -----------------------------------------------------------------------------------

	/** Forgets the traps (the instance is wiped with the map), gives caught feet back and puts the sensors' lamps out. */
	void clear() {
		for (Trap trap : this.traps.values()) {
			if (trap.caught != null) {
				this.round.player(trap.caught).ifPresent(player -> feet(player, false));
			}

			if (trap.lightId >= 0) {
				this.round.light().remove(trap.lightId);
				trap.lightId = -1;
			}
		}

		this.wires.clear();
		this.traps.clear();
		this.trappedDoors.clear();
	}

	/** A player who leaves the round takes their feet with them. */
	void release(UUID player) {
		for (Trap trap : List.copyOf(this.traps.values())) {
			if (player.equals(trap.caught)) {
				letGo(trap, this.round.player(player));
			}
		}
	}

	// --- What tests, «Эхо» and the results read --------------------------------------------------------------------

	/** Blocks of the wires (tripwires and firecrackers) that still hang, in the world. */
	public Set<BlockPos> wires() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(this.wires.keySet()));
	}

	/** Whether a wire of this round hangs in this block. */
	public boolean isWire(BlockPos pos) {
		return this.wires.containsKey(pos);
	}

	/** v0.6.5: whether the wire hanging in this block is a firecracker's. */
	public boolean isFirecracker(BlockPos pos) {
		Wire wire = this.wires.get(pos);
		return wire != null && wire.firecracker().isPresent();
	}

	/** Whether a trap of this round that can still go off (or a wire) is in this block: what «Эхо» shows. */
	public boolean isTrap(BlockPos pos) {
		Trap trap = this.traps.get(pos);
		return this.wires.containsKey(pos) || trap != null && (trap.armed || trap.caught != null);
	}

	/** The traps of stage 7 standing now (wires apart), in the order they were set. */
	public List<Trap> standing() {
		return List.copyOf(this.traps.values());
	}

	/**
	 * Tests take the trap of stage 7 in a block of the world away, its block with it, with no event and no count (the bot
	 * runs of the hospital: its traps of the Bible are for players; the bots learn to walk round them on stage 24, part
	 * two). False when no trap stands there.
	 */
	public boolean removeAt(BlockPos pos) {
		Trap trap = this.traps.remove(pos);

		if (trap == null) {
			return false;
		}

		if (trap.caught != null) {
			this.round.player(trap.caught).ifPresent(player -> feet(player, false));
		}

		ServerLevel level = this.round.level();

		switch (trap.kind) {
			// v0.6.4: the gurney and the locker stay — only the tray and the doll go.
			case TRAY -> {
				BlockState gurney = level.getBlockState(pos);

				if (gurney.getBlock() instanceof GurneyBlock) {
					level.setBlock(pos, gurney.setValue(GurneyBlock.TRAY, false), Block.UPDATE_CLIENTS);
				}
			}
			case DOLL_LOCKER -> removeDoll(trap);
			default -> {
				lightOff(trap);
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
		}

		if (trap.door != null) {
			this.trappedDoors.remove(trap.door);
		}

		return true;
	}

	/** The trap in this block of the world, if one of this round stands there. */
	public Optional<Trap> trapAt(BlockPos pos) {
		return Optional.ofNullable(this.traps.get(pos));
	}

	/**
	 * v0.6.4 (stage 24, «боты в обход ловушек»): whether a careful player keeps their feet out of this cell of the world —
	 * an armed bear trap's own, within the reach of a gas valve, and (with {@code noisy} false) within the creeping reach
	 * of a doll or a phone or in the creeping sight of a motion sensor. A noisy player minds only what catches or clouds.
	 */
	public boolean avoided(BlockPos cell, boolean noisy) {
		Vec3 feet = Vec3.atBottomCenterOf(cell);

		for (Trap trap : this.traps.values()) {
			if (!trap.armed || Math.abs(trap.pos.getY() - cell.getY()) > 3) {
				continue;
			}

			double reach = switch (trap.kind) {
				case BEAR_TRAP, NOISE_BOOK -> cell.equals(trap.pos) ? Double.POSITIVE_INFINITY : -1.0;
				case GAS -> trap.definition.range().orElse(1.5) + CAREFUL_MARGIN;
				case DOLL, PHONE -> noisy ? -1.0 : trap.definition.crouchRange().orElse(1.25) + CAREFUL_MARGIN;
				case MOTION_SENSOR -> noisy || !inSensorZone(trap, feet) ? -1.0 : Double.POSITIVE_INFINITY;
				default -> -1.0;
			};

			if (reach == Double.POSITIVE_INFINITY || reach > 0 && flat(trap.pos, feet) <= reach) {
				return true;
			}
		}

		return false;
	}

	/**
	 * v0.6.4: the cells a creeping body keeps out of round a motion sensor: within its creeping reach and the margin, in
	 * its cone widened by what a cell takes up at that distance, under it down to its depth — the blind spot right under
	 * it too (a point of a cell there may already be out of it). The map's checks keep a way round it (maplib, «zones»).
	 */
	private static boolean inSensorZone(Trap trap, Vec3 feet) {
		Vec3 eye = sensorEye(trap);
		double dx = feet.x - eye.x;
		double dz = feet.z - eye.z;
		double flat = Math.sqrt(dx * dx + dz * dz);
		double below = eye.y - feet.y;

		if (flat > trap.definition.crouchRange().orElse(1.5) + CAREFUL_MARGIN || below < 0.0 || below > SENSOR_DEPTH) {
			return false;
		}

		if (flat < CELL_HALF_DIAGONAL) {
			return true;
		}

		double half = SENSOR_HALF_ANGLE + Math.toDegrees(Math.asin(Math.min(1.0, CELL_HALF_DIAGONAL / flat)));
		return (dx * trap.facing.getStepX() + dz * trap.facing.getStepZ()) / flat >= Math.cos(Math.toRadians(Math.min(180.0, half)));
	}

	/**
	 * v0.6.4: whether a careful player goes low here: within a doll's or a phone's walking reach, in a motion sensor's
	 * sight, by a gurney with a tray (crouched past, it is not brushed).
	 */
	public boolean wary(Vec3 at) {
		for (Trap trap : this.traps.values()) {
			if (!trap.armed || Math.abs(trap.pos.getY() + 0.5 - at.y) > 3.0) {
				continue;
			}

			boolean near = switch (trap.kind) {
				case DOLL, PHONE -> flat(trap.pos, at) <= trap.definition.range().orElse(3.0) + CAREFUL_MARGIN + 0.1;
				case MOTION_SENSOR -> sees(trap, sensorEye(trap), at, trap.definition.range().orElse(6.0) + CAREFUL_MARGIN + 0.1);
				case TRAY -> Math.abs(at.x - (trap.pos.getX() + 0.5)) <= TRAY_TOUCH + 0.7 && Math.abs(at.z - (trap.pos.getZ() + 0.5)) <= TRAY_TOUCH + 0.7;
				default -> false;
			};

			if (near) {
				return true;
			}
		}

		return false;
	}

	/** v0.6.4: the armed bell or door spring over the door whose lower half is {@code door}. */
	public Optional<Trap> overDoor(BlockPos door) {
		for (Trap trap : this.traps.values()) {
			if (trap.armed && door.equals(trap.door)) {
				return Optional.of(trap);
			}
		}

		return Optional.empty();
	}

	private static double flat(BlockPos trap, Vec3 at) {
		double dx = at.x - (trap.getX() + 0.5);
		double dz = at.z - (trap.getZ() + 0.5);
		return Math.sqrt(dx * dx + dz * dz);
	}

	/** The bear trap that holds this player now. */
	public Optional<Trap> caught(UUID player) {
		for (Trap trap : this.traps.values()) {
			if (player.equals(trap.caught)) {
				return Optional.of(trap);
			}
		}

		return Optional.empty();
	}

	/** How many traps of a kind of stage 7 the round set at the start (wires of firecrackers counted). */
	public int placed(TrapKind kind) {
		return this.placed.getOrDefault(kind, 0);
	}

	/** Traps hung and set at the start of the round, of every kind. */
	public int hung() {
		return this.hung;
	}

	/** Traps players set off. */
	public int triggered() {
		return this.triggered;
	}

	/** Traps players cut, shut, silenced or took down, and bear traps opened on a player. */
	public int disarmed() {
		return this.disarmed;
	}

	/** v0.6.5: how many times a trap took an enemy out — held in its jaws, gassed, stunned by a firecracker. */
	public int turned() {
		return this.turned;
	}

	/**
	 * v0.6.5: whether a calm enemy steps round this block — an armed bear trap stands there (an enemy that rushes runs
	 * straight over it). The round adds it to the snares of «Капкан» ({@code Round.avoided}).
	 */
	public boolean enemiesStepRound(BlockPos pos) {
		Trap trap = this.traps.get(pos);
		return trap != null && trap.kind == TrapKind.BEAR_TRAP && trap.armed && trap.caught == null;
	}

	/** A wire across a corridor: a tripwire, or a firecracker's when its file is given. */
	private record Wire(List<BlockPos> line, Optional<TrapDefinition> firecracker) {
	}

	/** A trap of stage 7 (v0.6.4: or one of the hospital's own) that stands in one block of the world. */
	public static final class Trap {
		private final TrapKind kind;
		private final TrapDefinition definition;
		private final BlockPos pos;
		/** A bell, a door spring: the lower half of its door. */
		private final BlockPos door;
		/** v0.6.4: which way it faces (away from its wall: a sensor looks this way). */
		private final Direction facing;
		/** v0.6.4: a doll locker — the cell in front of it where the doll's leg lies. */
		private final BlockPos mark;
		private boolean armed = true;
		/** Went off at least once (a doll and a bell go off again). */
		private boolean setOff;
		/** A bear trap: the player in its jaws. */
		private UUID caught;
		/** A doll (v0.6.4: a phone, a doll locker): no scream, no ring before this playing tick. */
		private int quietUntil;
		/** A bell, a door spring: the door was shut at the last tick. */
		private boolean doorShut = true;
		/** Gas: the cloud hangs until this playing tick (v0.6.4: a sensor's lamp burns, a phone rings until then). */
		private int cloudUntil = -1;
		/** v0.6.4: a door spring — when its door was opened. */
		private int openedAt;
		/** v0.6.4: who opened the door of a spring, who walked up to a phone. */
		private UUID by;
		/** v0.6.4: a motion sensor's lamp — its source in the light field, or -1. */
		private int lightId = -1;
		/** v0.6.4: a phone rings now, and rings again at this tick. */
		private boolean ringing;
		private int nextRing;
		/** v0.6.5: gas — the enemies (their entity ids) its cloud has taken out. */
		private final Set<Integer> gassed = new HashSet<>();

		private Trap(TrapKind kind, TrapDefinition definition, BlockPos pos, BlockPos door, Direction facing, BlockPos mark) {
			this.kind = kind;
			this.definition = definition;
			this.pos = pos;
			this.door = door;
			this.facing = facing;
			this.mark = mark;
		}

		public TrapKind kind() {
			return this.kind;
		}

		/** v0.5.1: its file (tests read its times and noises). */
		public TrapDefinition definition() {
			return this.definition;
		}

		public BlockPos pos() {
			return this.pos;
		}

		public boolean armed() {
			return this.armed;
		}

		public Optional<UUID> holding() {
			return Optional.ofNullable(this.caught);
		}

		/** Gas whose cloud hangs now. */
		public boolean gassing(int now) {
			return this.cloudUntil >= now;
		}

		/** A bell, a door spring: the lower half of its door. */
		public Optional<BlockPos> door() {
			return Optional.ofNullable(this.door);
		}

		/** v0.6.4: a doll locker — where its doll's leg lies. */
		public Optional<BlockPos> mark() {
			return Optional.ofNullable(this.mark);
		}

		public Direction facing() {
			return this.facing;
		}

		/** v0.6.4: a motion sensor whose lamp burns. */
		public boolean lit() {
			return this.lightId >= 0;
		}

		/** v0.6.4: a phone that rings now. */
		public boolean ringing() {
			return this.ringing;
		}

		@Override
		public String toString() {
			return this.kind.id() + "@" + this.pos.toShortString() + (this.armed ? " armed" : "") + (this.caught != null ? " holding " + this.caught : "");
		}
	}
}
