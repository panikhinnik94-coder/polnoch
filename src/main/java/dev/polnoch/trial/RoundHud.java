package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;

import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.objective.StageRuntime;
import dev.polnoch.objective.TaskRuntime;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.instance.TrialInstance;

/**
 * The trial panel of every player of a round (docs/architecture/client.md): the state and its timer, the stage and its
 * tasks, the player's role or a status line, and from stage 6 the team — everyone's state and the room they are in. A
 * player gets the panel only when it changed.
 */
final class RoundHud {
	private final Round round;

	RoundHud(Round round) {
		this.round = round;
	}

	/** Sends every player of the round their panel if it changed since the last one they got. */
	void update() {
		if (this.round.state() == RoundState.CLOSED) {
			return;
		}

		for (Participant participant : this.round.participants()) {
			if (participant.left()) {
				continue;
			}

			this.round.online(participant).ifPresent(player -> {
				TrialHudPayload hud = panel(participant);

				if (!hud.equals(participant.lastHud())) {
					participant.setLastHud(hud);
					PolnochNetwork.send(player, hud);
				}
			});
		}
	}

	/** What the trial panel of a player shows now (sent when it changes; tests read it here). */
	TrialHudPayload panel(Participant participant) {
		Round r = this.round;
		RoundState state = r.state();
		TrialDefinition.Timings timings = r.timings();
		Optional<StageRuntime> stage = state.ordinal() >= RoundState.PLAYING.ordinal() ? r.objectives().currentStage() : Optional.empty();
		List<TrialHudPayload.Line> lines = new ArrayList<>();

		stage.ifPresent(current -> {
			for (TaskRuntime task : current.tasks()) {
				int flags = (task.isDone() ? TrialHudPayload.Line.DONE : 0)
						| (task.status() == TaskRuntime.Status.LOCKED ? TrialHudPayload.Line.LOCKED : 0)
						| (task.definition().optional() ? TrialHudPayload.Line.OPTIONAL : 0);
				lines.add(new TrialHudPayload.Line(task.definition().title(), task.progress(), task.target(), flags));
			}
		});

		int seconds = switch (state) {
			case WAITING -> r.lobby() ? 0 : secondsLeft(timings.waitingSeconds());
			case BRIEFING -> secondsLeft(timings.briefingSeconds());
			case PLAYING -> Math.max(0, (r.timeLimitTicks() - r.playTicks() + 19) / 20);
			case FINALE, RETURNING, CLOSED, LOADING -> 0;
			case RESULTS -> secondsLeft(timings.resultsSeconds());
		};

		String status = "";
		String statusArg = "";

		switch (state) {
			case WAITING -> {
				status = r.lobby() ? "hud.polnoch.trial.status.lobby" : "hud.polnoch.trial.status.waiting";
				statusArg = Integer.toString(r.playersCount());
			}
			case BRIEFING -> status = r.instance().isEmpty() ? "hud.polnoch.trial.status.no_instance" : "hud.polnoch.trial.status.briefing";
			case LOADING -> {
				status = "hud.polnoch.trial.status.loading";
				statusArg = Integer.toString(r.placer().map(placer -> (int) Math.floor(placer.progress() * 100)).orElse(0));
			}
			case FINALE -> status = r.outcome().langKey();
			case RESULTS -> {
				status = "hud.polnoch.trial.status.rating";
				statusArg = r.results().map(results -> results.rating().name()).orElse("?");
			}
			default -> {
			}
		}

		return new TrialHudPayload(true, r.id(), r.definition().name(), state.ordinal(),
				stage.map(current -> current.definition().title()).orElse(""), stage.map(current -> current.index() + 1).orElse(0),
				r.definition().stages().size(), List.copyOf(lines), seconds, participant.role().ordinal(), status, statusArg, team(participant));
	}

	/** The team panel of a player (stage 6): everyone who plays, their state and the room they are in. Only while the round plays. */
	private List<TrialHudPayload.Mate> team(Participant viewer) {
		if (this.round.state() != RoundState.PLAYING) {
			return List.of();
		}

		List<TrialHudPayload.Mate> team = new ArrayList<>();
		long now = this.round.gameTime();

		for (Participant mate : this.round.participants()) {
			if (mate.left() || mate.role() == PlayerRole.SPECTATOR) {
				continue;
			}

			int seconds = mate.role() == PlayerRole.DOWNED ? mate.body().state().downedSecondsLeft(now) : 0;
			team.add(new TrialHudPayload.Mate(mate.name(), mate.role().ordinal(), seconds, mate.role().inPlay() ? place(mate) : "", mate == viewer));
		}

		return List.copyOf(team);
	}

	/** Lang key of the room a player is in ({@code MapTemplate.roomAt}); "" outside every room or offline. */
	String place(Participant participant) {
		Optional<TrialInstance> instance = this.round.instance();

		if (instance.isEmpty() || !participant.inside()) {
			return "";
		}

		return this.round.online(participant).filter(player -> player.level() == instance.get().level()).flatMap(player -> {
			BlockPos origin = instance.get().origin();
			BlockPos feet = player.blockPosition();
			return this.round.map().roomAt(feet.getX() - origin.getX(), feet.getY() - origin.getY(), feet.getZ() - origin.getZ());
		}).orElse("");
	}

	private int secondsLeft(double stateSeconds) {
		return Math.max(0, (int) Math.ceil(stateSeconds - this.round.stateTicks() / 20.0));
	}
}
