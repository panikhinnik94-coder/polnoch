package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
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
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.Motion;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.Enemies;
import dev.polnoch.gear.Gear;
import dev.polnoch.gear.Loadout;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.map.MapObject;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.net.MoveRejectedPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.net.StealthDebugPayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.objective.ObjectiveTracker;
import dev.polnoch.objective.RoundContext;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.objective.StageRuntime;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.objective.TaskRuntime;
import dev.polnoch.objective.TaskType;
import dev.polnoch.objective.UseResult;
import dev.polnoch.ping.Pings;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PlayerSnapshot;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.Senses;
import dev.polnoch.trial.instance.BlockPlacer;
import dev.polnoch.trial.instance.TrialInstance;
import dev.polnoch.trial.script.Director;
import dev.polnoch.trial.script.EventBus;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.ScriptRuntime;
import dev.polnoch.trial.script.TrialEvent;
import dev.polnoch.trial.script.ZoneTracker;

/**
 * One round of a trial: the state machine ({@link RoundState}), its players and their bodies, its instance and its
 * objectives. Everything runs on the server thread, driven by {@link TrialManager}.
 */
public final class Round implements RoundContext, Body.Host, Concealment.Host, Senses.Host, Enemies.Host, Gear.Host {
	/** Time per tick a round may spend placing its map. */
	static final long PLACEMENT_BUDGET_NANOS = 6_000_000L;
	/** When nobody in play is on their feet and nobody can get up alone, the unconscious drop out after this. */
	static final int ALL_DOWN_TICKS = 60;
	/** Noises kept for enemies (they ask about the last seconds), tests and the debug overlay. */
	static final int NOISE_LOG = 256;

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
	private final Map<String, RoundObject> objects = new LinkedHashMap<>();
	private final Map<BlockPos, String> objectsByPos = new HashMap<>();
	private final Set<Identifier> keyItems = new HashSet<>();
	private final ObjectiveTracker objectives;
	private final ScriptRuntime script;
	private final Director director;
	private final ZoneTracker zones;
	private final Pings pings;
	private final List<Noise> noises = new ArrayList<>();
	private final Senses senses;
	private final Enemies enemies;
	private final RoundGear gear;
	private final Traps traps;
	private final boolean enemiesOn;
	private final boolean lobby;
	private UUID host;
	private long noiseCount;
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
		this.objectives = new ObjectiveTracker(this, definition);
		this.script = new ScriptRuntime(this, definition);
		this.director = new Director(this, definition.scenes());
		this.zones = new ZoneTracker(this);
		this.pings = new Pings(this);
		this.senses = new Senses(this);
		this.enemies = new Enemies(this);
		this.gear = new RoundGear(this);
		this.traps = new Traps(this);
		this.enemiesOn = options.enemies();
		this.lobby = options.lobby();
		this.history.add(RoundState.WAITING);

		for (TaskDefinition task : definition.allTasks()) {
			if (task.type() == TaskType.COLLECT || task.type() == TaskType.DELIVER) {
				task.item().ifPresent(this.keyItems::add);
			}
		}

		this.events.subscribe(this.script::onEvent);
		this.events.subscribe(event -> this.manager.eventPosted(this, event));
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

	/** The latest noises (up to {@value #NOISE_LOG}), oldest first. */
	@Override
	public List<Noise> noises() {
		return List.copyOf(this.noises);
	}

	/** How many noises the round has made so far (the serial the next one gets). */
	public long noiseCount() {
		return this.noiseCount;
	}

	/** The noises made since the round had made {@code count} of them, oldest first. */
	public List<Noise> noisesSince(long count) {
		return this.noises.stream().filter(noise -> noise.serial() >= count).toList();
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

	/** The traps of the round's map: tripwires (stage 6). */
	public Traps traps() {
		return this.traps;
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
		updateHud();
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

		this.zones.setUp();
		this.gear.setUp();
		this.traps.setUp(playersCount());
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
		this.objectives.start();
		this.script.start();
		this.enemies.setUp();

		if (this.enemiesOn) {
			this.enemies.spawnTrialEnemies(this.definition.enemies(), this.definition.enemiesFor(playersCount(), this.balance));
		}

		broadcast(Component.translatable("message.polnoch.trial.started", trialName(), timeLimitTicks() / 1200).withStyle(ChatFormatting.GOLD));
	}

	private void tickPlaying() {
		this.playTicks++;
		tickBodies();
		this.zones.tick();
		this.objectives.tick();
		this.script.tick();
		this.director.tick();
		this.pings.tick();
		this.senses.tick();
		this.enemies.tick();
		this.gear.tick();
		this.traps.tick();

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

		this.director.stopAll();
		this.enemies.removeAll();
		this.gear.clear();
		this.traps.clear();
		setState(RoundState.FINALE);
		showTitle(Component.translatable("trial.polnoch.finale." + result.id() + ".title"),
				Component.translatable("trial.polnoch.finale." + result.id() + ".subtitle"));
		playSoundToAll(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(result.success() ? SoundEvents.PLAYER_LEVELUP : SoundEvents.BEACON_DEACTIVATE),
				1.0F, result.success() ? 0.7F : 0.5F);
	}

	private void tickFinale() {
		this.director.tick();

		if (stateOver(this.timings.finaleSeconds())) {
			this.results = countResults();
			setState(RoundState.RESULTS);
			announceResults();
			sendResults();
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
	}

	private void teleportToSpawn(ServerPlayer player, int spawnIndex) {
		MapTemplate.Spawn spawn = this.map.spawns().get(Math.floorMod(spawnIndex, this.map.spawns().size()));
		player.teleport(new TeleportTransition(this.instance.level(), this.instance.standAt(spawn.pos()), Vec3.ZERO, spawn.yaw(), 0.0F,
				TeleportTransition.DO_NOTHING));
		player.resetFallDistance();
	}

	private void sendHome(ServerPlayer player, Participant participant) {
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

		if (by == target) {
			broadcast(Component.translatable("message.polnoch.trial.self_revived", target.getName()).withStyle(ChatFormatting.GREEN));
		} else {
			Participant helper = this.participants.get(by.getUUID());

			if (helper != null) {
				helper.creditRevive();
			}

			broadcast(Component.translatable("message.polnoch.trial.revived", by.getName(), target.getName()).withStyle(ChatFormatting.GREEN));
		}

		target.level().playSound(null, target.blockPosition(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.PLAYERS, 1.0F, 0.8F);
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

		post(TrialEvent.of(EventKind.OBJECT_USED, object.get().id(), player.getUUID()));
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

	private TrialResults countResults() {
		List<TrialResults.PlayerResult> players = new ArrayList<>();

		for (Participant participant : this.participants.values()) {
			if (participant.role() != PlayerRole.SPECTATOR) {
				players.add(new TrialResults.PlayerResult(participant.id(), participant.name(), participant.role(), participant.tasks(),
						participant.connected()));
			}
		}

		int stagesTotal = this.definition.stages().size();
		int stagesDone = this.objectives.stagesDone();
		int detections = this.enemies.detections();
		Rating rating = Rating.of(this.outcome.success(), this.playTicks / 1200.0, detections, stagesDone, stagesTotal, this.balance,
				this.timings.ratingSMinutes().orElse(this.balance.ratingS().maxMinutes()),
				this.timings.ratingAMinutes().orElse(this.balance.trialMinutes().targetMax()));
		int revives = this.participants.values().stream().mapToInt(Participant::revives).sum();
		return new TrialResults(this.trialId, this.seed, this.outcome, this.playTicks, stagesDone, stagesTotal, this.objectives.tasksDone(),
				this.objectives.tasks().size(), detections, revives, this.objectives.cooperativeDone(), rating, List.copyOf(players));
	}

	private void announceResults() {
		TrialResults r = this.results;
		broadcast(Component.translatable("message.polnoch.trial.results.header", trialName()).withStyle(ChatFormatting.GOLD));
		broadcast(Component.translatable("message.polnoch.trial.results.outcome", Component.translatable(r.outcome().langKey()),
				Component.literal(r.rating().name()).withStyle(ChatFormatting.BOLD)));
		broadcast(Component.translatable("message.polnoch.trial.results.progress", r.time(), r.stagesDone(), r.stagesTotal(), r.tasksDone(), r.tasksTotal()));
		broadcast(Component.translatable("message.polnoch.trial.results.team", r.detections(), r.revives(), r.cooperative()));

		for (TrialResults.PlayerResult player : r.players()) {
			broadcast(Component.translatable("message.polnoch.trial.results.player", player.name(), Component.translatable(player.role().langKey()), player.tasks()));
		}

		broadcast(Component.translatable("message.polnoch.trial.results.seed", Long.toString(r.seed())).withStyle(ChatFormatting.DARK_GRAY));
		Polnoch.LOGGER.info("Round #{} results: {} rating {} in {} (stages {}/{}, tasks {}/{}, seed {})", this.id, r.outcome().id(), r.rating(),
				r.time(), r.stagesDone(), r.stagesTotal(), r.tasksDone(), r.tasksTotal(), r.seed());
	}

	/** The results screen of every player of the round (stage 6). */
	private void sendResults() {
		for (Participant participant : this.participants.values()) {
			if (!participant.left()) {
				// The title of the finale goes: the results are read without it behind them.
				online(participant).ifPresent(player -> player.connection.send(new ClientboundClearTitlesPacket(false)));
				online(participant).ifPresent(player -> PolnochNetwork.send(player, resultsFor(participant)));
			}
		}
	}

	/** What the results screen of a player shows; empty results before the round has counted them. */
	public ResultsPayload resultsFor(Participant viewer) {
		TrialResults r = this.results != null ? this.results : countResults();
		List<ResultsPayload.Player> players = new ArrayList<>();

		for (TrialResults.PlayerResult player : r.players()) {
			players.add(new ResultsPayload.Player(player.name(), player.role().ordinal(), player.tasks(), player.id().equals(viewer.id())));
		}

		// The words of the finale: "Испытание пройдено", "Все испытуемые выбыли".
		String outcome = r.outcome() == RoundOutcome.NONE ? r.outcome().langKey() : "trial.polnoch.finale." + r.outcome().id() + ".subtitle";
		return new ResultsPayload(this.definition.name(), outcome, r.outcome().success(), r.rating().name(), r.durationTicks() / 20,
				r.stagesDone(), r.stagesTotal(), r.tasksDone(), r.tasksTotal(), r.detections(), r.revives(), r.cooperative(), this.traps.triggered(),
				this.traps.disarmed(), this.traps.hung(), r.seed(), List.copyOf(players));
	}

	// --- HUD ---------------------------------------------------------------------------------------------

	private void updateHud() {
		if (this.state == RoundState.CLOSED) {
			return;
		}

		for (Participant participant : this.participants.values()) {
			if (participant.left()) {
				continue;
			}

			online(participant).ifPresent(player -> {
				TrialHudPayload hud = hud(participant);

				if (!hud.equals(participant.lastHud())) {
					participant.setLastHud(hud);
					PolnochNetwork.send(player, hud);
				}
			});
		}
	}

	/** What the trial panel of a player shows now (sent when it changes; tests read it here). */
	public TrialHudPayload hud(Participant participant) {
		Optional<StageRuntime> stage = this.state.ordinal() >= RoundState.PLAYING.ordinal() ? this.objectives.currentStage() : Optional.empty();
		List<TrialHudPayload.Line> lines = new ArrayList<>();

		stage.ifPresent(current -> {
			for (TaskRuntime task : current.tasks()) {
				int flags = (task.isDone() ? TrialHudPayload.Line.DONE : 0)
						| (task.status() == TaskRuntime.Status.LOCKED ? TrialHudPayload.Line.LOCKED : 0)
						| (task.definition().optional() ? TrialHudPayload.Line.OPTIONAL : 0);
				lines.add(new TrialHudPayload.Line(task.definition().title(), task.progress(), task.target(), flags));
			}
		});

		int seconds = switch (this.state) {
			case WAITING -> this.lobby ? 0 : secondsLeft(this.timings.waitingSeconds());
			case BRIEFING -> secondsLeft(this.timings.briefingSeconds());
			case PLAYING -> Math.max(0, (timeLimitTicks() - this.playTicks + 19) / 20);
			case FINALE, RETURNING, CLOSED, LOADING -> 0;
			case RESULTS -> secondsLeft(this.timings.resultsSeconds());
		};

		String status = "";
		String statusArg = "";

		switch (this.state) {
			case WAITING -> {
				status = this.lobby ? "hud.polnoch.trial.status.lobby" : "hud.polnoch.trial.status.waiting";
				statusArg = Integer.toString(playersCount());
			}
			case BRIEFING -> status = this.instance == null ? "hud.polnoch.trial.status.no_instance" : "hud.polnoch.trial.status.briefing";
			case LOADING -> {
				status = "hud.polnoch.trial.status.loading";
				statusArg = Integer.toString(this.placer == null ? 0 : (int) Math.floor(this.placer.progress() * 100));
			}
			case FINALE -> status = this.outcome.langKey();
			case RESULTS -> {
				status = "hud.polnoch.trial.status.rating";
				statusArg = this.results == null ? "?" : this.results.rating().name();
			}
			default -> {
			}
		}

		return new TrialHudPayload(true, this.id, this.definition.name(), this.state.ordinal(),
				stage.map(current -> current.definition().title()).orElse(""), stage.map(current -> current.index() + 1).orElse(0),
				this.definition.stages().size(), List.copyOf(lines), seconds, participant.role().ordinal(), status, statusArg, team(participant));
	}

	/** The team panel of a player (stage 6): everyone who plays, their state and the room they are in. Only while the round plays. */
	private List<TrialHudPayload.Mate> team(Participant viewer) {
		if (this.state != RoundState.PLAYING) {
			return List.of();
		}

		List<TrialHudPayload.Mate> team = new ArrayList<>();
		long now = gameTime();

		for (Participant mate : this.participants.values()) {
			if (mate.left() || mate.role() == PlayerRole.SPECTATOR) {
				continue;
			}

			int seconds = mate.role() == PlayerRole.DOWNED ? mate.body().state().downedSecondsLeft(now) : 0;
			team.add(new TrialHudPayload.Mate(mate.name(), mate.role().ordinal(), seconds, mate.role().inPlay() ? place(mate) : "", mate == viewer));
		}

		return List.copyOf(team);
	}

	/** Lang key of the room a player is in ({@link MapTemplate#roomAt}); "" outside every room or offline. */
	public String place(Participant participant) {
		if (this.instance == null || !participant.inside()) {
			return "";
		}

		return online(participant).filter(player -> player.level() == this.instance.level()).flatMap(player -> {
			BlockPos origin = this.instance.origin();
			BlockPos feet = player.blockPosition();
			return this.map.roomAt(feet.getX() - origin.getX(), feet.getY() - origin.getY(), feet.getZ() - origin.getZ());
		}).orElse("");
	}

	private int secondsLeft(double stateSeconds) {
		return Math.max(0, (int) Math.ceil(stateSeconds - this.stateTicks / 20.0));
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
		return Optional.ofNullable(this.objects.get(objectId));
	}

	@Override
	public Optional<RoundObject> objectAt(BlockPos pos) {
		String objectId = this.objectsByPos.get(pos);
		return objectId == null ? Optional.empty() : object(objectId);
	}

	@Override
	public RoundObject addObject(String objectId, BlockPos pos, Optional<String> label) {
		removeObject(objectId);
		RoundObject object = new RoundObject(objectId, pos.immutable(), label);
		this.objects.put(objectId, object);
		this.objectsByPos.put(object.pos(), objectId);
		return object;
	}

	@Override
	public void removeObject(String objectId) {
		RoundObject removed = this.objects.remove(objectId);

		if (removed != null) {
			this.objectsByPos.remove(removed.pos(), objectId);
		}
	}

	@Override
	public RoundObject moveObject(String objectId, BlockPos pos) {
		RoundObject object = this.objects.get(objectId);

		if (object == null) {
			throw new IllegalArgumentException("no object " + objectId);
		}

		return addObject(objectId, pos, object.label());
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
	 * {@code noise} event (its id is the kind).
	 */
	public Noise noise(Vec3 pos, NoiseKind kind, double radius, Optional<UUID> source) {
		Noise noise = new Noise(this.noiseCount++, pos, kind, radius, source, this.playTicks);
		this.noises.add(noise);

		while (this.noises.size() > NOISE_LOG) {
			this.noises.removeFirst();
		}

		source.map(this.participants::get).ifPresent(participant -> participant.concealment().noted(radius));
		post(source.map(player -> TrialEvent.of(EventKind.NOISE, kind.id(), player)).orElseGet(() -> TrialEvent.of(EventKind.NOISE, kind.id())));
		return noise;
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

	/** On their feet and free (a player an enemy holds cannot get into a hiding spot). */
	@Override
	public boolean able(UUID player) {
		return onFeet(player) && !this.enemies.grabbed(player);
	}

	@Override
	public boolean onFeet(UUID player) {
		return this.state == RoundState.PLAYING && participant(player).map(p -> p.inside() && !p.left() && p.role().able()).orElse(false);
	}

	@Override
	public BoundingBox mapBounds() {
		return this.instance.mapBounds();
	}

	/** An enemy hurt the player by a share of their full health (the body follows through the damage event). */
	@Override
	public void hurt(ServerPlayer player, double percent) {
		player.hurtServer(player.level(), player.damageSources().generic(), player.getMaxHealth() * (float) percent / 100.0F);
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

	/** A snare of «Капкан» a calm enemy steps around (stage 5). */
	@Override
	public boolean avoided(BlockPos pos) {
		return this.gear.modules().avoided(pos);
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
			this.gear.leave(player, participant);
			participant.concealment().detach(player, participant.body());
			this.senses.forget(participant.id());
			participant.body().detach(player);
			player.setHealth(player.getMaxHealth());
			participant.setFreeCamera(false);
			participant.setWatching(null);
		} else if (previous.able() && role == PlayerRole.DOWNED) {
			// Unconscious: drops what they carried together, keeps the items in the pockets.
			this.objectives.playerGone(player.getUUID());
		} else if (!previous.inPlay() && role.inPlay() && participant.inside()) {
			player.setCamera(player);
			participant.body().attach(player);
			participant.concealment().attach(player);
			this.gear.enter(player, participant, false);
		}

		if (previous.inPlay() != role.inPlay() || role == PlayerRole.DOWNED) {
			InteractionManager.get(player).ifPresent(manager -> manager.interrupt(player, "message.polnoch.interaction.lost"));
		}

		post(TrialEvent.of(EventKind.ROLE_CHANGED, role.id(), player.getUUID()));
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
			player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_BIG_FALL, SoundSource.PLAYERS, 1.0F, 0.7F);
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

	@Override
	public void message(ServerPlayer player, Component message) {
		player.sendSystemMessage(message);
	}

	@Override
	public boolean isTaskDone(String task) {
		return this.objectives.isTaskDone(task);
	}

	@Override
	public boolean isStageDone(String stage) {
		return this.objectives.isStageDone(stage);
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

	public void playSoundToAll(Holder<SoundEvent> sound, float volume, float pitch) {
		for (ServerPlayer player : connectedPlayers()) {
			player.connection.send(new ClientboundSoundPacket(sound, SoundSource.MASTER, player.getX(), player.getY(), player.getZ(), volume, pitch,
					player.getRandom().nextLong()));
		}
	}

	/**
	 * Opens or closes a door object (both halves). A door of the Institute that the script opens is unlocked too (a
	 * sealed exit opens for good); vanilla doors just switch.
	 */
	public void setDoor(String objectId, boolean open) {
		objectsNamed(objectId).forEach(object -> {
			if (Doors.isDoor(level(), object.pos())) {
				if (open) {
					Doors.setLock(level(), object.pos(), DoorLock.NONE);
				}

				Doors.set(level(), object.pos(), open ? DoorOpening.OPEN : DoorOpening.CLOSED);
				level().playSound(null, object.pos(), open ? SoundEvents.WOODEN_DOOR_OPEN : SoundEvents.WOODEN_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 0.8F);
				return;
			}

			for (BlockPos pos : List.of(object.pos(), object.pos().above())) {
				BlockState state = level().getBlockState(pos);

				if (state.hasProperty(BlockStateProperties.OPEN)) {
					level().setBlock(pos, state.setValue(BlockStateProperties.OPEN, open), BlockPlacer.FLAGS);
				}
			}

			level().playSound(null, object.pos(), open ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.0F, 0.8F);
		});
	}

	/** Replaces the block of an object (a lamp lights up). */
	public void setObjectBlock(String objectId, BlockState state) {
		objectsNamed(objectId).forEach(object -> level().setBlock(object.pos(), state, BlockPlacer.FLAGS));
	}

	/**
	 * The objects a script action names: the one with this id, or — when the name ends with {@code *} — every object
	 * whose id starts with what is before it ({@code lamp_a_*}: all lamps of a zone, {@code gate_*}: the leaves of a
	 * gate). A big map has too many lamps to list each in every scene.
	 */
	public List<RoundObject> objectsNamed(String name) {
		if (!name.endsWith(MapTemplate.GROUP_SUFFIX)) {
			return object(name).map(List::of).orElse(List.of());
		}

		String prefix = name.substring(0, name.length() - MapTemplate.GROUP_SUFFIX.length());
		return this.objects.entrySet().stream().filter(entry -> entry.getKey().startsWith(prefix)).map(Map.Entry::getValue).toList();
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
