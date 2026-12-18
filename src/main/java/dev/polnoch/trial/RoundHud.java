package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;

import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.net.WatchersPayload;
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
	/** «Глаза» go to the players every other tick at most (stage 11). */
	static final int WATCHERS_EVERY = 2;
	/** An enemy this little aware of a player does not count as noticing them. */
	static final double MIN_AWARENESS = 0.02;

	private final Round round;
	private final Map<UUID, WatchersPayload> lastWatchers = new HashMap<>();

	RoundHud(Round round) {
		this.round = round;
	}

	/** Sends every player of the round their panel if it changed since the last one they got. */
	void update() {
		if (this.round.state() == RoundState.CLOSED) {
			return;
		}

		// v0.6.2 (Issue #22): out of the play (the finale, the results) the clock of the play stands still — the empty list
		// goes at once then, or the last arcs (red, in a chase) stayed on the screen until the round closed.
		boolean watchers = this.round.state() != RoundState.PLAYING || this.round.playTicks() % WATCHERS_EVERY == 0;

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

				if (watchers) {
					WatchersPayload seen = watchers(participant);

					if (!seen.equals(this.lastWatchers.getOrDefault(participant.id(), WatchersPayload.NONE))) {
						this.lastWatchers.put(participant.id(), seen);
						PolnochNetwork.send(player, seen);
					}
				}
			});
		}
	}

	/**
	 * Stage 11, «глаза»: the enemies that are noticing a player in play — how aware each is (in steps of 5 %), whether it
	 * sees them now or hunts them — the most aware first. Nobody, outside the play or for a player out of it. Since v0.6.2
	 * (Issue #22) a hunt is red only while the enemy knows where the player is ({@code EnemyBrain#knowsWhere}); one that
	 * has lost them searches, at what it still remembers of them.
	 */
	WatchersPayload watchers(Participant participant) {
		if (this.round.state() != RoundState.PLAYING || !participant.role().inPlay() || !participant.inside()) {
			return WatchersPayload.NONE;
		}

		List<WatchersPayload.Watcher> list = new ArrayList<>();

		for (EnemyBrain brain : this.round.enemies().brains()) {
			double awareness = brain.awareness(participant.id());
			boolean hunts = brain.state().hunting() && brain.target().filter(participant.id()::equals).isPresent();

			if (awareness < MIN_AWARENESS && !hunts) {
				continue;
			}

			boolean knows = brain.knowsWhere(participant.id());
			int percent = hunts && knows ? 100 : (int) Math.clamp(Math.round(awareness * 20.0) * 5L, 5L, 100L);
			int state = hunts ? (knows ? WatchersPayload.HUNTS : WatchersPayload.SEARCHES)
					: brain.sees(participant.id()) ? WatchersPayload.SEES : WatchersPayload.AWARE;
			list.add(new WatchersPayload.Watcher(brain.mob().getId(), percent, state));
		}

		list.sort((a, b) -> b.awareness() != a.awareness() ? b.awareness() - a.awareness() : a.entity() - b.entity());
		return list.isEmpty() ? WatchersPayload.NONE : new WatchersPayload(List.copyOf(list.subList(0, Math.min(WatchersPayload.MAX, list.size()))));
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
