package dev.polnoch.trial;

import java.util.List;
import java.util.UUID;

import net.minecraft.resources.Identifier;

import dev.polnoch.player.PlayerRole;

/**
 * The results of a round («итоги»), counted when it ends.
 *
 * @param trial          which trial
 * @param seed           the seed (to replay the same layout)
 * @param outcome        how it ended
 * @param durationTicks  time in the playing state
 * @param stagesDone     stages done
 * @param stagesTotal    stages of the trial
 * @param tasksDone      tasks done
 * @param tasksTotal     tasks of the trial
 * @param detections     times the players were spotted (enemies come at stage 4; 0 until then)
 * @param revives        times a teammate was revived (stage 2; 0 until then)
 * @param cooperative    tasks done together (carrying)
 * @param rating         «рейтинг эфира»
 * @param players        every player who took part (not pure spectators)
 */
public record TrialResults(Identifier trial, long seed, RoundOutcome outcome, int durationTicks, int stagesDone, int stagesTotal,
		int tasksDone, int tasksTotal, int detections, int revives, int cooperative, Rating rating, List<PlayerResult> players) {
	public double minutes() {
		return this.durationTicks / 1200.0;
	}

	/** "mm:ss" */
	public String time() {
		int seconds = this.durationTicks / 20;
		return String.format("%d:%02d", seconds / 60, seconds % 60);
	}

	/**
	 * @param id        player UUID
	 * @param name      player name
	 * @param role      role at the end
	 * @param tasks     tasks the player finished
	 * @param connected online at the end
	 */
	public record PlayerResult(UUID id, String name, PlayerRole role, int tasks, boolean connected) {
	}
}
