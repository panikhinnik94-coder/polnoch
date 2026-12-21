package dev.polnoch.enemy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.core.TickBudget;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.LightField;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Senses;
import dev.polnoch.stealth.block.HidingBlock;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The enemies of one round: spawns them on their patrol routes, ticks their brains, and does what they do together or
 * to players.
 *
 * <ul>
 *     <li><b>Coordination.</b> An enemy that spots someone shouts ({@link NoiseKind#SHOUT}); every enemy that hears the
 *     shout learns where the target is and comes. Enemies searching the same area take different search points and
 *     different hiding spots (claims), and a spot checked a moment ago is worth less.</li>
 *     <li><b>Hiding spots.</b> Every locker, crate and bed of the map and every dark niche (zones {@code niche*}), with
 *     the place an enemy stands to check it.</li>
 *     <li><b>Grabs.</b> A grabbed player is held in front of the enemy; each press of the jump key frees a share
 *     ({@code attacks.struggle_per_press}). Free, they leave the enemy stunned; not free in {@code attacks.grab_seconds},
 *     they are thrown and hurt.</li>
 *     <li><b>Budget.</b> At most {@value #PATHS_PER_TICK} paths begun a tick for the whole round, and about
 *     {@value #NODES_PER_TICK} cells expanded by them: since v0.6.2 a long search (across a big map) goes on over the
 *     next ticks ({@link EnemyPaths.Search}), the enemy keeps to the path it has meanwhile.</li>
 *     <li><b>Places they keep out of</b> (v0.5.1): the cabins of the lifts and their doorways ({@link Host#keepOut}) are
 *     out of every way, and an enemy found in one is put back outside ({@link #putOut}); a player shut in a riding cabin
 *     is out of their reach ({@link Host#exposed}).</li>
 *     <li><b>Soft bodies</b> (v0.5.1, the playtest of v0.5.0: an orderly in a narrow passage pinned the player): only a
 *     solid body (a wide one, «Громила») shoves the players it touches; a player squeezes through any other — at
 *     {@value #SQUEEZE_SPEED} of their speed, and in its arms' reach, so a hunting one may well grab them.</li>
 * </ul>
 *
 * Detections (an enemy spotting a player it was not already hunting) are counted for the «рейтинг эфира». Every random
 * choice comes from the round's seed.
 */
public final class Enemies {
	/** Paths the whole round may look for in one tick. */
	static final int PATHS_PER_TICK = 4;
	/**
	 * Cells the way finders of a round expand in a tick, on average: a search that takes more leaves a debt, and no new
	 * search starts until it is paid (the large map of «Корпус «Белый»» has paths of thousands of cells). Since v0.6.2 a
	 * search goes on over the next ticks instead of taking the cells of one ({@link EnemyPaths.Search}): 4000 cells are
	 * about 12 ms of a tick at worst (the night runs of v0.6.1: one search of 9800 cells, 30-37 ms).
	 */
	static final int NODES_PER_TICK = 4000;
	/** v0.6.2: a way being found moves on by this many cells a tick at least, and at most by this many. */
	static final int SEARCH_STEP_MIN = 200;
	static final int SEARCH_STEP_MAX = 4000;
	/** A claimed search point or hiding spot is kept for its enemy this long. */
	static final int CLAIM_TICKS = 600;
	/** A hiding spot checked this recently is worth less to the next searcher. */
	static final int CHECKED_TICKS = 400;
	/** An alarm is remembered this long (its shout reaches the others meanwhile). */
	static final int ALARM_TICKS = 100;
	/** A grabbed player is held this far in front of the enemy. */
	static final double HOLD_DISTANCE = 0.8;
	/**
	 * Where a grabbed player may be held, in order (distance, degrees from where the enemy looks): straight ahead, a little
	 * to the sides, closer; 0.45 straight ahead if none is free (a tight corner).
	 */
	private static final double[][] HOLD_SPOTS = {{HOLD_DISTANCE, 0.0}, {HOLD_DISTANCE, 20.0}, {HOLD_DISTANCE, -20.0}, {HOLD_DISTANCE, 40.0},
			{HOLD_DISTANCE, -40.0}, {0.65, 0.0}, {0.65, 25.0}, {0.65, -25.0}, {0.55, 0.0}};
	/** The struggle of a grabbed player fades this much per tick. */
	static final double STRUGGLE_FADE = 0.004;
	/** Points of the path the debug overlay shows. */
	static final int DEBUG_PATH_POINTS = 24;
	/** Places further than this above or below a point are on another floor: an enemy searching around the point leaves them alone. */
	static final double FLOOR_HEIGHT = 2.5;
	/** v0.5.1: enemies in the places they keep out of are looked for this often, ticks. */
	static final int KEEP_OUT_EVERY = 5;
	/** v0.5.1: how far an enemy put out of such a place may be moved, blocks. */
	static final int PUT_OUT_RANGE = 8;
	/** v0.5.1: a player squeezing through a soft body moves at this share of their speed. */
	static final double SQUEEZE_SPEED = 0.6;
	/** The bodies overlap by more than this (on both horizontal axes) for a squeeze. */
	static final double SQUEEZE_OVERLAP = 0.1;
	/** The speed modifier of a player squeezing through a body. */
	private static final Identifier SQUEEZE = Polnoch.id("squeeze");

	private final Host host;
	private final List<EnemyBrain> brains = new ArrayList<>();
	private final Map<UUID, Grab> grabs = new LinkedHashMap<>();
	/** The play tick before which nobody grabs the player / nobody hits them (the respite after a grab or a hit). */
	private final Map<UUID, Integer> noGrabBefore = new HashMap<>();
	private final Map<UUID, Integer> noHitBefore = new HashMap<>();
	/** Who swings at the player right now: the others wait for their turn. */
	private final Map<UUID, Swing> swings = new HashMap<>();
	private final List<HidingSpot> spots = new ArrayList<>();
	private final List<BlockPos> searchPoints = new ArrayList<>();
	private final List<AABB> forbidden = new ArrayList<>();
	/** v0.5.1: the places enemies never go (the cabins of the lifts and their doorways), world boxes. */
	private final List<AABB> keepOut = new ArrayList<>();
	/** v0.5.1: the players slowed by squeezing through a body now. */
	private final Set<UUID> squeezing = new HashSet<>();
	private final Map<BlockPos, Claim> claims = new HashMap<>();
	private final Map<BlockPos, Integer> checked = new HashMap<>();
	private final Map<Long, Alarm> alarms = new HashMap<>();
	private RandomSource random = RandomSource.create(0L);
	private Double forcedRoll;
	private BoundingBox bounds;
	/** The rooms of the map where it stands (stage 12), or null on a map without rooms: ways go over the whole map. */
	private RoomGraph.Placed rooms;
	private int detections;
	private int pathsLeft = PATHS_PER_TICK;
	private int nodesLeft = NODES_PER_TICK;

	public Enemies(Host host) {
		this.host = host;
	}

	/** What the enemies need from their round. */
	public interface Host {
		ServerLevel level();

		BalanceDefinition balance();

		int playTicks();

		long seed();

		Senses senses();

		MapTemplate map();

		BlockPos toWorld(BlockPos relative);

		/** World box of the map. */
		BoundingBox mapBounds();

		/** Players in play in the round's level. */
		List<ServerPlayer> playersInPlay();

		Optional<ServerPlayer> player(UUID player);

		Optional<Concealment> concealment(UUID player);

		Optional<Body> body(UUID player);

		/** In play and on their feet (enemies ignore the unconscious). */
		boolean onFeet(UUID player);

		/**
		 * v0.5.1: a player enemies may see, hear, chase and touch — on their feet and not shut in a riding lift; v0.5.2: and
		 * not in the game's own spectator or creative mode. By default whoever is on their feet.
		 */
		default boolean exposed(UUID player) {
			return onFeet(player);
		}

		/**
		 * v0.5.1: places enemies never go — the cabins of the lifts and their doorways, world boxes: no way goes in, and an
		 * enemy found there is put back outside ({@link #putOut}). Read when the map stands.
		 */
		default List<AABB> keepOut() {
			return List.of();
		}

		long noiseCount();

		Noise noise(Vec3 pos, NoiseKind kind, double radius, Optional<UUID> source);

		/** Hurts a player by a share of their full health. */
		void hurt(ServerPlayer player, double percent);

		/**
		 * A place an enemy that is not hunting steps around (stage 5: a snare of «Капкан» it can see). A hunting enemy runs
		 * straight on.
		 */
		boolean avoided(BlockPos pos);

		/** Posts an event on the round's bus (stage 22: what the enemies do goes into the record of the round). */
		void post(TrialEvent event);

		/** What the round's tick costs (stage 22): the cells the way finders expand count into it. */
		TickBudget budget();

		/** The round's field of light (stage 15: a host's lamp is a source of it). */
		LightField light();

		/** The breakers of the round's power sections (stage 15), as they stand now; empty for a trial without power. */
		default List<Breaker> breakers() {
			return List.of();
		}

		/** An enemy (its entity id) pulled the breaker of this power section (stage 15): its floor goes dark. */
		default void pullBreaker(String section, int enemy) {
		}

		/** Stage 16: the steam valves of the round as they stand now; empty for a trial without them. */
		default List<Valve> valves() {
			return List.of();
		}

		/** Stage 16: an enemy (its entity id) opened this steam valve: its cloud comes out. */
		default void openValve(BlockPos pos, int enemy) {
		}

		/** Stage 16: the hot poker of an enemy touched the floor here: embers, where they can lie. */
		default void embers(BlockPos pos) {
		}

		/** Stage 17: how full the scale of silence of the round is, 0–1 (0 — a round without one). */
		default double silence() {
			return 0.0;
		}

		/** Stage 17: an enemy (its entity id) leaves a book with a clapper on the floor near this cell, where one may lie. */
		default void scatter(BlockPos near, int enemy) {
		}

		/** Stage 16: the noises of the round since {@code count} (the Stoker hears the knocks on the pipes in them). */
		default List<Noise> noisesSince(long count) {
			return List.of();
		}

		/**
		 * An enemy as a round of this difficulty has it (stage 7): its speeds, sight and hearing scaled. By default as its
		 * file says.
		 */
		default EnemyDefinition tune(EnemyDefinition definition) {
			return definition;
		}

		/**
		 * «Шептун» takes something from a player who is alone (stage 7): battery charge of the night vision while there is
		 * enough, otherwise a thing from the pockets. Nothing by default (a round without gear).
		 */
		default void steal(ServerPlayer player, EnemyDefinition.Steal steal) {
		}

		/**
		 * An enemy says what its voice has for a moment (stage 10): {@code found}, {@code whisper}... What it says when its
		 * state changes the round hears on its bus. Silent by default (a round without sound, an enemy without a voice).
		 */
		default void bark(EnemyBrain brain, String cue) {
		}
	}

	/**
	 * The breaker of a power section of the round (stage 15), in the world.
	 *
	 * @param section the section of the trial's {@code power}
	 * @param pos     the lever, on a wall
	 * @param facing  where the lever faces: the cell in front of it, a block lower, is where one stands to pull it
	 * @param lit     whether its floor has light now (the section has its fuse and the breaker is up)
	 */
	public record Breaker(String section, BlockPos pos, Direction facing, boolean lit) {
	}

	/**
	 * A steam valve of the round (stage 16), in the world.
	 *
	 * @param pos    the valve, on a wall
	 * @param facing where it faces: the cell in front of it, a block lower, is where one stands to turn it
	 * @param open   whether it lets steam out now
	 */
	public record Valve(BlockPos pos, Direction facing, boolean open) {
	}

	/**
	 * An enemy shouted the alarm.
	 *
	 * @param brain    who shouted
	 * @param target   whom it spotted
	 * @param position where the target was
	 * @param tick     when
	 */
	public record Alarm(EnemyBrain brain, UUID target, Vec3 position, int tick) {
	}

	private record Claim(EnemyBrain brain, int until) {
	}

	/** An enemy's swing at a player: until {@code until} the player is its own. */
	private record Swing(EnemyBrain brain, int until) {
	}

	/** A player held by an enemy. */
	private static final class Grab {
		final EnemyBrain brain;
		final UUID player;
		int ticks;
		double progress;
		int lastPress = Integer.MIN_VALUE;
		/** Put exactly in front of the enemy once (stage 8); then moved only when it is a quarter of a block off. */
		boolean placed;

		Grab(EnemyBrain brain, UUID player) {
			this.brain = brain;
			this.player = player;
		}
	}

	// --- Setting up and spawning --------------------------------------------------------------------------

	/** Reads the map once it stands: hiding spots, search points, forbidden zones. */
	public void setUp() {
		this.random = RandomSource.create(this.host.seed() ^ 0x5EEDE4E3L);
		this.bounds = this.host.mapBounds();
		this.spots.clear();
		this.searchPoints.clear();
		this.forbidden.clear();
		MapTemplate map = this.host.map();
		BlockPos origin = this.host.toWorld(BlockPos.ZERO);
		Set<BlockPos> seen = new HashSet<>();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);

					if (state.getBlock() instanceof HidingBlock block) {
						BlockPos spot = block.spot(state, this.host.toWorld(new BlockPos(x, y, z)));

						if (seen.add(spot)) {
							Direction front = block.front(state);
							this.spots.add(new HidingSpot(block.kind(), spot, spot.relative(front), front));
						}
					}
				}
			}
		}

		for (MapZone zone : map.zones().values()) {
			if (zone.id().startsWith("niche")) {
				BlockPos spot = this.host.toWorld(zone.min());
				niche(spot).ifPresent(this.spots::add);
			}
		}

		for (BlockPos point : map.searchPoints()) {
			this.searchPoints.add(this.host.toWorld(point));
		}

		for (MapZone zone : map.forbidden().values()) {
			this.forbidden.add(zone.boxAt(origin));
		}

		this.keepOut.clear();
		this.keepOut.addAll(this.host.keepOut());

		this.rooms = map.rooms().isEmpty() ? null : new RoomGraph.Placed(map.rooms(), origin);
	}

	/** A dark niche: an enemy looks into it from its open side. */
	private Optional<HidingSpot> niche(BlockPos spot) {
		EnemyPaths paths = new EnemyPaths(this.host.level(), rules(false));

		for (Direction side : Direction.Plane.HORIZONTAL) {
			BlockPos stand = spot.relative(side);

			if (!Double.isNaN(paths.height(stand))) {
				return Optional.of(new HidingSpot(HidingKind.NICHE, spot, stand, side));
			}
		}

		return Optional.empty();
	}

	/**
	 * The trial's enemies: the first {@code wanted} of its list (the trial's {@code enemy_count}, or the balance's
	 * {@code enemies.base + enemies.per_player × players}), each at the first point of its route.
	 */
	public void spawnTrialEnemies(List<TrialDefinition.EnemySpawn> list, int wanted) {
		int count = Math.max(0, Math.min(list.size(), wanted));

		for (int i = 0; i < count; i++) {
			TrialDefinition.EnemySpawn entry = list.get(i);
			Optional<List<BlockPos>> route = this.host.map().route(entry.route());

			if (route.isEmpty()) {
				Polnoch.LOGGER.warn("Enemy {} of the trial has no route {} on map {}", entry.type(), entry.route(), this.host.map().id());
				continue;
			}

			List<BlockPos> points = route.get().stream().map(this.host::toWorld).toList();
			Vec3 at = Vec3.atBottomCenterOf(points.getFirst());
			Vec3 towards = points.size() > 1 ? Vec3.atBottomCenterOf(points.get(1)) : at.add(0, 0, 1);
			spawn(entry.type(), points, at, EnemyBrain.yawTo(at, towards), entry.look());
		}
	}

	/** Takes one enemy out of the round (stage 7: the threat director withdraws the enemies it brought). */
	public void remove(EnemyBrain brain) {
		letGo(brain);
		this.brains.remove(brain);
		brain.dispose();
		brain.mob().discard();
		releaseClaims(brain);
	}

	/**
	 * Sends an enemy to look at a place as if it had heard something there (stage 7: «Диктор» nudges the show along when
	 * nothing happens). Ignored by an enemy that hunts.
	 */
	public void hunch(EnemyBrain brain, Vec3 at) {
		brain.hunch(at, now());
	}

	/**
	 * A surveillance camera saw a player (stage 7): the nearest {@code count} enemies within {@code radius} of the camera
	 * that are not hunting come running to where the player was, half aware of them already. Counts as a detection.
	 */
	public int cameraAlarm(Vec3 camera, ServerPlayer target, double radius, int count) {
		List<EnemyBrain> near = new ArrayList<>();

		for (EnemyBrain brain : this.brains) {
			if (!brain.state().hunting() && brain.mob().position().distanceTo(camera) <= radius && brain.serves(EnemyState.INVESTIGATE)) {
				near.add(brain);
			}
		}

		near.sort(Comparator.comparingDouble(brain -> brain.mob().position().distanceTo(camera)));
		int called = 0;

		for (EnemyBrain brain : near.subList(0, Math.min(count, near.size()))) {
			brain.onAlarm(new Alarm(null, target.getUUID(), target.position(), now()), now());
			called++;
		}

		this.detections++;
		Polnoch.LOGGER.info("A camera spotted {} ({} detections in the round); {} enemies called", target.getName().getString(), this.detections, called);
		this.host.post(TrialEvent.at(EventKind.DETECTED, "camera", target.getUUID(), target.position()));
		return called;
	}

	/**
	 * v0.6.4 (stage 24, «телефон на посту ... зовёт санитара»): the {@code count} nearest calm enemies within {@code radius}
	 * of {@code at} come running to look there — as if called. Nobody was seen: no detection is counted, and nobody is
	 * known to be there. Returns how many come.
	 */
	public int summon(Vec3 at, double radius, int count) {
		List<EnemyBrain> near = new ArrayList<>();

		for (EnemyBrain brain : this.brains) {
			if (!brain.state().hunting() && brain.mob().position().distanceTo(at) <= radius && brain.serves(EnemyState.INVESTIGATE)) {
				near.add(brain);
			}
		}

		near.sort(Comparator.comparingDouble(brain -> brain.mob().position().distanceTo(at)));
		int called = 0;

		for (EnemyBrain brain : near.subList(0, Math.min(count, near.size()))) {
			brain.onAlarm(new Alarm(null, null, at, now()), now());
			called++;
		}

		return called;
	}

	/**
	 * Stage 17, «каждый звук сверх порога притягивает её»: the scale of silence is full — every enemy that hears the silence
	 * ({@code behavior.hears_silence}) comes running to the noise, from anywhere on the map, unless it runs at somebody it
	 * sees. How many set out; -1 when there is none like that in the round.
	 */
	public int call(Vec3 at, UUID who) {
		int hearing = 0;
		int called = 0;

		for (EnemyBrain brain : this.brains) {
			if (!brain.definition().behavior().hearsSilence()) {
				continue;
			}

			hearing++;

			if (brain.state() != EnemyState.CHASE && !holding(brain) && !brain.stunned() && brain.serves(EnemyState.INVESTIGATE)) {
				brain.onAlarm(new Alarm(null, who, at, now()), now());
				called++;
			}
		}

		return hearing == 0 ? -1 : called;
	}

	/** Stage 7, «Шептун»: it took something from a player who was alone. */
	void steal(EnemyBrain brain, ServerPlayer player) {
		brain.definition().steal().ifPresent(steal -> this.host.steal(player, steal));
		Polnoch.LOGGER.info("Enemy {} stole from {}", brain.kind(), player.getName().getString());
		post(EventKind.STOLEN, brain, player);
	}

	/**
	 * Stage 7, «Громила»: the locker or crate it checks breaks under its fists — gone until the map is set up again, its
	 * hiding spot with it. A loud crash.
	 */
	void smash(EnemyBrain brain, HidingSpot spot) {
		ServerLevel level = this.host.level();
		BlockPos pos = spot.spot();

		if (level.getBlockState(pos.above()).getBlock() instanceof HidingBlock) {
			level.destroyBlock(pos.above(), false);
		}

		level.destroyBlock(pos, false);
		this.spots.removeIf(known -> known.spot().equals(pos));
		this.claims.remove(pos);
		this.host.noise(Vec3.atCenterOf(pos), NoiseKind.DOOR_SLAM, this.host.balance().noiseRadius().doorSlam(), Optional.empty());
		Sfx.play(level, pos, spot.kind() == HidingKind.LOCKER ? Sfx.LOCKER_SMASH : Sfx.CRATE_BURST, SoundSource.HOSTILE);
		Polnoch.LOGGER.info("Enemy {} smashed a {} at {}", brain.kind(), spot.kind().id(), pos.toShortString());
	}

	/** Puts an enemy of kind {@code type} at {@code at}, looking along {@code yaw}, with a patrol route (may be empty). */
	public Optional<EnemyBrain> spawn(Identifier type, List<BlockPos> route, Vec3 at, float yaw) {
		return spawn(type, route, at, yaw, Optional.empty());
	}

	/**
	 * Puts an enemy of kind {@code type} at {@code at}, looking along {@code yaw}, with a patrol route (may be empty) and,
	 * stage 7, a look of its own (the orderly's dress of the trial's zone; empty: its file's).
	 */
	public Optional<EnemyBrain> spawn(Identifier type, List<BlockPos> route, Vec3 at, float yaw, Optional<String> look) {
		Optional<EnemyDefinition> file = ContentManager.ENEMY.get(type);

		if (file.isEmpty()) {
			Polnoch.LOGGER.warn("No enemy {} (enemies: {}); not spawned", type, ContentManager.ENEMY.entries().keySet());
			return Optional.empty();
		}

		// Stage 7: as the difficulty of the round has it.
		Optional<EnemyDefinition> definition = Optional.of(this.host.tune(file.get()));
		ServerLevel level = this.host.level();
		EnemyEntity mob = new EnemyEntity(PolnochEntities.enemyBody(definition.get().body()), level);
		mob.setKind(type);
		mob.setLook(look.filter(EnemyDefinition.LOOKS::contains).orElse(definition.get().look()));
		// v0.5.1: only a wide body («Громила») shoves players; a player squeezes through the others.
		mob.setSolid(definition.get().behavior().wide());

		if (definition.get().behavior().climbs()) {
			// «Ползун»: no gravity; its brain moves it over walls and ceilings.
			mob.setNoGravity(true);
		}

		if (definition.get().lamp().isPresent()) {
			// Stage 15: the host's lamp on its pole, in his hands for everyone to see.
			mob.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(PolnochItems.SURGICAL_LAMP));
		}

		mob.snapTo(at.x, at.y, at.z, yaw, 0.0F);
		mob.face(yaw);

		if (!level.addFreshEntity(mob)) {
			Polnoch.LOGGER.warn("Enemy {} could not be added at {}", type, at);
			return Optional.empty();
		}

		EnemyBrain brain = new EnemyBrain(this, mob, type, definition.get(), route);
		this.brains.add(brain);
		Polnoch.LOGGER.info("Enemy {} appeared at {} {} {} (route of {} points)", type, Math.round(at.x), Math.round(at.y), Math.round(at.z), route.size());
		return Optional.of(brain);
	}

	/** Removes every enemy (the round ends). */
	public void removeAll() {
		for (Grab grab : List.copyOf(this.grabs.values())) {
			release(grab);
		}

		for (EnemyBrain brain : this.brains) {
			brain.dispose();
			brain.mob().discard();
		}

		this.brains.clear();
		this.claims.clear();
		this.alarms.clear();

		for (UUID player : List.copyOf(this.squeezing)) {
			this.host.player(player).ifPresent(online -> squeezeSpeed(online, false));
		}

		this.squeezing.clear();
	}

	public List<EnemyBrain> brains() {
		return List.copyOf(this.brains);
	}

	/** The brain of an enemy entity of this round. */
	public Optional<EnemyBrain> brain(EnemyEntity mob) {
		return this.brains.stream().filter(brain -> brain.mob() == mob).findFirst();
	}

	public List<HidingSpot> hidingSpots() {
		return List.copyOf(this.spots);
	}

	/** The first enemy of this kind in the round (stage 15: the script's orders to a host). */
	public Optional<EnemyBrain> first(Identifier kind) {
		return this.brains.stream().filter(brain -> brain.kind().equals(kind)).findFirst();
	}

	/**
	 * The beds of a part of the map, in the order a round goes (stage 15, «обход палат»): from the one nearest to
	 * {@code from}, each time to the nearest one not yet visited.
	 */
	public List<HidingSpot> bedsIn(AABB box, Vec3 from) {
		List<HidingSpot> left = new ArrayList<>();

		for (HidingSpot spot : this.spots) {
			if (spot.kind() == HidingKind.UNDER_BED && box.contains(Vec3.atCenterOf(spot.spot()))) {
				left.add(spot);
			}
		}

		List<HidingSpot> order = new ArrayList<>();
		Vec3 at = from;

		while (!left.isEmpty()) {
			HidingSpot next = left.getFirst();

			for (HidingSpot spot : left) {
				if (Vec3.atCenterOf(spot.spot()).distanceToSqr(at) < Vec3.atCenterOf(next.spot()).distanceToSqr(at)) {
					next = spot;
				}
			}

			left.remove(next);
			order.add(next);
			at = Vec3.atCenterOf(next.spot());
		}

		return order;
	}

	public List<BlockPos> searchPoints() {
		return List.copyOf(this.searchPoints);
	}

	/** Players spotted by an enemy that was not already hunting them. */
	public int detections() {
		return this.detections;
	}

	// --- Ticking ------------------------------------------------------------------------------------------

	public void tick() {
		this.pathsLeft = PATHS_PER_TICK;
		this.nodesLeft = Math.min(NODES_PER_TICK, this.nodesLeft + NODES_PER_TICK);
		Iterator<EnemyBrain> iterator = this.brains.iterator();

		while (iterator.hasNext()) {
			EnemyBrain brain = iterator.next();

			if (brain.mob().isRemoved() || !brain.mob().isAlive() || brain.mob().level() != this.host.level()) {
				brain.dispose();
				iterator.remove();
				this.grabs.values().removeIf(grab -> grab.brain == brain);
			}
		}

		for (EnemyBrain brain : List.copyOf(this.brains)) {
			brain.tick();
		}

		tickGrabs();
		int now = now();
		this.claims.values().removeIf(claim -> claim.until() < now || !this.brains.contains(claim.brain()));
		this.alarms.values().removeIf(alarm -> now - alarm.tick() > ALARM_TICKS);

		if (!this.keepOut.isEmpty() && now % KEEP_OUT_EVERY == 0) {
			putOut(this.keepOut);
		}

		tickSqueezes();
	}

	// --- v0.5.1: places enemies keep out of, soft bodies -------------------------------------------------------

	/**
	 * Enemies whose bodies are in any of {@code boxes} are put on the nearest place outside all of them (and out of the
	 * places enemies never go) where they can stand, within {@value #PUT_OUT_RANGE} blocks, and find their way again from
	 * there: a lift's cabin at all times, its doorway when it shuts, its landing before its door opens. Whoever such an
	 * enemy held is let go. How many were moved.
	 */
	public int putOut(List<AABB> boxes) {
		if (boxes.isEmpty() || this.brains.isEmpty()) {
			return 0;
		}

		int moved = 0;
		EnemyPaths paths = null;

		for (EnemyBrain brain : List.copyOf(this.brains)) {
			EnemyEntity mob = brain.mob();

			if (boxes.stream().noneMatch(box -> box.intersects(mob.getBoundingBox()))) {
				continue;
			}

			if (paths == null) {
				paths = new EnemyPaths(this.host.level(), rules(true));
			}

			BlockPos spot = outside(paths, mob, boxes);

			if (spot == null) {
				Polnoch.LOGGER.warn("Enemy {} at {} stands where enemies keep out, and there is nowhere near to put it", brain.kind(),
						mob.blockPosition().toShortString());
				continue;
			}

			letGo(brain);
			mob.teleportTo(spot.getX() + 0.5, paths.height(spot), spot.getZ() + 0.5);
			mob.setDeltaMovement(Vec3.ZERO);
			brain.putOut();
			moved++;
			Polnoch.LOGGER.info("Enemy {} put out of a place enemies keep out of, to {}", brain.kind(), spot.toShortString());
		}

		return moved;
	}

	/** The nearest cell around the enemy where its body stands clear of every box (and of the places enemies never go). */
	private static BlockPos outside(EnemyPaths paths, EnemyEntity mob, List<AABB> boxes) {
		BlockPos from = mob.blockPosition();
		double half = mob.getBbWidth() / 2.0;
		double height = mob.getBbHeight();

		for (int r = 1; r <= PUT_OUT_RANGE; r++) {
			BlockPos best = null;
			double bestDistance = Double.POSITIVE_INFINITY;

			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
						continue;
					}

					for (int dy : new int[] {0, -1, 1}) {
						BlockPos cell = from.offset(dx, dy, dz);
						double floor = paths.height(cell);

						if (Double.isNaN(floor)) {
							continue;
						}

						AABB body = new AABB(cell.getX() + 0.5 - half, floor, cell.getZ() + 0.5 - half, cell.getX() + 0.5 + half, floor + height,
								cell.getZ() + 0.5 + half);
						double distance = dx * dx + dz * dz + dy * dy * 0.5;

						if (distance < bestDistance && boxes.stream().noneMatch(body::intersects)) {
							best = cell;
							bestDistance = distance;
						}
					}
				}
			}

			if (best != null) {
				return best;
			}
		}

		return null;
	}

	/** Whether the cell is in a place enemies keep out of (a lift's cabin or its doorway). */
	boolean keptOut(BlockPos pos) {
		// v0.6.3: asked for every cell a way looks at; the middle of the cell without an object.
		double x = pos.getX() + 0.5;
		double y = pos.getY() + 0.5;
		double z = pos.getZ() + 0.5;

		for (AABB box : this.keepOut) {
			if (box.contains(x, y, z)) {
				return true;
			}
		}

		return false;
	}

	/**
	 * A player whose body is well inside a soft one (not a solid, wide body) squeezes through it: slower, for as long as the
	 * bodies overlap. What the enemy does about someone in its arms is its own business — it notices them by touch, and a
	 * hunting one swings.
	 */
	private void tickSqueezes() {
		Set<UUID> now = new HashSet<>();

		for (ServerPlayer player : this.host.playersInPlay()) {
			if (!this.host.exposed(player.getUUID()) || this.grabs.containsKey(player.getUUID())) {
				continue;
			}

			AABB body = player.getBoundingBox();

			for (EnemyBrain brain : this.brains) {
				EnemyEntity mob = brain.mob();

				if (!mob.solid() && overlap(body, mob.getBoundingBox())) {
					now.add(player.getUUID());
					break;
				}
			}
		}

		for (UUID player : now) {
			if (this.squeezing.add(player)) {
				this.host.player(player).ifPresent(online -> squeezeSpeed(online, true));
			}
		}

		for (UUID player : List.copyOf(this.squeezing)) {
			if (!now.contains(player)) {
				this.squeezing.remove(player);
				this.host.player(player).ifPresent(online -> squeezeSpeed(online, false));
			}
		}
	}

	/** Two bodies overlap across both horizontal axes by more than {@value #SQUEEZE_OVERLAP} and at some height. */
	private static boolean overlap(AABB a, AABB b) {
		double x = Math.min(a.maxX, b.maxX) - Math.max(a.minX, b.minX);
		double z = Math.min(a.maxZ, b.maxZ) - Math.max(a.minZ, b.minZ);
		return x > SQUEEZE_OVERLAP && z > SQUEEZE_OVERLAP && a.minY < b.maxY && b.minY < a.maxY;
	}

	private static void squeezeSpeed(ServerPlayer player, boolean on) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);

		if (speed == null) {
			return;
		}

		speed.removeModifier(SQUEEZE);

		if (on) {
			speed.addOrUpdateTransientModifier(new AttributeModifier(SQUEEZE, SQUEEZE_SPEED - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}

	/** Players squeezing through an enemy's body now (tests). */
	public Set<UUID> squeezing() {
		return Set.copyOf(this.squeezing);
	}

	int now() {
		return this.host.playTicks();
	}

	/** One more path this tick? */
	boolean allowPath() {
		if (this.pathsLeft <= 0 || this.nodesLeft <= 0) {
			return false;
		}

		this.pathsLeft--;
		return true;
	}

	/** A search has expanded this many cells: they come off the tick's allowance. */
	void pathSearched(int expanded) {
		this.nodesLeft -= expanded;
		this.host.budget().add(TickBudget.Work.PATH_CELLS, expanded);
	}

	/**
	 * v0.6.2: how many cells a way being found may expand now — what is left of this tick's allowance, never less than
	 * {@value #SEARCH_STEP_MIN} (a search always moves on), never more than {@value #SEARCH_STEP_MAX} (one search never
	 * takes a tick alone: about 3 µs a cell, so a tick stays well under 15 ms).
	 */
	int searchAllowance() {
		return Math.clamp(this.nodesLeft, SEARCH_STEP_MIN, SEARCH_STEP_MAX);
	}

	/** Cells the way finders may still expand this tick (negative: a debt); for tests. */
	public int pathAllowance() {
		return this.nodesLeft;
	}

	/** A way finder over this round's map, as an enemy sees it (for tests and the overlay). */
	public EnemyPaths paths(boolean hunting) {
		return new EnemyPaths(this.host.level(), rules(hunting));
	}

	/**
	 * A way finder as a careful player walks (stage 15, the test bots): an enemy's that is not hunting, but round the
	 * gurneys instead of through them — and, v0.5.1, into the cabins of the lifts, which only enemies keep out of.
	 */
	public EnemyPaths walkerPaths() {
		return walkerPaths(pos -> false);
	}

	/**
	 * v0.6.4 (stage 24, «боты в обход ловушек»): the same, kept out of the cells {@code avoid} names as well — the traps a
	 * careful player walks round (trial.Traps#avoided), the doors whose bell hangs on the far side.
	 */
	public EnemyPaths walkerPaths(Predicate<BlockPos> avoid) {
		EnemyPaths.Rules rules = rules(false);
		return new EnemyPaths(this.host.level(), new EnemyPaths.Rules() {
			@Override
			public boolean opensDoors() {
				return rules.opensDoors();
			}

			@Override
			public boolean breaksBoards() {
				return rules.breaksBoards();
			}

			@Override
			public boolean forbidden(BlockPos pos) {
				return mapForbidden(pos) || Enemies.this.host.avoided(pos) || avoid.test(pos);
			}

			@Override
			public boolean inside(BlockPos pos) {
				return rules.inside(pos);
			}

			@Override
			public RoomGraph.Placed rooms() {
				return rules.rooms();
			}

			@Override
			public boolean shovesGurneys() {
				return false;
			}
		});
	}

	/**
	 * A way finder that leaves the rooms of the map out and searches the whole map, as before stage 12 (for tests that
	 * compare the two).
	 */
	public EnemyPaths pathsOverBlocks(boolean hunting) {
		EnemyPaths.Rules rules = rules(hunting);
		return new EnemyPaths(this.host.level(), new EnemyPaths.Rules() {
			@Override
			public boolean opensDoors() {
				return rules.opensDoors();
			}

			@Override
			public boolean breaksBoards() {
				return rules.breaksBoards();
			}

			@Override
			public boolean forbidden(BlockPos pos) {
				return rules.forbidden(pos);
			}

			@Override
			public boolean inside(BlockPos pos) {
				return rules.inside(pos);
			}
		});
	}

	EnemyPaths.Rules rules(boolean hunting) {
		return rules(hunting, hunting);
	}

	/** {@code breaksBoards}: it may tear boards off; {@code hunting}: it runs straight over snares it sees. */
	EnemyPaths.Rules rules(boolean breaksBoards, boolean hunting) {
		return new EnemyPaths.Rules() {
			@Override
			public boolean opensDoors() {
				return true;
			}

			@Override
			public boolean breaksBoards() {
				return breaksBoards;
			}

			@Override
			public boolean forbidden(BlockPos pos) {
				return Enemies.this.forbidden(pos) || !hunting && Enemies.this.host.avoided(pos);
			}

			@Override
			public boolean inside(BlockPos pos) {
				return Enemies.this.inside(pos);
			}

			@Override
			public RoomGraph.Placed rooms() {
				return Enemies.this.rooms;
			}
		};
	}

	boolean forbidden(BlockPos pos) {
		// v0.5.1: the cabins of the lifts and their doorways are out of every way of an enemy.
		return mapForbidden(pos) || keptOut(pos);
	}

	/** In a zone the map forbids the enemies (the ducts). */
	private boolean mapForbidden(BlockPos pos) {
		double x = pos.getX() + 0.5;
		double y = pos.getY() + 0.5;
		double z = pos.getZ() + 0.5;

		for (AABB box : this.forbidden) {
			if (box.contains(x, y, z)) {
				return true;
			}
		}

		return false;
	}

	boolean inside(BlockPos pos) {
		BoundingBox box = this.bounds != null ? this.bounds : this.host.mapBounds();
		return pos.getX() >= box.minX() && pos.getX() <= box.maxX() && pos.getY() >= box.minY() && pos.getY() <= box.maxY()
				&& pos.getZ() >= box.minZ() && pos.getZ() <= box.maxZ();
	}

	Host host() {
		return this.host;
	}

	// --- What brains ask ----------------------------------------------------------------------------------

	/** A number in [0, 1) from the round's seed, or the number a test forced. */
	double roll() {
		return this.forcedRoll != null ? this.forcedRoll : this.random.nextDouble();
	}

	RandomSource random() {
		return this.random;
	}

	/**
	 * For tests: every roll of a hiding spot search gives {@code value} (0 always finds, 1 never); {@code null} goes back to
	 * the round's seed.
	 */
	public void forceRolls(Double value) {
		this.forcedRoll = value;
	}

	/** The player hidden in a spot, if any. */
	Optional<ServerPlayer> occupant(HidingSpot spot) {
		for (ServerPlayer player : this.host.playersInPlay()) {
			Optional<Concealment> concealment = this.host.concealment(player.getUUID());

			if (concealment.isPresent() && concealment.get().hiding().hidden() && spot.spot().equals(concealment.get().spot())) {
				return Optional.of(player);
			}
		}

		return Optional.empty();
	}

	/** The known hiding spot at {@code spot} (the block a hidden player's feet are in). */
	Optional<HidingSpot> spotAt(BlockPos spot) {
		return this.spots.stream().filter(candidate -> candidate.spot().equals(spot)).findFirst();
	}

	/**
	 * The search point near {@code center} (within {@code radius}) this enemy should look at next: not visited yet, not
	 * taken by another enemy, close to the center and to the enemy. It is claimed for the enemy.
	 */
	Optional<BlockPos> claimPoint(EnemyBrain brain, Vec3 center, double radius, Set<BlockPos> visited) {
		Vec3 from = brain.mob().position();
		BlockPos best = null;
		double bestScore = Double.POSITIVE_INFINITY;

		for (BlockPos point : this.searchPoints) {
			Vec3 at = Vec3.atBottomCenterOf(point);
			double fromCenter = EnemyNavigator.horizontal(at, center);

			// It looks around on the floor where the trail went cold, not on the one above or below (stage 6).
			if (fromCenter > radius || Math.abs(at.y - center.y) > FLOOR_HEIGHT || visited.contains(point) || takenByAnother(point, brain)) {
				continue;
			}

			double score = fromCenter + 0.5 * EnemyNavigator.horizontal(at, from) + this.random.nextDouble();

			if (score < bestScore) {
				best = point;
				bestScore = score;
			}
		}

		if (best != null) {
			this.claims.put(best, new Claim(brain, now() + CLAIM_TICKS));
		}

		return Optional.ofNullable(best);
	}

	/**
	 * The hiding spots this enemy checks around {@code center}: the {@code count} best by weight — nearer is likelier, a
	 * spot checked a moment ago less so — leaving out those another enemy is checking. A spot the enemy saw someone get
	 * into ({@code certain}) comes first. All of them are claimed for the enemy.
	 */
	List<HidingSpot> plan(EnemyBrain brain, Vec3 center, double radius, HidingSpot certain, int count) {
		int now = now();
		List<Weighted> weighted = new ArrayList<>();

		for (HidingSpot spot : this.spots) {
			if (certain != null && spot.spot().equals(certain.spot())) {
				continue;
			}

			Vec3 where = Vec3.atBottomCenterOf(spot.spot());
			double distance = where.distanceTo(center);

			// The hiding spots of the floor where the target vanished, not of the one above or below (stage 6).
			if (distance > radius || Math.abs(where.y - center.y) > FLOOR_HEIGHT || takenByAnother(spot.spot(), brain)) {
				continue;
			}

			double weight = 1.0 / (1.0 + distance / 4.0);
			Integer at = this.checked.get(spot.spot());

			if (at != null && now - at < CHECKED_TICKS) {
				weight -= 0.5;
			}

			weighted.add(new Weighted(spot, weight + this.random.nextDouble() * 0.01));
		}

		weighted.sort(Comparator.comparingDouble(Weighted::weight).reversed());
		List<HidingSpot> plan = new ArrayList<>();

		if (certain != null) {
			plan.add(certain);
		}

		for (Weighted candidate : weighted) {
			if (plan.size() >= count + (certain != null ? 1 : 0)) {
				break;
			}

			plan.add(candidate.spot());
		}

		for (HidingSpot spot : plan) {
			this.claims.put(spot.spot(), new Claim(brain, now + CLAIM_TICKS));
		}

		return plan;
	}

	private record Weighted(HidingSpot spot, double weight) {
	}

	private boolean takenByAnother(BlockPos pos, EnemyBrain brain) {
		Claim claim = this.claims.get(pos);
		return claim != null && claim.brain() != brain && claim.until() >= now();
	}

	void releaseClaims(EnemyBrain brain) {
		this.claims.values().removeIf(claim -> claim.brain() == brain);
	}

	void markChecked(HidingSpot spot) {
		this.checked.put(spot.spot(), now());
	}

	/** Whether an enemy looked into the hiding spot at {@code spot} within {@value #CHECKED_TICKS} ticks. */
	boolean checkedRecently(BlockPos spot) {
		Integer at = this.checked.get(spot);
		return at != null && now() - at < CHECKED_TICKS;
	}

	/** Who claimed a search point or hiding spot (for tests: different enemies take different places). */
	public Optional<EnemyBrain> claimedBy(BlockPos pos) {
		Claim claim = this.claims.get(pos);
		return claim == null || claim.until() < now() ? Optional.empty() : Optional.of(claim.brain());
	}

	// --- Detections and alarms ---------------------------------------------------------------------------

	void detected(EnemyBrain brain, ServerPlayer player) {
		this.detections++;
		Polnoch.LOGGER.info("Enemy {} spotted {} ({} detections in the round)", brain.kind(), player.getName().getString(), this.detections);
		post(EventKind.DETECTED, brain, player);
	}

	/** An event of an enemy and a player, at the player. */
	private void post(EventKind kind, EnemyBrain brain, ServerPlayer player) {
		this.host.post(TrialEvent.at(kind, brain.kind().toString(), player.getUUID(), player.position()).by(brain.mob().getId()));
	}

	/** {@code brain} spotted {@code target}: a shout every enemy within its radius hears. */
	void alarm(EnemyBrain brain, ServerPlayer target) {
		EnemyEntity mob = brain.mob();
		Noise noise = this.host.noise(mob.getEyePosition(), NoiseKind.SHOUT, brain.definition().shoutRadius(), Optional.empty());
		this.alarms.put(noise.serial(), new Alarm(brain, target.getUUID(), target.position(), now()));
		// The shout itself is the enemy's «spotted» line (stage 10: the round says it when it hears of the detection).
		mob.gesture(EnemyGesture.SCREAM, 0);
	}

	/** The alarm behind a shout noise. */
	Optional<Alarm> alarm(long serial) {
		return Optional.ofNullable(this.alarms.get(serial));
	}

	// --- Grabs ---------------------------------------------------------------------------------------------

	/** Whether an enemy holds the player. */
	public boolean grabbed(UUID player) {
		return this.grabs.containsKey(player);
	}

	/** v0.5.1: whoever holds the player lets go (a lift's doors shut between them). */
	public void free(UUID player) {
		Grab grab = this.grabs.get(player);

		if (grab != null) {
			release(grab);
		}
	}

	/** The enemy that holds the player, if any (stage 5: a shocker or «Искра» stuns it). */
	public Optional<EnemyBrain> holder(UUID player) {
		Grab grab = this.grabs.get(player);
		return grab == null ? Optional.empty() : Optional.of(grab.brain);
	}

	/**
	 * The enemy lets go of whoever it holds (stage 7: «Громила» shocked, «Ползун» caught by the light): the player is free
	 * and gets the respite after a grab.
	 */
	void letGo(EnemyBrain brain) {
		for (Grab grab : List.copyOf(this.grabs.values())) {
			if (grab.brain == brain) {
				release(grab);
			}
		}
	}

	/** Whether this enemy holds someone. */
	boolean holding(EnemyBrain brain) {
		return this.grabs.values().stream().anyMatch(grab -> grab.brain == brain);
	}

	/** The player this enemy holds. */
	Optional<UUID> heldBy(EnemyBrain brain) {
		return this.grabs.values().stream().filter(grab -> grab.brain == brain).map(grab -> grab.player).findFirst();
	}

	/**
	 * Whether an enemy may grab the player now: not while the respite after their last grab runs
	 * ({@code attacks.grab_respite_seconds}).
	 */
	public boolean mayGrab(UUID player) {
		return now() >= this.noGrabBefore.getOrDefault(player, Integer.MIN_VALUE);
	}

	/**
	 * Whether {@code brain} may swing at the player now: not while the respite after a hit or a grab runs
	 * ({@code attacks.hit_respite_seconds}), and not while another enemy swings at them. Without this a player among
	 * several enemies was held and hit by them in turns with nothing to do about it (the first playtest of v0.1.0).
	 */
	public boolean mayAttack(EnemyBrain brain, UUID player) {
		if (now() < this.noHitBefore.getOrDefault(player, Integer.MIN_VALUE)) {
			return false;
		}

		Swing swing = this.swings.get(player);
		return swing == null || swing.brain() == brain || now() > swing.until() || !this.brains.contains(swing.brain());
	}

	/** {@code brain} starts its swing at the player: nobody else swings at them for {@code ticks}. */
	void swingStarted(EnemyBrain brain, UUID player, int ticks) {
		this.swings.put(player, new Swing(brain, now() + ticks + 1));
	}

	/** A hit landed on the player: the respite before the next one. */
	void hitLanded(EnemyBrain brain, ServerPlayer player) {
		respite(this.noHitBefore, player.getUUID(), brain.definition().attacks().hitRespiteSeconds());
		post(EventKind.HIT, brain, player);
	}

	/** Ticks of the respite from grabs the player has left (0 — none): tests and the debug overlay. */
	public int grabRespite(UUID player) {
		Integer until = this.noGrabBefore.get(player);
		return until == null ? 0 : Math.max(0, until - now());
	}

	private void respite(Map<UUID, Integer> until, UUID player, double seconds) {
		if (seconds > 0) {
			until.merge(player, now() + (int) Math.round(seconds * 20), Math::max);
		}
	}

	/** {@code brain} grabs {@code player}: held in front of it until they break free or are thrown. */
	boolean grab(EnemyBrain brain, ServerPlayer player) {
		if (this.grabs.containsKey(player.getUUID()) || holding(brain) || !mayGrab(player.getUUID())) {
			return false;
		}

		Grab grab = new Grab(brain, player.getUUID());
		this.grabs.put(player.getUUID(), grab);
		player.setSprinting(false);
		this.host.body(player.getUUID()).ifPresent(body -> body.setGrabbed(player, brain.mob().getId(), 0.0));
		InteractionManager.get(player).ifPresent(manager -> manager.interrupt(player, "message.polnoch.interaction.grabbed"));
		Sfx.play(this.host.level(), player.position().add(0.0, 1.0, 0.0), Sfx.ENEMY_GRAB, SoundSource.HOSTILE);
		hold(grab, player);
		post(EventKind.GRABBED, brain, player);
		return true;
	}

	/** A press of the jump key by a grabbed player. */
	public void struggle(ServerPlayer player) {
		Grab grab = this.grabs.get(player.getUUID());

		if (grab == null || grab.lastPress == now()) {
			return;
		}

		grab.lastPress = now();
		grab.progress = Math.min(1.0, grab.progress + grab.brain.definition().attacks().strugglePerPress());
	}

	/** How far a grabbed player got breaking free, 0–1 (0 when not grabbed). */
	public double struggleProgress(UUID player) {
		Grab grab = this.grabs.get(player);
		return grab == null ? 0.0 : grab.progress;
	}

	private void tickGrabs() {
		for (Grab grab : List.copyOf(this.grabs.values())) {
			Optional<ServerPlayer> player = this.host.player(grab.player).filter(online -> online.level() == this.host.level());

			// v0.5.2: whoever is switched to spectator or creative mode in its arms is let go, like one who is down.
			if (player.isEmpty() || !this.host.exposed(grab.player) || !this.brains.contains(grab.brain) || grab.brain.stunned()) {
				release(grab);
				continue;
			}

			EnemyDefinition.Attacks attacks = grab.brain.definition().attacks();
			grab.ticks++;

			if (grab.progress >= 1.0) {
				// Checked before the fade: a press tops the progress up to exactly 1.
				breakFree(grab, player.get());
				continue;
			}

			grab.progress = Math.max(0.0, grab.progress - STRUGGLE_FADE);

			int grabTicks = (int) Math.round(attacks.grabSeconds() * 20);

			if (!grab.brain.definition().behavior().drags() && grab.ticks == Math.max(1, grabTicks - grab.brain.throwLead())) {
				// Stage 8: the heave starts ahead, so the fling of the animation comes with the throw.
				grab.brain.mob().gesture(EnemyGesture.THROW, 0);
			}

			if (grab.ticks >= grabTicks || grab.brain.dragged()) {
				if (grab.brain.definition().behavior().drags()) {
					takeAway(grab, player.get());
				} else {
					throwAway(grab, player.get());
				}
			} else {
				hold(grab, player.get());
				this.host.body(grab.player).ifPresent(body -> body.setGrabbed(player.get(), grab.brain.mob().getId(), grab.progress));
			}
		}
	}

	/**
	 * Keeps the player in front of the enemy: at {@link #HOLD_SPOTS the first free spot} — straight ahead at the hold
	 * distance if the walls allow, else a little to a side (the enemy turns to them), else closer. Stage 8: at the grab
	 * exactly there — the holder's animation grips the player's arms and looks them in the eyes at the hold distance
	 * (closer, the held player's camera is in the holder's face) — and after that only when they are a quarter of a block
	 * off every free spot, so the turns of the holder's head do not shake them.
	 */
	private void hold(Grab grab, ServerPlayer player) {
		Vec3 first = null;

		for (double[] spot : HOLD_SPOTS) {
			Vec3 at = holdSpot(grab, player, spot[0], spot[1]);

			if (!this.host.level().noCollision(player, player.getBoundingBox().move(at.subtract(player.position())))) {
				continue;
			}

			if (grab.placed && player.position().distanceTo(at) <= 0.25) {
				first = player.position();
				break;
			}

			if (first == null) {
				first = at;

				if (!grab.placed) {
					break;
				}
			}
		}

		Vec3 to = first != null ? first : holdSpot(grab, player, 0.45, 0.0);

		if (player.position().distanceTo(to) > 0.02) {
			player.teleport(new TeleportTransition(this.host.level(), to, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
		}

		grab.placed = true;
		player.setDeltaMovement(Vec3.ZERO);
	}

	/** A spot {@code distance} in front of the holder, turned {@code degrees} from where it looks. */
	private static Vec3 holdSpot(Grab grab, ServerPlayer player, double distance, double degrees) {
		EnemyEntity mob = grab.brain.mob();
		Vec3 spot = mob.position().add(mob.lookDirection().yRot((float) Math.toRadians(degrees)).scale(distance));
		// Stage 7: a crawler holds its player on their own floor, whatever wall it clings to.
		return grab.brain.climbs() ? new Vec3(spot.x, player.getY(), spot.z) : spot;
	}

	/** The player broke free: the enemy is stunned, the player stumbles away from it. */
	private void breakFree(Grab grab, ServerPlayer player) {
		release(grab);
		EnemyEntity mob = grab.brain.mob();
		grab.brain.stun();
		Vec3 away = player.position().subtract(mob.position()).multiply(1, 0, 1);
		away = away.lengthSqr() < 1e-4 ? mob.lookDirection() : away.normalize();
		push(player, away.scale(0.6).add(0, 0.25, 0));
		Sfx.play(this.host.level(), mob.position().add(0.0, 1.0, 0.0), Sfx.ENEMY_STUN, SoundSource.HOSTILE);
		Polnoch.LOGGER.info("{} broke free from enemy {}", player.getName().getString(), grab.brain.kind());
		post(EventKind.BROKE_FREE, grab.brain, player);
	}

	/** Not free in time: thrown away and hurt. */
	private void throwAway(Grab grab, ServerPlayer player) {
		release(grab);
		EnemyDefinition.Attacks attacks = grab.brain.definition().attacks();
		push(player, grab.brain.mob().lookDirection().scale(attacks.throwSpeed()).add(0, 0.35, 0));
		Sfx.play(this.host.level(), player.position().add(0.0, 1.0, 0.0), Sfx.ENEMY_THROW, SoundSource.HOSTILE);
		grab.brain.thrown();
		post(EventKind.THROWN, grab.brain, player);
		this.host.hurt(player, attacks.throwDamagePercent());
		Polnoch.LOGGER.info("Enemy {} threw {}", grab.brain.kind(), player.getName().getString());
	}

	/**
	 * Stage 7, «Ползун»: not free in time — dragged into the shaft. The player is struck down where the drag ended (by
	 * its vent), and only a teammate can get them up.
	 */
	private void takeAway(Grab grab, ServerPlayer player) {
		release(grab);
		EnemyDefinition.Attacks attacks = grab.brain.definition().attacks();
		Sfx.play(this.host.level(), player.position().add(0.0, 1.0, 0.0), Sfx.ENEMY_THROW, SoundSource.HOSTILE);
		grab.brain.thrown();
		grab.brain.dragDone();
		post(EventKind.THROWN, grab.brain, player);
		this.host.hurt(player, attacks.throwDamagePercent());
		Polnoch.LOGGER.info("Enemy {} dragged {} away", grab.brain.kind(), player.getName().getString());
	}

	private static void push(ServerPlayer player, Vec3 velocity) {
		player.setDeltaMovement(velocity);
		player.connection.send(new ClientboundSetEntityMotionPacket(player));
	}

	private void release(Grab grab) {
		this.grabs.remove(grab.player);
		grab.brain.dragDone();
		// However the grab ended, the player gets a respite: nobody grabs them at once, nobody hits them at once.
		EnemyDefinition.Attacks attacks = grab.brain.definition().attacks();
		respite(this.noGrabBefore, grab.player, attacks.grabRespiteSeconds());
		respite(this.noHitBefore, grab.player, attacks.hitRespiteSeconds());
		this.host.player(grab.player).ifPresent(player -> this.host.body(grab.player).ifPresent(body -> body.setGrabbed(player, -1, 0.0)));
	}

	// --- Debug overlay -------------------------------------------------------------------------------------

	/** What the AI debug overlay shows: every enemy with its state, cone, path and what it knows. */
	public EnemyDebugPayload debugPayload() {
		List<EnemyDebugPayload.EnemyLine> lines = new ArrayList<>();

		for (EnemyBrain brain : this.brains) {
			lines.add(brain.debugLine(DEBUG_PATH_POINTS));
		}

		return new EnemyDebugPayload(lines);
	}
}
