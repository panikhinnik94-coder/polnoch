package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.gear.ModuleDefinition;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LobbyStatePayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.player.PlayerRole;

/**
 * The lobby of trials (stage 6, simple; the hub comes at stage 13): a player makes a room for a trial, friends enter it,
 * everyone picks their gear, the host starts the round.
 *
 * <p>A room is a round that gathers players ({@link RoundState#WAITING}) made with {@link RoundOptions#LOBBY}: its wait
 * has no timer. Whoever made it is the host; when the host leaves, the player who has been in the room longest becomes
 * one. «Готов» is a mark for the host, nothing waits for it.
 *
 * <p>The client drives it with {@link LobbyRequestPayload} (the lobby screen, key J) and gets a
 * {@link LobbyStatePayload} back; {@code /polnoch lobby ...} does the same from the chat.
 */
public final class Lobby {
	/** Making a room. Everyone may by default; a permissions mod can narrow it. */
	public static final Identifier CREATE_PERMISSION = Polnoch.id("lobby/create");
	/** The key of the lobby screen, for hints in messages. */
	public static final String KEY = "key.polnoch.lobby";

	private Lobby() {
	}

	/** A request from the lobby screen: see {@link #handle(TrialManager, ServerPlayer, LobbyRequestPayload.Action, String, boolean)}. */
	public static Optional<Component> handle(TrialManager manager, ServerPlayer player, LobbyRequestPayload request) {
		return handle(manager, player, request.action(), request.argument(), request.action() == LobbyRequestPayload.Action.OPEN);
	}

	/**
	 * A request of a player: does it, answers with the lobby as the player now sees it and tells the others in the room.
	 *
	 * @param open show the lobby screen to the player (the key, or a command typed in the chat)
	 * @return why the request was refused, empty when it was done
	 */
	public static Optional<Component> handle(TrialManager manager, ServerPlayer player, LobbyRequestPayload.Action action, String argument, boolean open) {
		Set<Round> touched = new LinkedHashSet<>();
		manager.roundOf(player.getUUID()).ifPresent(touched::add);
		Optional<Component> refusal = Optional.empty();

		try {
			switch (action) {
				case OPEN, REFRESH -> {
				}
				case CREATE -> create(manager, player, argument);
				case JOIN -> join(manager, player, argument);
				case READY -> ready(manager, player);
				case START -> start(manager, player);
				case DIFFICULTY -> difficulty(manager, player, argument);
				case LEAVE -> manager.leave(player);
			}
		} catch (TrialException e) {
			refusal = Optional.of(e.component());
		}

		manager.roundOf(player.getUUID()).ifPresent(touched::add);
		PolnochNetwork.send(player, state(manager, player, open, refusal.orElse(Component.empty())));

		if (action != LobbyRequestPayload.Action.OPEN && action != LobbyRequestPayload.Action.REFRESH) {
			for (Round round : touched) {
				tell(manager, round, player);
			}
		}

		return refusal;
	}

	/** Sends the lobby again to everyone in a room but {@code except}: somebody came, left or pressed «Готов». */
	static void tell(TrialManager manager, Round round, ServerPlayer except) {
		if (round.state() == RoundState.CLOSED) {
			return;
		}

		for (ServerPlayer other : round.connectedPlayers()) {
			if (other != except) {
				PolnochNetwork.send(other, state(manager, other, false, Component.empty()));
			}
		}
	}

	/** Whether the player may make rooms. */
	public static boolean mayCreate(ServerPlayer player) {
		Predicate<CommandSourceStack> allowed = PermissionPredicates.require(CREATE_PERMISSION, PermissionLevel.ALL);
		return allowed.test(player.createCommandSourceStack());
	}

	/** Makes a room for a trial; the player is its host. */
	public static Round create(TrialManager manager, ServerPlayer player, String trial) throws TrialException {
		if (!mayCreate(player)) {
			throw new TrialException(Component.translatable("message.polnoch.lobby.error.no_permission"));
		}

		Identifier id = Identifier.tryParse(trial);

		if (id == null || ContentManager.TRIAL.get(id).isEmpty()) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.unknown", trial));
		}

		Round round = manager.start(id, List.of(player), RoundOptions.LOBBY);
		round.setHost(player.getUUID());
		return round;
	}

	/** Enters a room by the number of its round. */
	public static Round join(TrialManager manager, ServerPlayer player, String room) throws TrialException {
		int id;

		try {
			id = Integer.parseInt(room.trim());
		} catch (NumberFormatException e) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.no_round", room));
		}

		return manager.join(player, id);
	}

	/** Presses or releases «Готов». */
	public static boolean ready(TrialManager manager, ServerPlayer player) throws TrialException {
		Round round = room(manager, player);
		boolean ready = !round.participant(player.getUUID()).map(Participant::ready).orElse(false);
		round.setReady(player.getUUID(), ready);
		return ready;
	}

	/** The host starts the round of their room. */
	public static Round start(TrialManager manager, ServerPlayer player) throws TrialException {
		Round round = room(manager, player);

		if (!round.lobby()) {
			throw new TrialException(Component.translatable("message.polnoch.lobby.error.timer"));
		}

		if (!round.host().map(player.getUUID()::equals).orElse(false)) {
			throw new TrialException(Component.translatable("message.polnoch.lobby.error.not_host"));
		}

		int min = round.balance().players().min();

		if (round.playersCount() < min) {
			throw new TrialException(Component.translatable("message.polnoch.lobby.error.too_few", min));
		}

		round.startFromLobby();
		Polnoch.LOGGER.info("Round #{}: started from the lobby by {} with {} player(s)", round.id(), player.getName().getString(), round.playersCount());
		return round;
	}

	/**
	 * The host chooses the difficulty of their room (stage 7): the one named, or the next of {@link #difficulties()} when
	 * none is.
	 */
	public static Identifier difficulty(TrialManager manager, ServerPlayer player, String argument) throws TrialException {
		Round round = room(manager, player);

		if (!round.lobby() || !round.host().map(player.getUUID()::equals).orElse(false)) {
			throw new TrialException(Component.translatable("message.polnoch.lobby.error.not_host"));
		}

		List<Identifier> order = difficulties();
		Identifier next = argument.isBlank() ? order.get((order.indexOf(round.difficultyId()) + 1) % order.size()) : Identifier.tryParse(argument);

		if (next == null) {
			throw new TrialException(Component.translatable("commands.polnoch.trial.difficulty.unknown", argument));
		}

		round.setDifficulty(next);
		return next;
	}

	/** The difficulties a room can have: the Bible's three in their order, then any a data pack adds. */
	public static List<Identifier> difficulties() {
		List<Identifier> order = new ArrayList<>();

		for (Identifier id : DifficultyDefinition.ORDER) {
			if (ContentManager.DIFFICULTY.get(id).isPresent()) {
				order.add(id);
			}
		}

		ContentManager.DIFFICULTY.entries().keySet().stream().filter(id -> !order.contains(id)).sorted().forEach(order::add);

		if (order.isEmpty()) {
			order.add(DifficultyDefinition.NORMAL);
		}

		return order;
	}

	/** The room the player is in: a round that still gathers. */
	private static Round room(TrialManager manager, ServerPlayer player) throws TrialException {
		Round round = manager.roundOf(player.getUUID()).orElseThrow(() -> new TrialException(Component.translatable("message.polnoch.lobby.error.no_room")));

		if (!round.gathering()) {
			throw new TrialException(Component.translatable("message.polnoch.lobby.error.started"));
		}

		return round;
	}

	/** The lobby as a player sees it. */
	public static LobbyStatePayload state(TrialManager manager, ServerPlayer player, boolean open, Component message) {
		boolean mayCreate = mayCreate(player);
		List<LobbyStatePayload.Trial> trials = new ArrayList<>();

		ContentManager.TRIAL.entries().forEach((id, trial) -> {
			if (trial.debug() && !DebugMode.isEnabled()) {
				return;
			}

			Optional<BalanceDefinition> balance = ContentManager.BALANCE.get(trial.balance());
			trials.add(new LobbyStatePayload.Trial(id.toString(), trial.name(), balance.map(b -> b.players().min()).orElse(1),
					balance.map(b -> b.players().max()).orElse(4), mayCreate));
		});

		// The trials players come for first, the developers' ones after them; stage 16: the campaign in the order of its
		// zones (the hospital, the foundry, the archive).
		trials.sort(java.util.Comparator.comparing((LobbyStatePayload.Trial trial) -> isDebug(trial.id())).thenComparingInt(trial -> campaignIndex(trial.id())));
		List<LobbyStatePayload.Room> rooms = new ArrayList<>();

		for (Round round : manager.rounds()) {
			if (round.gathering()) {
				rooms.add(new LobbyStatePayload.Room(round.id(), round.definition().name(), hostName(round), round.playersCount(),
						round.balance().players().max()));
			}
		}

		Optional<LobbyStatePayload.Inside> inside = manager.roundOf(player.getUUID())
				.filter(round -> round.state() != RoundState.CLOSED)
				.map(round -> inside(round, player));
		return new LobbyStatePayload(open, List.copyOf(trials), List.copyOf(rooms), inside, message);
	}

	/**
	 * Stage 16: the trials of the campaign in the order of the zones of the Bible — 1 «Корпус «Белый»», 2 «Цех «Ржавчина»»,
	 * stage 17: 3 «Архив «Тишина»».
	 */
	static final List<Identifier> CAMPAIGN = List.of(dev.polnoch.map.WhiteHospital.ID, dev.polnoch.map.RustFoundry.ID, dev.polnoch.map.SilenceArchive.ID);

	/** Where a trial stands in the campaign; trials out of it come after, in the order of the content. */
	private static int campaignIndex(String trial) {
		Identifier id = Identifier.tryParse(trial);
		int index = id == null ? -1 : CAMPAIGN.indexOf(id);
		return index < 0 ? CAMPAIGN.size() : index;
	}

	private static boolean isDebug(String trial) {
		Identifier id = Identifier.tryParse(trial);
		return id != null && ContentManager.TRIAL.get(id).map(TrialDefinition::debug).orElse(false);
	}

	private static LobbyStatePayload.Inside inside(Round round, ServerPlayer viewer) {
		Optional<UUID> host = hostOf(round);
		List<LobbyStatePayload.Member> members = new ArrayList<>();

		for (Participant participant : round.participants()) {
			if (participant.left() || participant.role() == PlayerRole.SPECTATOR) {
				continue;
			}

			Optional<ModuleDefinition> module = participant.loadout().module().flatMap(ContentManager.MODULE::get);
			members.add(new LobbyStatePayload.Member(participant.name(), host.map(participant.id()::equals).orElse(false), participant.ready(),
					module.map(ModuleDefinition::name).orElse(""), participant.loadout().level(), participant.id().equals(viewer.getUUID())));
		}

		return new LobbyStatePayload.Inside(round.id(), round.definition().name(), round.definition().briefing(), round.state().ordinal(),
				round.lobby() && host.map(viewer.getUUID()::equals).orElse(false), round.balance().players().min(), round.balance().players().max(),
				List.copyOf(members), round.difficulty().name());
	}

	/** The host of a room; for a round started by a command, whoever is first in it. */
	private static Optional<UUID> hostOf(Round round) {
		return round.host().or(() -> round.participants().stream().filter(p -> !p.left() && p.role() != PlayerRole.SPECTATOR).map(Participant::id).findFirst());
	}

	private static String hostName(Round round) {
		return hostOf(round).flatMap(round::participant).map(Participant::name).orElse("");
	}

	/** "Комната #3: «…». Позовите друзей…": what the host reads in the chat when the room is made. */
	static Component created(Round round) {
		return Component.translatable("message.polnoch.lobby.created", round.trialName(), round.id(), Component.keybind(KEY)).withStyle(ChatFormatting.GOLD);
	}

	/** The invite to a room for the players who are not in a round: "[Войти]". */
	static Component invite(Round round) {
		MutableComponent button = Component.translatable("message.polnoch.lobby.invite.button")
				.withStyle(style -> style.withColor(ChatFormatting.GREEN).withUnderlined(true)
						.withClickEvent(new ClickEvent.RunCommand("/polnoch lobby join " + round.id()))
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable("message.polnoch.trial.invite.hover", round.trialName()))));
		return Component.translatable("message.polnoch.lobby.invite", hostName(round), round.trialName(), button, Component.keybind(KEY));
	}
}
