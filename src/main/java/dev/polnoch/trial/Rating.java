package dev.polnoch.trial;

import dev.polnoch.data.balance.BalanceDefinition;

/**
 * «Рейтинг эфира» of a round, S (best) to D. Rules (docs/BIBLE.md, «Итоги раунда»; final tuning at stage 14):
 *
 * <ul>
 *     <li>S — won, not longer than {@code rating_s.max_minutes} and not more than {@code rating_s.max_detections} detections;</li>
 *     <li>A — won within {@code trial_minutes.target_max};</li>
 *     <li>(a trial may set its own minutes for S and A: {@code timings.rating_s_minutes}, {@code timings.rating_a_minutes});</li>
 *     <li>B — won;</li>
 *     <li>C — lost with at least half of the stages done;</li>
 *     <li>D — lost earlier.</li>
 * </ul>
 */
public enum Rating {
	S,
	A,
	B,
	C,
	D;

	public static Rating of(boolean won, double minutes, int detections, int stagesDone, int stagesTotal, BalanceDefinition balance) {
		return of(won, minutes, detections, stagesDone, stagesTotal, balance, balance.ratingS().maxMinutes(), balance.trialMinutes().targetMax());
	}

	/** The same with the trial's own minutes for S and A ({@code timings.rating_s_minutes}, {@code timings.rating_a_minutes}). */
	public static Rating of(boolean won, double minutes, int detections, int stagesDone, int stagesTotal, BalanceDefinition balance, double sMinutes,
			double aMinutes) {
		if (won) {
			if (minutes <= sMinutes && detections <= balance.ratingS().maxDetections()) {
				return S;
			}

			return minutes <= aMinutes ? A : B;
		}

		return stagesTotal > 0 && stagesDone * 2 >= stagesTotal ? C : D;
	}
}
