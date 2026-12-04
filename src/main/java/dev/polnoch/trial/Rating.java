package dev.polnoch.trial;

import dev.polnoch.data.balance.BalanceDefinition;

/**
 * «Рейтинг эфира» of a round, S (best) to D. Rules (docs/BIBLE.md, «Итоги раунда»; final tuning at stage 14):
 *
 * <ul>
 *     <li>S — won, not longer than {@code rating_s.max_minutes} and not more than {@code rating_s.max_detections} detections;</li>
 *     <li>A — won within {@code trial_minutes.target_max};</li>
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
		if (won) {
			if (minutes <= balance.ratingS().maxMinutes() && detections <= balance.ratingS().maxDetections()) {
				return S;
			}

			return minutes <= balance.trialMinutes().targetMax() ? A : B;
		}

		return stagesTotal > 0 && stagesDone * 2 >= stagesTotal ? C : D;
	}
}
