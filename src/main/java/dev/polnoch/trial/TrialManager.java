package dev.polnoch.trial;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.core.LoadedBlocks;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.enemy.model.EntityModels;
import dev.polnoch.gear.Loadout;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.net.HoldBreathPayload;
import dev.polnoch.net.LoadoutPayload;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LockpickInputPayload;
import dev.polnoch.net.MicLevelPayload;
import dev.polnoch.net.MovePayload;
import dev.polnoch.net.PingRequestPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.StrugglePayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PlayerSnapshot;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.trial.instance.InstancePool;
import dev.polnoch.trial.script.TrialEvent;

/**
 * All rounds of a server: starts them, ticks them and routes player events (join, leave, damage, death, moves and
 * marks from the client) to the round of the player. Right clicks reach rounds through the interaction system
 * ({@link RoundInteractions}). One manager per running server.
 */
public final class TrialManager {
	private static final Map<MinecraftServer, TrialManager> MANAGERS = new ConcurrentHashMap<>();
	private static final List<RoundListener> LISTENERS = new CopyOnWriteArrayList<>();

	private final MinecraftServer server;
	private final InstancePool instances;
	private final Map<Integer, Round> rounds = new LinkedHashMap<>();
	private final Map<UUID, Round> byPlayer = new HashMap<>();
	/** What each player chose on the loadout screen last: the next room starts with it (until the server stops). */
	private final Map<UUID, Loadout> loadouts = new HashMap<>();
	private int nextId = 1;

	private TrialManager(MinecraftServer server) {
		this.server = server;
		this.instances = new InstancePool(server);
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			TrialManager manager = new TrialManager(server);
			MANAGERS.put(server, manager);
			manager.instances.cleanUpAfterRestart();
			Polnoch.LOGGER.info("Trials ready: {} instances", manager.instances.levels().size());
			// v0.6.3 (Issue #24): the enemies' models and animations are read now, not in the tick an orderly first throws
			// (up to 50 ms of it).
			EntityModels.get();
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			TrialManager manager = MANAGERS.remove(server);

			if (manager != null) {
				manager.shutdown();
			}

			// v0.6.3: the records are written off the server thread; the server does not stop before they are on disk.
			RecordFiles.drain(RecordFiles.DRAIN_MILLIS);
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			// v0.6.3: the chunks kept by the readers of blocks are asked for again (the levels may have unloaded some).
			LoadedBlocks.serverTicked();
			TrialManager manager = MANAGERS.get(server);

			if (manager != null) {
				manager.tick();
			}
		});
		ServerPlayerEvents.JOIN.register(player -> get(player.level().getServer()).ifPresent(manager -> manager.onJoin(player)));
		ServerPlayerEvents.LEAVE.register(player -> get(player.level().getServer()).ifPresent(manager -> manager.onLeave(player)));
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
			if (entity instanceof ServerPlayer player) {
				return get(player.level().getServer()).map(manager -> manager.allowDeath(player)).orElse(true);
			}

			return true;
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (entity instanceof ServerPlayer player) {
				get(player.level().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()))
						.ifPresent(round -> round.onDamaged(player, damageTaken));
			}
		});
		ServerPlayNetworking.registerGlobalReceiver(MovePayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> round.onMove(context.player(), payload.motion(), payload.pos(), payload.yaw())));
		ServerPlayNetworking.registerGlobalReceiver(PingRequestPayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> {
							round.pings().request(context.player(), payload.pos(), payload.entity());
							round.flush();
						}));
		ServerPlayNetworking.registerGlobalReceiver(HoldBreathPayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> round.onHoldBreath(context.player(), payload.holding())));
		ServerPlayNetworking.registerGlobalReceiver(StrugglePayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> round.onStruggle(context.player())));
		ServerPlayNetworking.registerGlobalReceiver(GearKeyPayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> round.onGearKey(context.player(), payload.key())));
		ServerPlayNetworking.registerGlobalReceiver(LockpickInputPayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> round.onLockpickInput(context.player(), payload.position(), payload.cancel())));
		ServerPlayNetworking.registerGlobalReceiver(LoadoutPayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> round.onLoadout(context.player(), payload.loadout())));
		ServerPlayNetworking.registerGlobalReceiver(LobbyRequestPayload.TYPE, (payload, context) ->
				get(context.server()).ifPresent(manager -> Lobby.handle(manager, context.player(), payload)));
		// Stage 10: how loud the player's microphone is — a voice noise for the enemies of their round.
		ServerPlayNetworking.registerGlobalReceiver(MicLevelPayload.TYPE, (payload, context) ->
				get(context.server()).flatMap(manager -> manager.roundOf(context.player().getUUID()))
						.ifPresent(round -> {
							round.sound().micLevel(context.player(), payload.level());
							round.flush();
						}));
		// Objects of a round, unconscious teammates, getting up alone, hiding spots; doors come after (their own provider).
		InteractionManager.register(new RoundInteractions());
	}

	/** The round playing in an instance level, if any. */
	public Optional<Round> roundIn(ServerLevel level) {
		for (Round round : this.rounds.values()) {
			if (round.instance().map(instance -> instance.level() == level).orElse(false)) {
				return Optional.of(round);
			}
		}

		return Optional.empty();
	}

	public static Optional<TrialManager> get(MinecraftServer server) {
		return Optional.ofNullable(MANAGERS.get(server));
	}

	public static void addListener(RoundListener listener) {
		LISTENERS.add(listener);
	}

	public static void removeListener(RoundListener listener) {
		LISTENERS.remove(listener);
	}

	public static boolean isInstanceLevel(ServerLevel level) {
		return InstancePool.isInstance(level.dimension());
	}

	public MinecraftServer server() {
		return this.server;
	}

	public InstancePool instances() {
		return this.instances;
	}

	public Collection<Round> rounds() {
		return List.copyOf(this.rounds.values());
	}

	public Optional<Round> round(int id) {
		return Optional.ofNullable(this.rounds.get(id));
	}

	public Optional<Round> roundOf(UUID player) {
		return Optional.ofNullable(this.byPlayer.get(player));
	}

	// --- Starting and joining ----------------------------------------------------------------------------

	/** Starts a trial from the loaded content ({@code /polnoch trial start}). */
	public Round start(Identifier trialId, Collection<ServerPlayer> players, RoundOptions options) throws TrialException {
		TrialDefinition definition = ContentManager.TRIAL.get(trialId)
				.orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.trial.unknown", trialId.toString())));
		return start(trialId, definition, players, options);
	}

	/** Starts a round of {@code definition} (tests may pass a definition built in code). */
	public Round start(Identifier trialId, TrialDefinition definition, Collection<ServerPlayer> players, RoundOptions options) throws TrialException {
		if (players.isEmpty()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.no_players"));
		}

		BalanceDefinition balance = ContentManager.BALANCE.get(definition.balance())
				.orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.trial.no_balance", definition.balance().toString())));

		if (players.size() > balance.players().max()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.too_many", players.size(), balance.players().max()));
		}

		for (ServerPlayer player : players) {
			if (this.byPlayer.containsKey(player.getUUID())) {
				throw new TrialException(Component.translatable("commands.polnoch.trial.already_in_round", player.getName(), this.byPlayer.get(player.getUUID()).id()));
			}
		}

		if (this.instances.levels().isEmpty()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.no_instances"));
		}

		Round round = new Round(this.nextId++, trialId, definition, balance, options, this.server, this);
		this.rounds.put(round.id(), round);

		for (ServerPlayer player : players) {
			round.add(player, PlayerRole.INTACT);
			this.byPlayer.put(player.getUUID(), round);
		}

		Polnoch.LOGGER.info("Round #{} ({}) created for {} player(s), seed {}{}", round.id(), trialId, players.size(), round.seed(),
				options.lobby() ? ", a lobby room" : "");
		round.broadcast(options.lobby() ? Lobby.created(round) : Component.translatable("message.polnoch.trial.created", round.trialName(), round.id(),
				(int) Math.ceil(definition.timings().waitingSeconds())).withStyle(ChatFormatting.GOLD));

		if (!options.instant()) {
			Component invite = options.lobby() ? Lobby.invite(round) : round.invite();

			for (ServerPlayer other : this.server.getPlayerList().getPlayers()) {
				if (!this.byPlayer.containsKey(other.getUUID())) {
					other.sendSystemMessage(invite);
				}
			}
		}

		round.flush();
		return round;
	}

	/** Joins a gathering round; with no number, the only round that is gathering. */
	public Round join(ServerPlayer player, Integer roundId) throws TrialException {
		requireFree(player);
		Round round = roundId != null ? this.rounds.get(roundId) : onlyGathering();

		if (round == null) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.no_round", roundId == null ? "?" : roundId.toString()));
		}

		if (round.state() != RoundState.WAITING) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.not_gathering", round.id()));
		}

		BalanceDefinition balance = ContentManager.BALANCE.get(round.definition().balance()).orElse(null);

		if (balance != null && round.playersCount() >= balance.players().max()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.full", round.id(), balance.players().max()));
		}

		round.add(player, PlayerRole.INTACT);
		this.byPlayer.put(player.getUUID(), round);
		round.broadcast(Component.translatable("message.polnoch.trial.joined", player.getName(), round.playersCount()));
		round.flush();
		return round;
	}

	/** Watches a round as a spectator (any state but the end). */
	public Round spectate(ServerPlayer player, int roundId) throws TrialException {
		requireFree(player);
		Round round = this.rounds.get(roundId);

		if (round == null || round.state().ordinal() > RoundState.RESULTS.ordinal()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.no_round", Integer.toString(roundId)));
		}

		round.add(player, PlayerRole.SPECTATOR);
		this.byPlayer.put(player.getUUID(), round);
		round.broadcast(Component.translatable("message.polnoch.trial.spectating", player.getName()));
		round.flush();
		return round;
	}

	/** Leaves the player's round and goes home right away. */
	public void leave(ServerPlayer player) throws TrialException {
		Round round = this.byPlayer.get(player.getUUID());

		if (round == null) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.not_in_round"));
		}

		round.leave(player);
	}

	private void requireFree(ServerPlayer player) throws TrialException {
		Round round = this.byPlayer.get(player.getUUID());

		if (round != null) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.already_in_round", player.getName(), round.id()));
		}
	}

	private Round onlyGathering() {
		List<Round> gathering = this.rounds.values().stream().filter(round -> round.state() == RoundState.WAITING).toList();
		return gathering.size() == 1 ? gathering.getFirst() : null;
	}

	// --- Ticking and events ------------------------------------------------------------------------------

	private void tick() {
		for (Round round : List.copyOf(this.rounds.values())) {
			try {
				round.tick();
			} catch (RuntimeException e) {
				Polnoch.LOGGER.error("Round #{} failed and is stopped; its players are sent home", round.id(), e);
				round.shutdown();
				closed(round);
			}
		}
	}

	private void onJoin(ServerPlayer player) {
		Round round = this.byPlayer.get(player.getUUID());

		if (round != null && round.state().playersInside() && round.participant(player.getUUID()).map(Participant::inside).orElse(false)) {
			round.onRejoin(player);
			return;
		}

		if (player.hasAttached(PolnochAttachments.RETURN_POINT)) {
			// The round ended (or the server restarted) while the player was away.
			restoreHome(player);
			player.sendSystemMessage(Component.translatable("message.polnoch.trial.restored").withStyle(ChatFormatting.GREEN));
			PolnochNetwork.send(player, TrialHudPayload.HIDDEN);
		} else if (isInstanceLevel(player.level())) {
			restoreHome(player);
		}

		if (round == null) {
			// How a newcomer finds the game: the lobby key (stage 6).
			player.sendSystemMessage(Component.translatable("message.polnoch.lobby.welcome", Component.keybind(Lobby.KEY)).withStyle(ChatFormatting.GRAY));
		}
	}

	private void onLeave(ServerPlayer player) {
		Round round = this.byPlayer.get(player.getUUID());

		if (round != null) {
			round.onDisconnect(player);
		}
	}

	private boolean allowDeath(ServerPlayer player) {
		Round round = this.byPlayer.get(player.getUUID());
		return round == null || round.onFatalDamage(player);
	}

	/** The loadout a player chose last, if any. */
	Optional<Loadout> lastLoadout(UUID player) {
		return Optional.ofNullable(this.loadouts.get(player));
	}

	void rememberLoadout(UUID player, Loadout loadout) {
		this.loadouts.put(player, loadout);
	}

	void unbind(UUID player, Round round) {
		this.byPlayer.remove(player, round);
	}

	void closed(Round round) {
		this.rounds.remove(round.id());
		this.byPlayer.values().removeIf(value -> value == round);
	}

	void stateChanged(Round round, RoundState from, RoundState to) {
		for (RoundListener listener : LISTENERS) {
			listener.stateChanged(round, from, to);
		}
	}

	void eventPosted(Round round, TrialEvent event) {
		for (RoundListener listener : LISTENERS) {
			listener.event(round, event);
		}
	}

	void messaged(Round round, ServerPlayer player, Component message) {
		for (RoundListener listener : LISTENERS) {
			listener.message(round, player, message);
		}
	}

	private void shutdown() {
		for (Round round : List.copyOf(this.rounds.values())) {
			round.shutdown();
		}

		this.rounds.clear();
		this.byPlayer.clear();
	}

	// --- Going home --------------------------------------------------------------------------------------

	/**
	 * Sends a player back to where they were before the trial and gives back their things
	 * ({@link PolnochAttachments#RETURN_POINT}). Without a return point, a player stuck in an instance goes
	 * to the world spawn.
	 */
	public static void restoreHome(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		PlayerSnapshot snapshot = player.getAttached(PolnochAttachments.RETURN_POINT);
		ServerLevel overworld = server.overworld();
		Vec3 spawn = Vec3.atBottomCenterOf(overworld.getRespawnData().pos());

		player.closeContainer();

		if (player.isPassenger()) {
			player.stopRiding();
		}

		if (snapshot == null) {
			if (isInstanceLevel(player.level())) {
				Polnoch.LOGGER.warn("{} was in an instance without a return point; sent to the world spawn", player.getName().getString());
				player.teleport(new TeleportTransition(overworld, spawn, Vec3.ZERO, 0.0F, 0.0F, TeleportTransition.DO_NOTHING));
				player.setGameMode(server.getDefaultGameType());
			}

			return;
		}

		ServerLevel home = server.getLevel(snapshot.dimension());
		Vec3 pos = snapshot.pos();

		if (home == null || isInstanceLevel(home)) {
			home = overworld;
			pos = spawn;
		}

		player.teleport(new TeleportTransition(home, pos, Vec3.ZERO, snapshot.yRot(), snapshot.xRot(), TeleportTransition.DO_NOTHING));
		snapshot.restoreState(player);
		player.removeAttached(PolnochAttachments.RETURN_POINT);
		Polnoch.LOGGER.info("{} is back from round #{} with {} items", player.getName().getString(), snapshot.round(), snapshot.itemCount());
	}
}
