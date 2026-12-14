package dev.polnoch.trial;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;
import dev.polnoch.command.PolnochCommand;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.player.PlayerRole;

/**
 * The results of a round: counted when the finale ends, told in the chat, shown on the results screen of every player
 * (stage 6). The host — of a lobby room, an operator, the player whose world it is — also reads where the record of the
 * round lies (stage 22).
 */
final class RoundResults {
	private final Round round;

	RoundResults(Round round) {
		this.round = round;
	}

	TrialResults count() {
		Round r = this.round;
		List<TrialResults.PlayerResult> players = new ArrayList<>();

		for (Participant participant : r.participants()) {
			if (participant.role() != PlayerRole.SPECTATOR) {
				players.add(new TrialResults.PlayerResult(participant.id(), participant.name(), participant.role(), participant.tasks(),
						participant.connected()));
			}
		}

		TrialDefinition.Timings timings = r.timings();
		int stagesTotal = r.definition().stages().size();
		int stagesDone = r.objectives().stagesDone();
		int detections = r.enemies().detections();
		Rating rating = Rating.of(r.outcome().success(), r.playTicks() / 1200.0, detections, stagesDone, stagesTotal, r.balance(),
				timings.ratingSMinutes().orElse(r.balance().ratingS().maxMinutes()),
				timings.ratingAMinutes().orElse(r.balance().trialMinutes().targetMax()));
		int revives = r.participants().stream().mapToInt(Participant::revives).sum();
		return new TrialResults(r.trialId(), r.seed(), r.outcome(), r.playTicks(), stagesDone, stagesTotal, r.objectives().tasksDone(),
				r.objectives().tasks().size(), detections, revives, r.objectives().cooperativeDone(), rating, List.copyOf(players));
	}

	/** The results in the chat of every player of the round, and in the log. */
	void announce(TrialResults results) {
		Round r = this.round;
		r.broadcast(Component.translatable("message.polnoch.trial.results.header", r.trialName()).withStyle(ChatFormatting.GOLD));
		r.broadcast(Component.translatable("message.polnoch.trial.results.outcome", Component.translatable(results.outcome().langKey()),
				Component.literal(results.rating().name()).withStyle(ChatFormatting.BOLD)));
		r.broadcast(Component.translatable("message.polnoch.trial.results.progress", results.time(), results.stagesDone(), results.stagesTotal(),
				results.tasksDone(), results.tasksTotal()));
		r.broadcast(Component.translatable("message.polnoch.trial.results.team", results.detections(), results.revives(), results.cooperative()));

		for (TrialResults.PlayerResult player : results.players()) {
			r.broadcast(Component.translatable("message.polnoch.trial.results.player", player.name(), Component.translatable(player.role().langKey()),
					player.tasks()));
		}

		r.broadcast(Component.translatable("message.polnoch.trial.results.seed", Long.toString(results.seed())).withStyle(ChatFormatting.DARK_GRAY));
		Polnoch.LOGGER.info("Round #{} results: {} rating {} in {} (stages {}/{}, tasks {}/{}, seed {})", r.id(), results.outcome().id(), results.rating(),
				results.time(), results.stagesDone(), results.stagesTotal(), results.tasksDone(), results.tasksTotal(), results.seed());
	}

	/**
	 * Where the record of the round lies, for its host: a line of the results with the path in the game folder
	 * ({@code polnoch/records/...}); a click copies the full path.
	 */
	void tellRecord(Path file) {
		Path absolute = file.toAbsolutePath().normalize();
		Path gameDir = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
		String path = absolute.toString();
		String shown = absolute.startsWith(gameDir) ? gameDir.relativize(absolute).toString().replace('\\', '/') : path;
		Component line = Component.translatable("message.polnoch.trial.results.record", Component.literal(shown)
				.withStyle(style -> style.withColor(ChatFormatting.GRAY).withUnderlined(true)
						.withClickEvent(new ClickEvent.CopyToClipboard(path))
						.withHoverEvent(new HoverEvent.ShowText(Component.translatable("message.polnoch.trial.results.record.hover")))));

		for (ServerPlayer player : this.round.connectedPlayers()) {
			if (host(player)) {
				player.sendSystemMessage(line);
			}
		}
	}

	/**
	 * Who hosts the round, as the record goes: the host of a lobby room, an operator (or whoever has
	 * {@code polnoch:command/admin}), the player whose own world it is.
	 */
	private boolean host(ServerPlayer player) {
		if (this.round.host().map(player.getUUID()::equals).orElse(false)) {
			return true;
		}

		if (this.round.server().isSingleplayerOwner(player.nameAndId())) {
			return true;
		}

		return PermissionPredicates.require(PolnochCommand.ADMIN_PERMISSION, PermissionLevel.GAMEMASTERS).test(player.createCommandSourceStack());
	}

	/** The results screen of every player of the round (stage 6). */
	void send() {
		for (Participant participant : this.round.participants()) {
			if (!participant.left()) {
				// The title of the finale goes: the results are read without it behind them.
				this.round.online(participant).ifPresent(player -> player.connection.send(new ClientboundClearTitlesPacket(false)));
				this.round.online(participant).ifPresent(player -> PolnochNetwork.send(player, payload(participant)));
			}
		}

		// Stage 11: the round in two dimensions for the replay of the results screen; the plan is made once.
		ReplayPayload replay = null;

		for (Participant participant : this.round.participants()) {
			if (participant.left()) {
				continue;
			}

			Optional<ServerPlayer> player = this.round.online(participant);

			if (player.isPresent()) {
				if (replay == null) {
					replay = this.round.replay(participant.id());
				}

				ReplayPayload own = replay.forViewer(replay.tracks().stream().filter(track -> track.kind() == ReplayPayload.PLAYER)
						.map(ReplayPayload.Track::name).toList().indexOf(participant.name()));
				PolnochNetwork.send(player.get(), own);
			}
		}
	}

	/** What the results screen of a player shows; empty results before the round has counted them. */
	ResultsPayload payload(Participant viewer) {
		Round r = this.round;
		TrialResults results = r.results().orElseGet(this::count);
		List<ResultsPayload.Player> players = new ArrayList<>();

		for (TrialResults.PlayerResult player : results.players()) {
			players.add(new ResultsPayload.Player(player.name(), player.role().ordinal(), player.tasks(), player.id().equals(viewer.id())));
		}

		// The words of the finale: "Испытание пройдено", "Все испытуемые выбыли".
		String outcome = results.outcome() == RoundOutcome.NONE ? results.outcome().langKey() : "trial.polnoch.finale." + results.outcome().id() + ".subtitle";
		return new ResultsPayload(r.definition().name(), outcome, results.outcome().success(), results.rating().name(), results.durationTicks() / 20,
				results.stagesDone(), results.stagesTotal(), results.tasksDone(), results.tasksTotal(), results.detections(), results.revives(),
				results.cooperative(), r.traps().triggered(), r.traps().disarmed(), r.traps().hung(), results.seed(), r.difficulty().name(),
				r.threat().active() ? r.threat().rating() : -1, (float) (r.threat().active() ? r.threat().multiplier() : 1.0), List.copyOf(players));
	}
}
