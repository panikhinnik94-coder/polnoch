package dev.polnoch.trial;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.gear.LootTable;
import dev.polnoch.gear.Kit;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.data.ContentManager;
import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.Motion;
import dev.polnoch.core.TickBudget;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.enemy.Enemies;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.gear.Gear;
import dev.polnoch.gear.Loadout;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.map.MapObject;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.net.MoveRejectedPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.net.StealthDebugPayload;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.net.WatchersPayload;
import dev.polnoch.objective.HandLift;
import dev.polnoch.objective.ObjectiveTracker;
import dev.polnoch.objective.RoundContext;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.objective.Shelving;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.objective.TaskType;
import dev.polnoch.objective.UseResult;
import dev.polnoch.ping.Pings;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PlayerSnapshot;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.LightField;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Senses;
import dev.polnoch.stealth.StealthState;
import dev.polnoch.trial.instance.BlockPlacer;
import dev.polnoch.trial.instance.TrialInstance;
import dev.polnoch.trial.script.Director;
import dev.polnoch.trial.script.EventBus;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.ScriptRuntime;
import dev.polnoch.trial.script.TrialEvent;
import dev.polnoch.trial.script.ZoneTracker;

/**
 * One round of a trial: the state machine ({@link RoundState}), its players and their bodies, its instance and its parts
 * (docs/architecture/trial.md, «Подсистемы раунда»). The parts — bodies, zones, objectives, the script and the director,
 * marks, senses, enemies, gear, traps and the record — are {@link RoundSystem}s: the round prepares, starts, ticks (in
 * the order of {@link #systems()}, timing each for the tick budget) and stops them, and they tell one another what
 * happened through the round's bus ({@link #post}). Noises, objects, the trial panel and the results have classes of their
 * own ({@link RoundNoise}, {@link RoundObjects}, {@code RoundHud}, {@code RoundResults}). Everything runs on the server
 * thread, driven by {@link TrialManager}.
 */
public final class Round implements RoundContext, Body.Host, Concealment.Host, Senses.Host, Enemies.Host, Gear.Host, LightField.Host {
	/** Time per tick a round may spend placing its map. */
	static final long PLACEMENT_BUDGET_NANOS = 6_000_000L;
	/** When nobody in play is on their feet and nobody can get up alone, the unconscious drop out after this. */
	static final int ALL_DOWN_TICKS = 60;
	/** The tasks whose item somebody who leaves the round drops where they stand: the others need it. */
	private static final Set<TaskType> KEY_ITEM_TASKS = Set.of(TaskType.COLLECT, TaskType.DELIVER, TaskType.SHELVES, TaskType.POST);
	/** Stage 17: a host sent after the players by a group of places comes out of the one about this far from the nearest. */
	private static final double HUNT_DISTANCE = 32.0;

	private final int id;
	private final Identifier trialId;
	private final TrialDefinition definition;
	private final MapTemplate map;
	private final BalanceDefinition balance;
	private final TrialDefinition.Timings timings;
	private final long seed;
	private final MinecraftServer server;
	private final TrialManager manager;
	private final EventBus events;
	private final Map<UUID, Participant> participants = new LinkedHashMap<>();
	private final RoundObjects objects;
	private final Set<Identifier> keyItems = new HashSet<>();
	private final ObjectiveTracker objectives;
	private final ScriptRuntime script;
	private final Director director;
	private final ZoneTracker zones;
	private final Pings pings;
	private final RoundNoise noise;
	private final TickBudget budget = new TickBudget();
	private final LightField light;
	private final RoundAtmosphere atmosphere;
	private final Senses senses;
	/** The room graph where the instance put the map (stage 12), made when first asked. */
	private RoomGraph.Placed placedRooms;
	private final Enemies enemies;
	private final RoundGear gear;
	private final Traps traps;
	/** v0.6.4: the doors of the seed — boarded up and locked by the round's seed. */
	private final RoundDoors doors;
	/** v0.5.1: the lifts of the trial. */
	private final RoundLift lifts;
	/** v0.5.1: the marks of the things the current tasks want (the glow of the clients). */
	private final RoundMarks marks;
	/** Stage 7: the surveillance cameras and the players who watch them; the threat director and the difficulty. */
	private final RoundCameras cameras;
	private final ThreatDirector threat;
	private Identifier difficultyId;
	private DifficultyDefinition difficulty;
	/** Stage 15: the power sections of the trial and the hospital's things (IV stands, gurneys). */
	private final RoundPower power;
	private final RoundProps props;
	/** Stage 16: the plant's things — heat, belts, steam, pipes, embers. */
	private final RoundFoundry foundry;
	/** Stage 17: the archive's things — the scale of silence, creaky boards, mobile stacks, racks that come down, lamps, books. */
	private final RoundArchive archive;
	private final RoundRecorder record;
	/** Stage 10: the sound of the round — the moods of its players, the accents, the voices. */
	private final RoundSound sound;
	private final RoundHud hudPanel;
	private final RoundResults resultsBoard;
	private final List<RoundSystem> systems;
	private final boolean enemiesOn;
	private final boolean lobby;
	private UUID host;
	private final List<RoundState> history = new ArrayList<>();
	private RoundState state = RoundState.WAITING;
	private int ticks;
	private int stateTicks;
	private int playTicks;
	private int noPlayersTicks;
	private int allDownTicks;
	private boolean skipRequested;
	private boolean noInstanceShown;
	private TrialInstance instance;
	private BlockPlacer placer;
	private RoundOutcome outcome = RoundOutcome.NONE;
	private TrialResults results;

	Round(int id, Identifier trialId, TrialDefinition definition, BalanceDefinition balance, RoundOptions options, MinecraftServer server, TrialManager manager) {
		this.id = id;
		this.trialId = trialId;
		this.definition = definition;
		this.map = definition.mapTemplate();
		this.balance = balance;
		this.timings = options.instant() ? definition.timings().instant() : definition.timings();
		this.seed = options.seed().orElseGet(() -> ThreadLocalRandom.current().nextLong());
		this.server = server;
		this.manager = manager;
		this.events = new EventBus("Round #" + id);
		this.budget.name("Round #" + id + " (" + trialId + ")");
		this.objects = new RoundObjects(this);
		this.objectives = new ObjectiveTracker(this, definition);
		this.script = new ScriptRuntime(this, definition);
		this.director = new Director(this, definition.scenes());
		this.zones = new ZoneTracker(this);
		this.pings = new Pings(this);
		this.noise = new RoundNoise(this);
		this.light = new LightField(this);
		this.senses = new Senses(this);
		this.enemies = new Enemies(this);
		this.gear = new RoundGear(this);
		this.traps = new Traps(this);
		this.doors = new RoundDoors(this);
		this.lifts = new RoundLift(this);
		this.marks = new RoundMarks(this);
		this.cameras = new RoundCameras(this);
		this.difficultyId = options.difficulty();
		this.difficulty = difficultyOf(id, options.difficulty());
		this.threat = new ThreatDirector(this);
		this.power = new RoundPower(this);
		this.props = new RoundProps(this);
		this.foundry = new RoundFoundry(this);
		this.archive = new RoundArchive(this);
		this.atmosphere = new RoundAtmosphere(this);
		this.sound = new RoundSound(this);
		this.record = new RoundRecorder(this);
		this.hudPanel = new RoundHud(this);
		this.resultsBoard = new RoundResults(this);
		this.enemiesOn = options.enemies();
		this.lobby = options.lobby();
		this.history.add(RoundState.WAITING);

		for (TaskDefinition task : definition.allTasks()) {
			if (KEY_ITEM_TASKS.contains(task.type())) {
				task.item().ifPresent(this.keyItems::add);
			}
		}

		// The order of the work in a playing tick (and of preparing, starting and stopping the parts).
		this.systems = List.of(
				RoundSystem.of("bodies", this::tickBodies),
				RoundSystem.of("zones", this.zones::tick).onPrepare(this.zones::setUp),
				RoundSystem.of("objectives", this.objectives::tick).onStart(this.objectives::start),
				RoundSystem.of("marks", this.marks::tick).onStop(this.marks::clear),
				RoundSystem.of("script", this.script::tick).onStart(this.script::start),
				RoundSystem.of("director", this.director::tick).onStop(this.director::stopAll),
				RoundSystem.of("lift", this.lifts::tick).onStop(this.lifts::clear),
				RoundSystem.of("pings", this.pings::tick),
				RoundSystem.of("senses", this.senses::tick),
				RoundSystem.of("enemies", this.enemies::tick).onStart(this::startEnemies).onStop(this.enemies::removeAll),
				RoundSystem.of("gear", this.gear::tick).onPrepare(this.gear::setUp).onStop(this.gear::clear),
				// v0.6.4: the doors of the seed shut before the traps hang (no bell or spring over a shut door).
				RoundSystem.of("doors", () -> {
				}).onPrepare(() -> this.doors.setUp(playersCount())).onStop(this.doors::clear),
				RoundSystem.of("traps", this.traps::tick).onPrepare(() -> this.traps.setUp(playersCount())).onStop(this.traps::clear),
				RoundSystem.of("cameras", this.cameras::tick).onPrepare(this.cameras::setUp).onStop(this.cameras::clear),
				RoundSystem.of("props", this.props::tick),
				RoundSystem.of("foundry", this.foundry::tick).onPrepare(this.foundry::setUp).onStop(this.foundry::clear),
				RoundSystem.of("archive", this.archive::tick).onPrepare(this.archive::setUp).onStop(this.archive::clear),
				RoundSystem.of("atmosphere", this.atmosphere::tick).onStop(this.atmosphere::clear),
				RoundSystem.of("threat", this.threat::tick).onStart(this.threat::start).onStop(this.threat::stop),
				RoundSystem.of("sound", this.sound::tick).onStart(this.sound::start).onStop(this.sound::stop),
				RoundSystem.of("record", this.record::tick).onStart(this.record::start));

		this.events.subscribe(this.script::onEvent);
		this.events.subscribe(this.threat::onEvent);
		this.events.subscribe(this.sound::onEvent);
		this.events.subscribe(event -> this.manager.eventPosted(this, event));
		this.events.subscribe(this.record::event);
	}

	// --- Accessors -------------------------------------------------------------------------------------

	@Override
	public int id() {
		return this.id;
	}

	public Identifier trialId() {
		return this.trialId;
	}

	public TrialDefinition definition() {
		return this.definition;
	}

	@Override
	public long seed() {
		return this.seed;
	}

	public RoundState state() {
		return this.state;
	}

	/** Every state the round went through, in order. */
	public List<RoundState> history() {
		return List.copyOf(this.history);
	}

	public RoundOutcome outcome() {
		return this.outcome;
	}

	public Optional<TrialResults> results() {
		return Optional.ofNullable(this.results);
	}

	public Optional<TrialInstance> instance() {
		return Optional.ofNullable(this.instance);
	}

	public Optional<BlockPlacer> placer() {
		return Optional.ofNullable(this.placer);
	}

	public Collection<Participant> participants() {
		return List.copyOf(this.participants.values());
	}

	public Optional<Participant> participant(UUID player) {
		return Optional.ofNullable(this.participants.get(player));
	}

	public ObjectiveTracker objectives() {
		return this.objectives;
	}

	public ScriptRuntime script() {
		return this.script;
	}

	public Director director() {
		return this.director;
	}

	public ZoneTracker zones() {
		return this.zones;
	}

	/** Team marks of the round. */
	public Pings pings() {
		return this.pings;
	}

	/** The latest noises, oldest first ({@link RoundNoise}). */
	@Override
	public List<Noise> noises() {
		return this.noise.all();
	}

	/** How many noises the round has made so far (the serial the next one gets). */
	@Override
	public long noiseCount() {
		return this.noise.count();
	}

	/** The noises made since the round had made {@code count} of them, oldest first. */
	public List<Noise> noisesSince(long count) {
		return this.noise.since(count);
	}

	/** The light of the round (stage 22): the light of the blocks and the sources of {@code /polnoch light}. */
	public LightField light() {
		return this.light;
	}

	/** Stage 9: the picture of the round — the zone's atmosphere, the light sources the clients draw, emergency lights. */
	public RoundAtmosphere atmosphere() {
		return this.atmosphere;
	}

	/** Stage 10: the sound of the round — the moods of its players, the accents, the voices. */
	public RoundSound sound() {
		return this.sound;
	}

	/** An enemy says what its voice has for a moment (stage 10). */
	@Override
	public void bark(EnemyBrain brain, String cue) {
		this.sound.bark(brain, cue);
	}

	/** What the playing ticks of the round cost (stage 22): the tick budget test reads it. */
	@Override
	public TickBudget budget() {
		return this.budget;
	}

	/** The parts of the round in the order of the work in a tick. */
	public List<RoundSystem> systems() {
		return this.systems;
	}

	/** The file of the round's record (stage 22), once the play began and the file could be written. */
	/** Stage 11: the round in two dimensions, for the replay of the results screen (tests read it). */
	public ReplayPayload replay(UUID viewer) {
		return this.record.replay().build(viewer);
	}

	public Optional<Path> recordFile() {
		return this.record.file();
	}

	/** v0.6.3: the record of the round is closed and all of it is on disk (it is written off the server thread). */
	public boolean recordWritten() {
		return this.record.written();
	}

	/** Stealth of the round: hiding spots, how noises spread, what enemies see and hear. */
	public Senses senses() {
		return this.senses;
	}

	/** Enemies of the round (stage 4): their brains, grabs, hiding spots, detections. */
	public Enemies enemies() {
		return this.enemies;
	}

	/** Gear of the round (stage 5): loadouts, the round inventory, consumables, the lock pick, modules, loot. */
	public RoundGear gear() {
		return this.gear;
	}

	/** The traps of the round's map: tripwires (stage 6), the traps of stage 7. */
	/** v0.5.1: the lifts of the trial. */
	public RoundLift lifts() {
		return this.lifts;
	}

	/** v0.5.1: the marks of the things the current tasks want. */
	public RoundMarks marks() {
		return this.marks;
	}

	public Traps traps() {
		return this.traps;
	}

	/** v0.6.4 (stage 24): the doors of the seed this round boarded up and locked. */
	public RoundDoors doors() {
		return this.doors;
	}

	/** The surveillance cameras of the round's map and their operators (stage 7). */
	public RoundCameras cameras() {
		return this.cameras;
	}

	/** «Режиссёр угрозы» and «Диктор»'s rating of the broadcast (stage 7). */
	public ThreatDirector threat() {
		return this.threat;
	}

	/** The difficulty of the round (stage 7); {@link DifficultyDefinition#PLAIN} when its file is not loaded. */
	public DifficultyDefinition difficulty() {
		return this.difficulty;
	}

	public Identifier difficultyId() {
		return this.difficultyId;
	}

	private static DifficultyDefinition difficultyOf(int id, Identifier difficulty) {
		return ContentManager.DIFFICULTY.get(difficulty).orElseGet(() -> {
			if (!difficulty.equals(DifficultyDefinition.NORMAL)) {
				Polnoch.LOGGER.warn("Round #{}: no difficulty {}; the trial as it is", id, difficulty);
			}

			return DifficultyDefinition.PLAIN;
		});
	}

	/**
	 * Another difficulty for a round that still gathers its players (the host of a lobby room, {@code /polnoch trial
	 * difficulty}): its traps, enemies and loot are set up when the wait is over.
	 *
	 * @throws TrialException when the round no longer waits or the difficulty is not loaded
	 */
	public void setDifficulty(Identifier difficulty) throws TrialException {
		if (this.state != RoundState.WAITING) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.difficulty.too_late"));
		}

		if (ContentManager.DIFFICULTY.get(difficulty).isEmpty()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.difficulty.unknown", difficulty.toString()));
		}

		this.difficultyId = difficulty;
		this.difficulty = difficultyOf(this.id, difficulty);
		Polnoch.LOGGER.info("Round #{}: difficulty {}", this.id, difficulty);
	}

	/** Whether the trial's enemies come into this round (tests of other systems start rounds without them). */
	public boolean enemiesOn() {
		return this.enemiesOn;
	}

	/** The pools of the loot tables: the difficulty's when it names them, otherwise the trial's (stage 7). */
	public LootTable.Difficulty lootDifficulty() {
		return this.difficulty.loot().orElse(this.definition.loot().difficulty());
	}

	/** The power sections of the trial (stage 15). */
	public RoundPower power() {
		return this.power;
	}

	/** The plant's things (stage 16): heat, belts, steam, pipes, embers. */
	public RoundFoundry foundry() {
		return this.foundry;
	}

	/** The archive's things (stage 17): the scale of silence, creaky boards, mobile stacks, racks, lamps, books. */
	public RoundArchive archive() {
		return this.archive;
	}

	/** Stage 17: the mobile stacks of the archive, for the task «Дела». */
	@Override
	public Optional<Shelving> shelving() {
		return this.archive.stacks().bays().isEmpty() ? Optional.empty() : Optional.of(this.archive.stacks());
	}

	/** Stage 17: how full the scale of silence is (the Librarian goes her round by it). */
	@Override
	public double silence() {
		return this.archive.silence();
	}

	/** Stage 17: the Librarian leaves a book on the floor. */
	@Override
	public void scatter(BlockPos near, int enemy) {
		if (this.instance != null) {
			this.archive.scatter(near);
		}
	}

	/** IV stands and gurneys (stage 15). */
	public RoundProps props() {
		return this.props;
	}

	@Override
	public List<Enemies.Breaker> breakers() {
		return this.instance == null ? List.of() : this.power.breakers();
	}

	@Override
	public void pullBreaker(String section, int enemy) {
		this.power.pull(section, enemy);
	}

	/** Stage 16: the steam valves of the plant as they stand now. */
	@Override
	public List<Enemies.Valve> valves() {
		return this.instance == null ? List.of() : this.foundry.valves();
	}

	/** Stage 16: an enemy (its entity id) opened a steam valve. */
	@Override
	public void openValve(BlockPos pos, int enemy) {
		if (this.instance != null) {
			this.foundry.setValve(pos, true, Optional.empty());
		}
	}

	/** Stage 16: the poker of an enemy touched the floor here. */
	@Override
	public void embers(BlockPos pos) {
		if (this.instance != null) {
			this.foundry.embers(pos);
		}
	}

	// --- What the script of stage 15 does with the enemies and the players ----------------------------------

	/** An enemy of a kind comes out at the first point of a route, unless one of its kind is in the round already. */
	public Optional<EnemyBrain> spawnEnemy(Identifier kind, String route) {
		if (!this.enemiesOn || this.instance == null) {
			return Optional.empty();
		}

		Optional<EnemyBrain> present = this.enemies.first(kind);

		if (present.isPresent()) {
			return present;
		}

		List<BlockPos> points = this.map.route(route).orElse(List.of()).stream().map(this::toWorld).toList();

		if (points.isEmpty()) {
			Polnoch.LOGGER.warn("Round #{}: no route {} for {}", this.id, route, kind);
			return Optional.empty();
		}

		Vec3 at = Vec3.atBottomCenterOf(points.getFirst());
		Vec3 towards = points.size() > 1 ? Vec3.atBottomCenterOf(points.get(1)) : at.add(0, 0, 1);
		return this.enemies.spawn(kind, points, at, EnemyBrain.yawTo(at, towards));
	}

	/** The enemy of a kind patrols another route from now on. */
	public void routeEnemy(Identifier kind, String route) {
		List<BlockPos> points = this.map.route(route).orElse(List.of()).stream().map(this::toWorld).toList();
		this.enemies.first(kind).ifPresent(brain -> brain.setRoute(points));
	}

	/** The enemy of a kind checks the beds of a zone one by one («обход палат»). */
	public boolean enemyRound(Identifier kind, String zone) {
		Optional<EnemyBrain> brain = this.enemies.first(kind);

		if (brain.isEmpty() || this.map.zone(zone).isEmpty()) {
			return false;
		}

		return brain.get().orderRound(this.enemies.bedsIn(zoneBox(zone), brain.get().mob().position()));
	}

	/**
	 * The enemy of a kind is put at an object (spawned there if it is not in the round) and runs at the nearest able player.
	 * Stage 17: of a group ({@code librarian_hunt_*}) — at the object some {@value #HUNT_DISTANCE} blocks from the nearest
	 * player: the team may be anywhere when the scene comes, and nobody has her at their back at once.
	 */
	public void enemyHunt(Identifier kind, String objectId) {
		List<ServerPlayer> able = playersAble();
		Optional<RoundObject> object = objectsNamed(objectId).stream().min(Comparator.comparingDouble(place -> {
			Vec3 at = Vec3.atBottomCenterOf(place.pos());
			return Math.abs(able.stream().mapToDouble(player -> player.position().distanceTo(at)).min().orElse(0.0) - HUNT_DISTANCE);
		}));

		if (object.isEmpty() || able.isEmpty() || !this.enemiesOn) {
			return;
		}

		Vec3 at = Vec3.atBottomCenterOf(object.get().pos());
		Optional<EnemyBrain> brain = this.enemies.first(kind).or(() -> this.enemies.spawn(kind, List.of(), at, 0.0F));
		ServerPlayer nearest = able.stream().min(Comparator.comparingDouble(player -> player.position().distanceToSqr(at))).orElseThrow();
		brain.ifPresent(enemy -> enemy.hunt(nearest, at));
	}

	/**
	 * Moves every player in play inside a zone to the same place of another zone of its size (the lift of stage 15):
	 * an interrupted hold, a hiding spot left behind, the same direction of the eyes.
	 */
	public int movePlayers(String from, String to) {
		Optional<MapZone> source = this.map.zone(from);
		Optional<MapZone> target = this.map.zone(to);

		if (source.isEmpty() || target.isEmpty() || this.instance == null) {
			return 0;
		}

		BlockPos offset = target.get().min().subtract(source.get().min());
		List<ServerPlayer> moving = playersInPlayIn(from);

		for (ServerPlayer player : moving) {
			InteractionManager.get(this.server).ifPresent(manager -> manager.interrupt(player, "message.polnoch.interaction.lost"));
			Vec3 at = player.position().add(offset.getX(), offset.getY(), offset.getZ());
			player.teleport(new TeleportTransition(this.instance.level(), at, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
			player.resetFallDistance();
		}

		Polnoch.LOGGER.info("Round #{}: {} player(s) moved from {} to {}", this.id, moving.size(), from, to);
		return moving.size();
	}

	/** A lobby room (stage 6): the wait for players has no timer, the host starts the round. */
	public boolean lobby() {
		return this.lobby;
	}

	/**
	 * The host of a lobby room: who made it, or, once they are gone, whoever has been in it longest. Empty for a round
	 * started by a command.
	 */
	public Optional<UUID> host() {
		if (!this.lobby) {
			return Optional.empty();
		}

		if (this.host == null || !this.participants.containsKey(this.host) || this.participants.get(this.host).left()) {
			this.host = this.participants.values().stream().filter(p -> !p.left() && p.role() != PlayerRole.SPECTATOR).map(Participant::id)
					.findFirst().orElse(null);
		}

		return Optional.ofNullable(this.host);
	}

	void setHost(UUID player) {
		this.host = player;
	}

	/** Whether the lobby room still gathers players (its host has not started it). */
	public boolean gathering() {
		return this.state == RoundState.WAITING;
	}

	/** The host starts the round of a lobby room: the briefing begins. */
	void startFromLobby() {
		if (this.lobby && this.state == RoundState.WAITING) {
			this.skipRequested = true;
		}
	}

	void setReady(UUID player, boolean ready) {
		Participant participant = this.participants.get(player);

		if (participant != null) {
			participant.setReady(ready);
		}
	}

	@Override
	public BalanceDefinition balance() {
		return this.balance;
	}

	/** Ticks since the round was created. */
	public int ticks() {
		return this.ticks;
	}

	@Override
	public int playTicks() {
		return this.playTicks;
	}

	/** Ticks in the current state. */
	int stateTicks() {
		return this.stateTicks;
	}

	TrialDefinition.Timings timings() {
		return this.timings;
	}

	MinecraftServer server() {
		return this.server;
	}

	public int timeLimitTicks() {
		double minutes = this.timings.timeLimitMinutes().orElse(this.balance.trialMinutes().limit());
		return (int) Math.round(minutes * 60 * 20);
	}

	public Component trialName() {
		return Component.translatable(this.definition.name());
	}

	// --- Participants ----------------------------------------------------------------------------------

	/** Adds a player while the group gathers ({@link RoundState#WAITING}), or a spectator at any time. */
	boolean add(ServerPlayer player, PlayerRole role) {
		if (this.participants.containsKey(player.getUUID())) {
			return false;
		}

		Participant participant = new Participant(player.getUUID(), player.getName().getString(), role, new Body(this), new Concealment(this), new Gear(this));
		// What they took last time is chosen already (stage 6: a second round with friends starts in two clicks).
		this.manager.lastLoadout(player.getUUID()).ifPresent(loadout -> participant.setLoadout(loadout.sanitized(this.balance)));
		this.participants.put(player.getUUID(), participant);

		if (this.state.playersInside()) {
			moveIn(player, participant, this.participants.size() - 1);
		} else if (role.inPlay() && !this.lobby) {
			// A lobby room has the button on its screen.
			player.sendSystemMessage(loadoutInvite());
		}

		return true;
	}

	/** "[Снаряжение]": opens the loadout screen before the round starts (stage 5). */
	private static Component loadoutInvite() {
		MutableComponent button = Component.translatable("message.polnoch.loadout.button")
				.withStyle(style -> style.withColor(ChatFormatting.AQUA).withUnderlined(true)
						.withClickEvent(new ClickEvent.RunCommand("/polnoch trial loadout"))
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable("message.polnoch.loadout.hover"))));
		return Component.translatable("message.polnoch.loadout.invite", button);
	}

	public int playersCount() {
		return (int) this.participants.values().stream().filter(p -> p.role() != PlayerRole.SPECTATOR).count();
	}

	Optional<ServerPlayer> online(Participant participant) {
		return participant.connected() ? Optional.ofNullable(this.server.getPlayerList().getPlayer(participant.id())) : Optional.empty();
	}

	/** Online players of the round (any role). */
	public List<ServerPlayer> connectedPlayers() {
		List<ServerPlayer> players = new ArrayList<>();

		for (Participant participant : this.participants.values()) {
			if (!participant.left()) {
				online(participant).ifPresent(players::add);
			}
		}

		return players;
	}

	// --- Ticking and states ----------------------------------------------------------------------------

	void tick() {
		this.ticks++;
		this.stateTicks++;

		switch (this.state) {
			case WAITING -> tickWaiting();
			case BRIEFING -> tickBriefing();
			case LOADING -> tickLoading();
			case PLAYING -> tickPlaying();
			case FINALE -> tickFinale();
			case RESULTS -> tickResults();
			case RETURNING -> returnEveryone();
			case CLOSED -> {
			}
		}

		flush();
		this.hudPanel.update();
	}

	/** Handles the queued events: triggers, listeners. Every entry point of the round ends with it. */
	public void flush() {
		this.events.drain();
	}

	private boolean stateOver(double seconds) {
		boolean over = this.skipRequested || this.stateTicks >= Math.round(seconds * 20);
		return over;
	}

	private void setState(RoundState next) {
		RoundState previous = this.state;
		this.state = next;
		this.stateTicks = 0;
		this.skipRequested = false;
		this.history.add(next);
		Polnoch.LOGGER.info("Round #{} ({}): {} -> {}", this.id, this.trialId, previous, next);
		post(TrialEvent.of(EventKind.STATE_CHANGED, next.id()));
		this.manager.stateChanged(this, previous, next);
	}

	private void tickWaiting() {
		if (this.participants.isEmpty()) {
			close();
			return;
		}

		// A lobby room waits for its host, however long; a round started by a command waits for its timer.
		if (this.lobby ? this.skipRequested : stateOver(this.timings.waitingSeconds())) {
			setState(RoundState.BRIEFING);
			brief();
			takeInstance();

			if (this.lobby) {
				// The lobby screens close: the room is a round now.
				Lobby.tell(this.manager, this, null);
			}
		}
	}

	private void brief() {
		showTitle(Component.translatable("trial.polnoch.briefing.title"), trialName());

		if (this.lobby) {
			// The players have read the briefing on the screen of their room: the chat stays clear for the round.
			return;
		}

		broadcast(Component.translatable("message.polnoch.trial.briefing.header", trialName()).withStyle(ChatFormatting.GOLD));

		for (String line : this.definition.briefing()) {
			broadcast(Component.translatable(line).withStyle(ChatFormatting.GRAY));
		}
	}

	private void takeInstance() {
		if (this.instance != null) {
			return;
		}

		Optional<TrialInstance> taken = this.manager.instances().acquire(this.id);

		if (taken.isPresent()) {
			this.instance = taken.get();
			this.placer = this.instance.startPlacing(this.map);
		} else if (!this.noInstanceShown) {
			this.noInstanceShown = true;
			broadcast(Component.translatable("message.polnoch.trial.no_instance").withStyle(ChatFormatting.YELLOW));
		}
	}

	private void tickBriefing() {
		if (this.participants.isEmpty()) {
			close();
			return;
		}

		takeInstance();

		if (this.placer != null && !this.placer.isDone()) {
			this.placer.tick(PLACEMENT_BUDGET_NANOS);
		}

		if (this.instance != null && stateOver(this.timings.briefingSeconds())) {
			setState(RoundState.LOADING);
		}
	}

	private void tickLoading() {
		if (this.participants.isEmpty()) {
			close();
			return;
		}

		if (this.skipRequested) {
			this.placer.runToCompletion();
		} else if (!this.placer.isDone()) {
			this.placer.tick(PLACEMENT_BUDGET_NANOS);
		}

		if (this.placer.isDone()) {
			this.instance.placementDone();
			Polnoch.LOGGER.info("Round #{}: map {} placed in {}: {} positions checked, {} blocks changed, {} ticks",
					this.id, this.map.id(), this.instance, this.placer.checked(), this.placer.changed(), this.placer.ticks());
			enterPlaying();
		}
	}

	private void enterPlaying() {
		for (MapObject object : this.map.objects().values()) {
			addObject(object.id(), this.instance.toWorld(object.pos()), object.label());
		}

		for (RoundSystem system : this.systems) {
			system.prepare().run();
		}

		int spawn = 0;

		for (Participant participant : List.copyOf(this.participants.values())) {
			Optional<ServerPlayer> player = online(participant);

			if (player.isPresent()) {
				moveIn(player.get(), participant, spawn++);
			} else {
				// Disconnected during loading and not removed (should not happen): forget them.
				this.participants.remove(participant.id());
				this.manager.unbind(participant.id(), this);
			}
		}

		setState(RoundState.PLAYING);

		for (RoundSystem system : this.systems) {
			system.start().run();
		}

		broadcast(Component.translatable("message.polnoch.trial.started", trialName(), timeLimitTicks() / 1200).withStyle(ChatFormatting.GOLD));
	}

	/** The enemies of the trial come out (unless the round was started without them); the map's hiding spots are read. */
	private void startEnemies() {
		this.enemies.setUp();

		if (this.enemiesOn) {
			// Stage 7: the difficulty adds enemies of the trial's list to those the players bring.
			int wanted = this.definition.enemiesFor(playersCount(), this.balance) + this.difficulty.enemies().extra();
			this.enemies.spawnTrialEnemies(this.definition.enemies(), Math.min(this.definition.enemies().size(), wanted));
		}
	}

	private void tickPlaying() {
		long started = System.nanoTime();
		this.budget.beginTick();
		this.playTicks++;

		for (RoundSystem system : this.systems) {
			long before = System.nanoTime();
			system.tick().run();
			this.budget.part(system.name(), System.nanoTime() - before);
		}

		if (DebugMode.isEnabled() && this.senses.debugDue()) {
			StealthDebugPayload overlay = this.senses.debugPayload();
			EnemyDebugPayload ai = this.enemies.debugPayload();

			for (ServerPlayer player : connectedPlayers()) {
				PolnochNetwork.send(player, overlay);
				PolnochNetwork.send(player, ai);
			}
		}

		if (this.ticks % 10 == 0) {
			keepInBounds();
			followTeammates();
		}

		// Closed before the end is checked: an ending round prints the budget, its last tick counted.
		this.budget.endTick(System.nanoTime() - started);

		if (this.state == RoundState.PLAYING) {
			checkEnd();
		}
	}

	/** Bodies of the players in play: health, stamina, moves, the unconscious timer, carrying a load. */
	private void tickBodies() {
		for (Participant participant : List.copyOf(this.participants.values())) {
			if (!participant.inside() || participant.left() || !participant.role().inPlay()) {
				continue;
			}

			Optional<ServerPlayer> player = online(participant);

			if (player.isPresent() && player.get().level() == this.instance.level() && participant.body().attached()) {
				participant.body().setBurdened(player.get(), this.objectives.carrying(participant.id()));
				participant.body().tick(player.get());

				if (participant.role().inPlay() && participant.body().attached()) {
					participant.concealment().tick(player.get(), participant.body());
				}
			} else if (player.isEmpty() && participant.role() == PlayerRole.DOWNED && gameTime() >= participant.body().state().downedUntil()) {
				// Unconscious and away: the timer runs out all the same.
				participant.setRole(PlayerRole.OUT);
				post(TrialEvent.of(EventKind.ROLE_CHANGED, PlayerRole.OUT.id(), participant.id()));
				broadcast(Component.translatable("message.polnoch.trial.bled_out", participant.name()).withStyle(ChatFormatting.RED));
			}
		}
	}

	/**
	 * Players who watch (out, escaped, spectators) see through a teammate's eyes: when they start watching, and again
	 * when the teammate they watch leaves play. Sneaking out of the camera (the game's own control) leaves them free
	 * until they next stop playing; clicking a teammate (also the game's own control) watches that one.
	 */
	private void followTeammates() {
		List<ServerPlayer> inPlay = playersInPlay();

		for (Participant participant : this.participants.values()) {
			if (!participant.inside() || participant.left() || participant.role().inPlay()) {
				continue;
			}

			online(participant).filter(player -> player.level() == this.instance.level()).ifPresent(player -> {
				Entity camera = player.getCamera();

				if (this.cameras.isEye(camera)) {
					// An operator at a camera (stage 7): the cameras keep them.
					return;
				}

				if (camera != player) {
					if (!inPlay.contains(camera)) {
						if (inPlay.isEmpty()) {
							player.setCamera(player);
						} else {
							watch(player, participant, inPlay);
						}
					}

					return;
				}

				if (participant.watching() != null && inPlay.stream().anyMatch(other -> other.getUUID().equals(participant.watching()))) {
					// Back in their own camera while the teammate still plays: they left it on purpose.
					participant.setFreeCamera(true);
					participant.setWatching(null);
				}

				if (!participant.freeCamera() && !inPlay.isEmpty()) {
					watch(player, participant, inPlay);
				}
			});
		}
	}

	private void watch(ServerPlayer player, Participant participant, List<ServerPlayer> inPlay) {
		ServerPlayer target = inPlay.stream().filter(other -> role(other.getUUID()).map(PlayerRole::able).orElse(false)).findFirst()
				.orElse(inPlay.getFirst());
		player.setCamera(target);
		participant.setWatching(target.getUUID());
		player.sendOverlayMessage(Component.translatable("message.polnoch.trial.watching", target.getName()));
	}

	private void checkEnd() {
		if (this.objectives.allDone()) {
			finish(RoundOutcome.SUCCESS);
			return;
		}

		if (this.playTicks >= timeLimitTicks()) {
			finish(RoundOutcome.TIME_LIMIT);
			return;
		}

		checkAllDown();
		long inPlay = this.participants.values().stream().filter(Participant::activeAndConnected).count();
		long away = this.participants.values().stream().filter(p -> p.role().inPlay() && !p.connected() && !p.left()).count();

		if (inPlay > 0) {
			this.noPlayersTicks = 0;
		} else if (away > 0) {
			if (++this.noPlayersTicks >= Math.round(this.timings.rejoinGraceSeconds() * 20)) {
				finish(RoundOutcome.NO_PLAYERS);
			}
		} else {
			finish(RoundOutcome.ALL_OUT);
		}
	}

	/**
	 * Nobody in play is on their feet (everyone left is unconscious, or away) and nobody can get up alone: after a short
	 * pause the unconscious drop out, since nobody is left to help them.
	 */
	private void checkAllDown() {
		boolean someoneDown = false;

		for (Participant participant : this.participants.values()) {
			if (participant.left() || !participant.role().inPlay()) {
				continue;
			}

			if (participant.role().able() || participant.body().canSelfRevive()) {
				this.allDownTicks = 0;
				return;
			}

			someoneDown = true;
		}

		if (!someoneDown || ++this.allDownTicks < ALL_DOWN_TICKS) {
			return;
		}

		this.allDownTicks = 0;

		for (Participant participant : List.copyOf(this.participants.values())) {
			if (participant.role() == PlayerRole.DOWNED && !participant.left()) {
				online(participant).ifPresent(player -> {
					setRole(player, PlayerRole.OUT);
					broadcast(Component.translatable("message.polnoch.trial.bled_out", player.getName()).withStyle(ChatFormatting.RED));
				});
			}
		}
	}

	/**
	 * Ends the round with an outcome: the finale, then the results, then everyone goes home. A round that
	 * has not started playing yet is simply cancelled.
	 */
	public void finish(RoundOutcome result) {
		if (this.outcome != RoundOutcome.NONE || this.state == RoundState.CLOSED) {
			return;
		}

		this.outcome = result;

		if (!this.state.playersInside()) {
			broadcast(Component.translatable("message.polnoch.trial.cancelled", trialName()).withStyle(ChatFormatting.YELLOW));
			close();
			return;
		}

		if (this.budget.ticks() > 0) {
			Polnoch.LOGGER.info("Round #{} ({}) tick budget: {}", this.id, this.trialId, this.budget.report());
		}

		for (RoundSystem system : this.systems) {
			system.stop().run();
		}

		setState(RoundState.FINALE);
		showTitle(Component.translatable("trial.polnoch.finale." + result.id() + ".title"),
				Component.translatable("trial.polnoch.finale." + result.id() + ".subtitle"));
		this.sound.finished(result.success());
	}

	private void tickFinale() {
		this.director.tick();
		this.sound.tickFinale();

		if (stateOver(this.timings.finaleSeconds())) {
			this.results = this.resultsBoard.count();
			this.record.finish(this.results);
			setState(RoundState.RESULTS);
			this.resultsBoard.announce(this.results);
			this.record.file().ifPresent(this.resultsBoard::tellRecord);
			this.resultsBoard.send();
		}
	}

	private void tickResults() {
		if (stateOver(this.timings.resultsSeconds())) {
			setState(RoundState.RETURNING);
		}
	}

	private void returnEveryone() {
		for (Participant participant : this.participants.values()) {
			if (participant.inside() && !participant.left()) {
				online(participant).ifPresent(player -> sendHome(player, participant));
			}
		}

		close();
	}

	/** Frees the instance and forgets the round. */
	private void close() {
		this.enemies.removeAll();
		this.gear.clear();
		this.record.close();

		if (this.instance != null) {
			this.manager.instances().release(this.instance);
		}

		for (Participant participant : this.participants.values()) {
			online(participant).ifPresent(player -> PolnochNetwork.send(player, TrialHudPayload.HIDDEN));
		}

		if (this.state != RoundState.CLOSED) {
			setState(RoundState.CLOSED);
		}

		this.manager.closed(this);
	}

	/** Shortens the current state: waiting, briefing, loading (places the rest of the map now), finale, results. */
	public void skip() {
		this.skipRequested = true;
	}

	/** Server stopping: everyone online goes home now; offline players get their things back when they log in. */
	void shutdown() {
		if (this.outcome == RoundOutcome.NONE) {
			this.outcome = RoundOutcome.ABORTED;
		}

		this.enemies.removeAll();
		this.gear.clear();
		this.record.close();

		for (Participant participant : this.participants.values()) {
			if (participant.inside() && !participant.left()) {
				online(participant).ifPresent(player -> {
					try {
						sendHome(player, participant);
					} catch (RuntimeException e) {
						Polnoch.LOGGER.warn("Round #{}: could not send {} home on shutdown; they get their things back on next login", this.id, participant.name(), e);
					}
				});
			}
		}

		if (this.instance != null) {
			this.manager.instances().release(this.instance);
			this.instance = null;
		}

		this.state = RoundState.CLOSED;
		this.history.add(RoundState.CLOSED);
	}

	// --- Moving players in and out -------------------------------------------------------------------

	private void moveIn(ServerPlayer player, Participant participant, int spawnIndex) {
		ServerLevel from = player.level();
		PlayerSnapshot snapshot;

		if (TrialManager.isInstanceLevel(from)) {
			// Never remember an instance as home: back to the world spawn instead.
			ServerLevel overworld = this.server.overworld();
			snapshot = PlayerSnapshot.capture(player, this.id, overworld.dimension(), Vec3.atBottomCenterOf(overworld.getRespawnData().pos()), 0.0F, 0.0F);
		} else {
			snapshot = PlayerSnapshot.capture(player, this.id, from.dimension(), player.position(), player.getYRot(), player.getXRot());
		}

		player.closeContainer();

		if (player.isPassenger()) {
			player.stopRiding();
		}

		PlayerSnapshot existing = player.getAttached(PolnochAttachments.RETURN_POINT);

		if (existing == null) {
			player.setAttached(PolnochAttachments.RETURN_POINT, snapshot);
		} else {
			// The things of an earlier round were never given back: keep that snapshot, it is the real home state.
			Polnoch.LOGGER.warn("Round #{}: {} still has a return point of round #{}; it is kept", this.id, participant.name(), existing.round());
		}

		player.getInventory().clearContent();
		player.removeAllEffects();
		player.setHealth(player.getMaxHealth());
		player.getFoodData().setFoodLevel(20);
		player.getFoodData().setSaturation(5.0F);
		player.clearFire();
		teleportToSpawn(player, spawnIndex);
		player.setGameMode(participant.role().gameType());
		participant.setInside(true);
		participant.setLastHud(null);

		if (participant.role().inPlay()) {
			participant.body().attach(player);
			participant.concealment().attach(player);
			this.gear.enter(player, participant, true);
		}

		this.pings.sendAll(player);
		this.atmosphere.enter(player);
		this.marks.enter(player);
		this.sound.enter(player);
		this.archive.enter(player);
	}

	private void teleportToSpawn(ServerPlayer player, int spawnIndex) {
		MapTemplate.Spawn spawn = this.map.spawns().get(Math.floorMod(spawnIndex, this.map.spawns().size()));
		player.teleport(new TeleportTransition(this.instance.level(), this.instance.standAt(spawn.pos()), Vec3.ZERO, spawn.yaw(), 0.0F,
				TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
	}

	private void sendHome(ServerPlayer player, Participant participant) {
		this.traps.release(player.getUUID());
		this.gear.leave(player, participant);
		participant.concealment().detach(player, participant.body());
		this.senses.forget(participant.id());
		participant.body().detach(player);
		player.setCamera(player);
		this.pings.clearFor(player);
		TrialManager.restoreHome(player);
		participant.setInside(false);
		PolnochNetwork.send(player, TrialHudPayload.HIDDEN);
		participant.setLastHud(TrialHudPayload.HIDDEN);
		player.sendSystemMessage(Component.translatable("message.polnoch.trial.returned").withStyle(ChatFormatting.GREEN));
	}

	private void keepInBounds() {
		for (Participant participant : this.participants.values()) {
			if (!participant.inside() || participant.left()) {
				continue;
			}

			online(participant).ifPresent(player -> {
				if (player.level() == this.instance.level() && player.getY() < this.instance.mapBounds().minY() - 8) {
					teleportToSpawn(player, 0);
				}
			});
		}
	}

	/** Key items a player carries fall where they stand (so the team can still use them). */
	private void dropKeyItems(ServerPlayer player) {
		if (this.instance == null || player.level() != this.instance.level()) {
			return;
		}

		Inventory inventory = player.getInventory();

		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (!stack.isEmpty() && this.keyItems.contains(BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
				ItemEntity drop = new ItemEntity(player.level(), player.getX(), player.getY() + 0.5, player.getZ(), stack.copy());
				drop.setUnlimitedLifetime();
				drop.setPickUpDelay(10);
				player.level().addFreshEntity(drop);
				inventory.setItem(slot, ItemStack.EMPTY);
			}
		}
	}

	// --- Player events ---------------------------------------------------------------------------------

	/** The player logged out (or the world closed). */
	void onDisconnect(ServerPlayer player) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null) {
			return;
		}

		if (!participant.inside()) {
			// Still gathering: the player simply leaves the group.
			this.participants.remove(player.getUUID());
			this.manager.unbind(player.getUUID(), this);
			broadcast(Component.translatable("message.polnoch.trial.left_group", player.getName()));
			flush();
			return;
		}

		participant.setConnected(false);

		if (this.state == RoundState.PLAYING && participant.role().inPlay()) {
			dropKeyItems(player);
		}

		this.objectives.playerGone(player.getUUID());
		this.zones.forget(player.getUUID());
		post(TrialEvent.of(EventKind.PLAYER_LEFT, participant.name(), player.getUUID()));
		broadcast(Component.translatable("message.polnoch.trial.disconnected", player.getName()).withStyle(ChatFormatting.YELLOW));
		Polnoch.LOGGER.info("Round #{}: {} disconnected mid-round (role {})", this.id, participant.name(), participant.role().id());
		flush();
	}

	/** The player logged in again while the round still runs. */
	void onRejoin(ServerPlayer player) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null) {
			return;
		}

		participant.setConnected(true);
		participant.setName(player.getName().getString());
		participant.setLastHud(null);
		this.noPlayersTicks = 0;

		if (player.level() != this.instance.level()) {
			teleportToSpawn(player, 0);
		}

		player.setGameMode(participant.role().gameType());

		if (participant.role().inPlay()) {
			participant.body().attach(player);
			participant.concealment().attach(player);
			this.gear.enter(player, participant, false);
		}

		this.pings.sendAll(player);
		this.atmosphere.enter(player);
		this.marks.enter(player);
		this.sound.enter(player);
		this.archive.enter(player);
		post(TrialEvent.of(EventKind.PLAYER_REJOINED, participant.name(), player.getUUID()));
		broadcast(Component.translatable("message.polnoch.trial.rejoined", player.getName()).withStyle(ChatFormatting.GREEN));
		Polnoch.LOGGER.info("Round #{}: {} came back (role {})", this.id, participant.name(), participant.role().id());
		flush();
	}

	/** {@code /polnoch trial leave}: out of the round and back home right away. */
	void leave(ServerPlayer player) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null) {
			return;
		}

		if (!participant.inside()) {
			this.participants.remove(player.getUUID());
			this.manager.unbind(player.getUUID(), this);
			broadcast(Component.translatable("message.polnoch.trial.left_group", player.getName()));
			player.sendSystemMessage(Component.translatable("message.polnoch.trial.you_left_group"));
			flush();
			return;
		}

		if (participant.role().inPlay()) {
			dropKeyItems(player);
			participant.setRole(PlayerRole.OUT);
			post(TrialEvent.of(EventKind.ROLE_CHANGED, PlayerRole.OUT.id(), player.getUUID()));
		}

		this.objectives.playerGone(player.getUUID());
		this.zones.forget(player.getUUID());
		participant.setLeft(true);
		sendHome(player, participant);
		participant.setConnected(false);
		this.manager.unbind(player.getUUID(), this);
		broadcast(Component.translatable("message.polnoch.trial.left_round", player.getName()).withStyle(ChatFormatting.YELLOW));
		flush();
	}

	/**
	 * A fatal hit inside the trial: instead of dying, the player drops out ({@link PlayerRole#OUT}) and
	 * watches. Returns whether the death may happen (only outside the instance).
	 */
	boolean onFatalDamage(ServerPlayer player) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null || !participant.inside() || !this.state.playersInside()) {
			return true;
		}

		player.clearFire();

		if (this.state == RoundState.PLAYING && participant.role() == PlayerRole.DOWNED) {
			// Hit again while unconscious: out of the round.
			setRole(player, PlayerRole.OUT);
			broadcast(Component.translatable("message.polnoch.trial.out", player.getName()).withStyle(ChatFormatting.RED));
		} else if (this.state == RoundState.PLAYING && participant.role().inPlay()) {
			// A fatal hit knocks the player unconscious; teammates have time to help them up.
			participant.body().down(player);
		} else {
			player.setHealth(player.getMaxHealth());
		}

		if (player.level() == this.instance.level() && player.getY() < this.instance.mapBounds().minY() - 2) {
			teleportToSpawn(player, 0);
		}

		flush();
		return false;
	}

	/** Damage was dealt to a player of the round (after armour): a hit while unconscious puts them out. */
	void onDamaged(ServerPlayer player, float taken) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null || !participant.inside() || this.state != RoundState.PLAYING || taken <= 0) {
			return;
		}

		if (participant.role() == PlayerRole.DOWNED && player.isAlive() && !participant.body().downedJustNow()) {
			setRole(player, PlayerRole.OUT);
			broadcast(Component.translatable("message.polnoch.trial.out", player.getName()).withStyle(ChatFormatting.RED));
		} else if (participant.role().inPlay() && participant.body().attached()) {
			participant.body().hurt(player);
			this.gear.hurt(player, participant);
		}

		flush();
	}

	/**
	 * A teammate helped an unconscious player up ({@code by} is the player themselves for «Стальной хребет»): they stand
	 * with {@code downed.health_after_revive_percent} of their health.
	 */
	public void revive(ServerPlayer target, ServerPlayer by) {
		Participant participant = this.participants.get(target.getUUID());

		if (participant == null || participant.role() != PlayerRole.DOWNED || this.state != RoundState.PLAYING) {
			return;
		}

		participant.body().revive(target, by);
		post(TrialEvent.at(EventKind.REVIVED, by == target ? "self" : "teammate", target.getUUID(), target.position()));

		if (by == target) {
			broadcast(Component.translatable("message.polnoch.trial.self_revived", target.getName()).withStyle(ChatFormatting.GREEN));
		} else {
			Participant helper = this.participants.get(by.getUUID());

			if (helper != null) {
				helper.creditRevive();
			}

			broadcast(Component.translatable("message.polnoch.trial.revived", by.getName(), target.getName()).withStyle(ChatFormatting.GREEN));
		}

		Sfx.play(target.level(), target.position().add(0.0, 0.5, 0.0), Sfx.BODY_REVIVE, SoundSource.PLAYERS);
		flush();
	}

	/** The client of a player started a move: the body checks it; a refused move is stopped on the client. */
	void onMove(ServerPlayer player, Motion motion, Vec3 from, float yaw) {
		Participant participant = this.participants.get(player.getUUID());
		boolean allowed = participant != null && participant.inside() && this.state == RoundState.PLAYING && participant.role().inPlay()
				&& participant.body().startMove(player, motion, from, yaw);

		if (!allowed && motion != Motion.NONE) {
			PolnochNetwork.send(player, new MoveRejectedPayload(motion));
		}

		flush();
	}

	/** A right click on a block of the instance (also called by tests to use objects). */
	public UseResult onUseBlock(ServerPlayer player, BlockPos pos) {
		Optional<RoundObject> object = objectAt(pos);

		if (object.isEmpty()) {
			return UseResult.IGNORED;
		}

		Participant participant = this.participants.get(player.getUUID());

		if (this.state != RoundState.PLAYING || participant == null || !participant.activeAndConnected() || !participant.role().able()
				|| this.enemies.grabbed(player.getUUID())) {
			return UseResult.CONSUME;
		}

		post(TrialEvent.at(EventKind.OBJECT_USED, object.get().id(), player.getUUID(), Vec3.atCenterOf(object.get().pos())));
		UseResult result = this.objectives.use(player, object.get());
		flush();
		return result;
	}

	/**
	 * Sets a role by command or test. A health role goes through the body: «ранен» sets the health to the middle of
	 * that stage, «без сознания» knocks the player down.
	 */
	public void setRoleFromCommand(ServerPlayer player, PlayerRole role) {
		Participant participant = this.participants.get(player.getUUID());
		Optional<HealthStage> stage = HealthStage.ofRole(role);

		if (participant != null && participant.inside() && stage.isPresent()) {
			if (!participant.role().inPlay()) {
				setRole(player, PlayerRole.INTACT);
			}

			participant.body().setStageDirectly(player, stage.get());
		} else {
			setRole(player, role);
		}

		flush();
	}

	// --- Results -----------------------------------------------------------------------------------------

	/** What the results screen of a player shows; empty results before the round has counted them. */
	public ResultsPayload resultsFor(Participant viewer) {
		return this.resultsBoard.payload(viewer);
	}

	// --- HUD ---------------------------------------------------------------------------------------------

	/** What the trial panel of a player shows now (sent when it changes; tests read it here). */
	public TrialHudPayload hud(Participant participant) {
		return this.hudPanel.panel(participant);
	}

	/** Stage 11, «глаза»: the enemies noticing a player now (sent when it changes; tests read it here). */
	public WatchersPayload watchers(Participant participant) {
		return this.hudPanel.watchers(participant);
	}

	/** Lang key of the room a player is in ({@link MapTemplate#roomAt}); "" outside every room or offline. */
	public String place(Participant participant) {
		return this.hudPanel.place(participant);
	}

	// --- RoundContext ------------------------------------------------------------------------------------

	@Override
	public ServerLevel level() {
		return this.instance.level();
	}

	@Override
	public MapTemplate map() {
		return this.map;
	}

	@Override
	public BlockPos toWorld(BlockPos relative) {
		return this.instance.toWorld(relative);
	}

	@Override
	public AABB zoneBox(String zone) {
		return this.map.zone(zone).orElseThrow(() -> new IllegalArgumentException("no zone " + zone)).boxAt(this.instance.origin());
	}

	@Override
	public Optional<RoundObject> object(String objectId) {
		return this.objects.get(objectId);
	}

	@Override
	public Optional<RoundObject> objectAt(BlockPos pos) {
		return this.objects.at(pos);
	}

	@Override
	public RoundObject addObject(String objectId, BlockPos pos, Optional<String> label) {
		return this.objects.add(objectId, pos, label);
	}

	@Override
	public void removeObject(String objectId) {
		this.objects.remove(objectId);
	}

	@Override
	public RoundObject moveObject(String objectId, BlockPos pos) {
		return this.objects.move(objectId, pos);
	}

	@Override
	public List<ServerPlayer> playersInPlay() {
		List<ServerPlayer> players = new ArrayList<>();

		for (Participant participant : this.participants.values()) {
			if (participant.activeAndConnected() && participant.inside()) {
				online(participant).filter(player -> this.instance != null && player.level() == this.instance.level()).ifPresent(players::add);
			}
		}

		return players;
	}

	/**
	 * v0.5.2 (the playtest of v0.5.1: «враги нападают даже на спектатора»): a player an operator switched to the game's own
	 * spectator or creative mode — a command, F3+N — is out of the round's world whatever their role, as the game's own
	 * monsters have it: enemies do not see, hear, chase or touch them, traps, gas and cameras do not catch them. The round
	 * itself goes on counting them (tasks, the end of the round) until they are back in adventure mode.
	 */
	public static boolean ghost(ServerPlayer player) {
		return player.isSpectator() || player.isCreative();
	}

	/** v0.5.2: the players in play the round's world can touch: not a {@link #ghost}. */
	public List<ServerPlayer> playersInReach() {
		return playersInPlay().stream().filter(player -> !ghost(player)).toList();
	}

	@Override
	public List<ServerPlayer> playersAble() {
		return playersInPlay().stream().filter(player -> role(player.getUUID()).map(PlayerRole::able).orElse(false)).toList();
	}

	@Override
	public void noise(Vec3 pos, NoiseKind kind, Optional<UUID> source) {
		noise(pos, kind, kind.radius(this.balance.noiseRadius()), source);
	}

	/**
	 * A noise of a given radius (footsteps on a loud floor, the voice): logged for enemies and posted as a
	 * {@code noise} event (its id is the kind) — {@link RoundNoise}.
	 */
	@Override
	public Noise noise(Vec3 pos, NoiseKind kind, double radius, Optional<UUID> source) {
		return this.noise.make(pos, kind, radius, source);
	}

	// --- Concealment.Host, Senses.Host ---------------------------------------------------------------------

	@Override
	public void noise(ServerPlayer player, NoiseKind kind, double radius, Vec3 pos) {
		noise(pos, kind, radius, Optional.of(player.getUUID()));
	}

	@Override
	public Optional<Concealment> concealment(UUID player) {
		return participant(player).map(Participant::concealment);
	}

	@Override
	public Optional<Body> body(UUID player) {
		return participant(player).map(Participant::body);
	}

	/** The light at a player, from the round's light field (stage 22). */
	@Override
	public int light(ServerPlayer player) {
		return this.light.at(player);
	}

	@Override
	public int light(BlockPos pos) {
		return this.light.at(pos);
	}

	/**
	 * Stage 9: whether one of the round's enemies hunts the player — runs at them (a chase, a drop from the ceiling)
	 * or, having lost them, looks for them where they were. Since v0.6.2 (Issue #22) a chase is a chase only while the
	 * enemy knows where the player is ({@code EnemyBrain#knowsWhere}): the seconds it keeps running to where they
	 * vanished are a search already.
	 */
	@Override
	public int hunted(ServerPlayer player) {
		int hunted = StealthState.HUNT_NONE;

		for (EnemyBrain brain : this.enemies.brains()) {
			EnemyState state = brain.state();

			if (!state.hunting() || brain.target().filter(player.getUUID()::equals).isEmpty()) {
				continue;
			}

			if ((state == EnemyState.CHASE || state == EnemyState.AMBUSH) && brain.knowsWhere(player.getUUID())) {
				return StealthState.HUNT_CHASE;
			}

			hunted = StealthState.HUNT_SEARCH;
		}

		return hunted;
	}

	/** On their feet and free (a player an enemy holds cannot get into a hiding spot). */
	@Override
	public boolean able(UUID player) {
		return onFeet(player) && !this.enemies.grabbed(player);
	}

	@Override
	public boolean onFeet(UUID player) {
		return this.state == RoundState.PLAYING && participant(player).map(p -> p.inside() && !p.left() && p.role().able()).orElse(false);
	}

	/** v0.5.1: on their feet and not shut in a lift on its way; v0.5.2: and not a {@link #ghost}. */
	@Override
	public boolean exposed(UUID player) {
		return onFeet(player) && !this.lifts.sheltered(player) && player(player).map(online -> !ghost(online)).orElse(true);
	}

	/** v0.5.1: the cabins of the lifts and their doorways. */
	@Override
	public List<AABB> keepOut() {
		return this.instance == null ? List.of() : this.lifts.keepOut();
	}

	@Override
	public BoundingBox mapBounds() {
		return this.instance.mapBounds();
	}

	/** The rooms of the map where the instance put it (stage 12): noises spread over them; empty for a map without rooms. */
	@Override
	public Optional<RoomGraph.Placed> rooms() {
		if (this.instance == null || this.map.rooms().isEmpty()) {
			return Optional.empty();
		}

		if (this.placedRooms == null) {
			this.placedRooms = new RoomGraph.Placed(this.map.rooms(), this.instance.origin());
		}

		return Optional.of(this.placedRooms);
	}

	/** An enemy hurt the player by a share of their full health (the body follows through the damage event). */
	@Override
	public void hurt(ServerPlayer player, double percent) {
		player.hurtServer(player.level(), player.damageSources().generic(), player.getMaxHealth() * (float) percent / 100.0F);
		flush();
	}

	/** Stage 7: an enemy as the round's difficulty has it — its speeds, sight and hearing scaled. */
	@Override
	public EnemyDefinition tune(EnemyDefinition definition) {
		DifficultyDefinition.Enemies scale = this.difficulty.enemies();

		if (scale.speed() == 1.0 && scale.sight() == 1.0 && scale.hearing() == 1.0) {
			return definition;
		}

		return definition.scaled(scale.speed(), scale.sight(), scale.hearing());
	}

	/**
	 * Stage 7, «Шептун»: it takes {@code battery_percent} of the night vision's charge while the charge is at least
	 * {@code min_battery_percent}; below that, one consumable from the pockets; with empty pockets, nothing.
	 */
	@Override
	public void steal(ServerPlayer player, EnemyDefinition.Steal steal) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null || !participant.gear().attached()) {
			return;
		}

		Gear gear = participant.gear();

		if (gear.battery() * 100.0 >= steal.minBatteryPercent()) {
			gear.setBattery(player, Math.max(0.0, gear.battery() - steal.batteryPercent() / 100.0));
			actionBar(player, Component.translatable("message.polnoch.whisperer.battery"));
			flush();
			return;
		}

		List<ItemStack> pockets = Kit.consumables(player, gear.slots()).stream().filter(stack -> !stack.isEmpty()).toList();

		if (pockets.isEmpty()) {
			actionBar(player, Component.translatable("message.polnoch.whisperer.nothing"));
			return;
		}

		ItemStack taken = pockets.get(Math.floorMod((int) (this.seed ^ this.playTicks), pockets.size()));
		Component name = taken.getHoverName();
		taken.shrink(1);
		actionBar(player, Component.translatable("message.polnoch.whisperer.item", name));
		flush();
	}

	/** A grabbed player pressed the jump key to break free. */
	void onStruggle(ServerPlayer player) {
		if (this.state == RoundState.PLAYING) {
			this.enemies.struggle(player);
		}
	}

	/** The «hold breath» key of a player went down or up. */
	void onHoldBreath(ServerPlayer player, boolean holding) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant != null && this.state == RoundState.PLAYING && participant.concealment().attached()) {
			participant.concealment().setHoldingBreath(player, holding);
		}
	}

	/** A gear key of a player: the night vision device or the module (stage 5). Tests press it here. */
	public void onGearKey(ServerPlayer player, GearKeyPayload.Key key) {
		if (key == GearKeyPayload.Key.CAMERA_NEXT || key == GearKeyPayload.Key.CAMERA_PREVIOUS) {
			// Stage 7: out of play, the gear keys switch the cameras.
			if (this.state == RoundState.PLAYING) {
				this.cameras.key(player, key == GearKeyPayload.Key.CAMERA_NEXT ? 1 : -1);
			}

			return;
		}

		this.gear.key(player, key);
	}

	/** A press in the lock pick's game, or giving up (stage 5). */
	public void onLockpickInput(ServerPlayer player, float position, boolean cancel) {
		if (this.state == RoundState.PLAYING) {
			this.gear.lockpickInput(player, position, cancel);
		}
	}

	/** The player chose a loadout on the loadout screen (stage 5). Tests choose it here. */
	public void onLoadout(ServerPlayer player, Loadout loadout) {
		this.gear.chooseLoadout(player, loadout);
	}

	/** Keeps a chosen loadout for the player's next rounds. */
	void rememberLoadout(UUID player, Loadout loadout) {
		this.manager.rememberLoadout(player, loadout);
	}

	/** Smoke of «Туман» between two points: nothing is seen through it (stage 5). */
	@Override
	public boolean blocksSight(Vec3 from, Vec3 to) {
		return this.gear.modules().blocksSight(from, to);
	}

	/** A snare of «Капкан» a calm enemy steps around (stage 5) — v0.6.5: and an armed bear trap of the map. */
	@Override
	public boolean avoided(BlockPos pos) {
		return this.gear.modules().avoided(pos) || this.traps.enemiesStepRound(pos);
	}

	@Override
	public List<ServerPlayer> playersInPlayIn(String zone) {
		AABB box = zoneBox(zone);
		return playersInPlay().stream().filter(player -> box.contains(player.position())).toList();
	}

	@Override
	public Optional<ServerPlayer> player(UUID player) {
		Participant participant = this.participants.get(player);
		return participant == null || participant.left() ? Optional.empty() : online(participant);
	}

	@Override
	public Optional<PlayerRole> role(UUID player) {
		return participant(player).map(Participant::role);
	}

	@Override
	public void setRole(ServerPlayer player, PlayerRole role) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null || participant.role() == role) {
			return;
		}

		PlayerRole previous = participant.role();
		participant.setRole(role);

		if (participant.inside()) {
			player.setGameMode(role.gameType());
		}

		if (previous.inPlay() && !role.inPlay()) {
			if (role == PlayerRole.OUT) {
				dropKeyItems(player);
			}

			this.objectives.playerGone(player.getUUID());
			this.zones.forget(player.getUUID());
			this.traps.release(player.getUUID());
			this.gear.leave(player, participant);
			participant.concealment().detach(player, participant.body());
			this.senses.forget(participant.id());
			participant.body().detach(player);
			player.setHealth(player.getMaxHealth());
			participant.setFreeCamera(false);
			participant.setWatching(null);
		} else if (previous.able() && role == PlayerRole.DOWNED) {
			// Unconscious: drops what they carried together, keeps the items in the pockets; a bear trap lets go.
			this.objectives.playerGone(player.getUUID());
			this.traps.release(player.getUUID());
		} else if (!previous.inPlay() && role.inPlay() && participant.inside()) {
			player.setCamera(player);
			participant.body().attach(player);
			participant.concealment().attach(player);
			this.gear.enter(player, participant, false);
		}

		if (previous.inPlay() != role.inPlay() || role == PlayerRole.DOWNED) {
			InteractionManager.get(player).ifPresent(manager -> manager.interrupt(player, "message.polnoch.interaction.lost"));
		}

		post(TrialEvent.at(EventKind.ROLE_CHANGED, role.id(), player.getUUID(), player.position()));
	}

	// --- Body.Host -----------------------------------------------------------------------------------------

	@Override
	public long gameTime() {
		return this.instance == null ? 0L : this.instance.level().getGameTime();
	}

	@Override
	public void stageChanged(ServerPlayer player, HealthStage from, HealthStage to) {
		Participant participant = this.participants.get(player.getUUID());

		if (participant == null || !participant.role().inPlay()) {
			return;
		}

		if (to == HealthStage.DOWNED) {
			// Nobody lies unconscious in a locker: they fall out of it.
			this.senses.pullOut(player);
		}

		setRole(player, to.role());

		if (to == HealthStage.DOWNED) {
			broadcast(Component.translatable("message.polnoch.trial.downed", player.getName()).withStyle(ChatFormatting.RED));
			Sfx.play(player.level(), player.position().add(0.0, 0.3, 0.0), Sfx.BODY_DOWN, SoundSource.PLAYERS);
		} else if (to.ordinal() > from.ordinal()) {
			actionBar(player, Component.translatable("message.polnoch.trial.hurt." + to.id()).withStyle(ChatFormatting.RED));
		}
	}

	@Override
	public void bledOut(ServerPlayer player) {
		setRole(player, PlayerRole.OUT);
		broadcast(Component.translatable("message.polnoch.trial.bled_out", player.getName()).withStyle(ChatFormatting.RED));
		flush();
	}

	@Override
	public void noise(ServerPlayer player, NoiseKind kind, Vec3 pos) {
		noise(pos, kind, Optional.of(player.getUUID()));
	}

	@Override
	public void creditTask(UUID player) {
		Participant participant = this.participants.get(player);

		if (participant != null) {
			participant.creditTask();
		}
	}

	@Override
	public void post(TrialEvent event) {
		this.events.post(event);
	}

	@Override
	public void broadcast(Component message) {
		for (ServerPlayer player : connectedPlayers()) {
			player.sendSystemMessage(message);
		}
	}

	@Override
	public void actionBar(ServerPlayer player, Component message) {
		player.sendOverlayMessage(message);
	}

	/**
	 * v0.6.2 (Issue #22: «не бегать глазами по углам экрана в тонне текста»): what a player reads — a poster, a note, a plan
	 * of evacuation — over their kit, for as long as it takes to read, not into the chat of the corner.
	 */
	public void read(ServerPlayer player, Component text) {
		player.sendOverlayMessage(text);
		this.manager.messaged(this, player, text);
	}

	/** v0.6.2: what a task tells one player (the order of a code read, the load lifted or dropped) is read over the kit too. */
	@Override
	public void message(ServerPlayer player, Component message) {
		read(player, message);
	}

	@Override
	public boolean isTaskDone(String task) {
		return this.objectives.isTaskDone(task);
	}

	@Override
	public boolean isStageDone(String stage) {
		return this.objectives.isStageDone(stage);
	}

	@Override
	public Optional<HandLift> handLift(String zone) {
		return this.lifts.hand(zone);
	}

	// --- Effects used by scripts -------------------------------------------------------------------------

	public void showTitle(Component title, Component subtitle) {
		for (ServerPlayer player : connectedPlayers()) {
			player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));

			if (subtitle != null) {
				player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
			}

			player.connection.send(new ClientboundSetTitleTextPacket(title));
		}
	}

	/** A sound for every player of the round, where each of them stands (a signal, the script's sounds). */
	public void playSoundToAll(SoundEvent sound, float volume, float pitch) {
		Holder<SoundEvent> holder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound);

		for (ServerPlayer player : connectedPlayers()) {
			player.connection.send(new ClientboundSoundPacket(holder, SoundSource.MASTER, player.getX(), player.getEyeY(), player.getZ(), volume, pitch,
					player.getRandom().nextLong()));
		}
	}

	/**
	 * Opens or closes a door object (both halves). A door of the Institute that the script opens is unlocked too (a
	 * sealed exit opens for good); vanilla doors just switch.
	 */
	public void setDoor(String objectId, boolean open) {
		this.objects.setDoor(objectId, open);
	}

	/** Replaces the block of an object (a lamp lights up). */
	public void setObjectBlock(String objectId, BlockState state) {
		this.objects.setBlock(objectId, state);
	}

	/**
	 * The objects a script action names: the one with this id, or — when the name ends with {@code *} — every object
	 * whose id starts with what is before it ({@code lamp_*}).
	 */
	public List<RoundObject> objectsNamed(String name) {
		return this.objects.named(name);
	}

	/** Invite for the players who are not in a round: "[Join]". */
	Component invite() {
		MutableComponent button = Component.translatable("message.polnoch.trial.invite.button")
				.withStyle(style -> style.withColor(ChatFormatting.GREEN).withUnderlined(true)
						.withClickEvent(new ClickEvent.RunCommand("/polnoch trial join " + this.id))
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable("message.polnoch.trial.invite.hover", trialName()))));
		return Component.translatable("message.polnoch.trial.invite", trialName(), this.id, button);
	}

	@Override
	public String toString() {
		return "Round #" + this.id + " (" + this.trialId + ", " + this.state + ")";
	}
}
