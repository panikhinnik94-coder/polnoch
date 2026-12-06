package dev.polnoch.stealth;

import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.player.Habit;

/**
 * How visible a player is («заметность»), from 0 to 1: the share of {@code visibility.range_full_light} at which an
 * enemy with a clear view sees them. 1 is a player walking in full light, seen from 24 blocks.
 *
 * <p>The factors multiply (docs/BIBLE.md, «Видимость» and «Числа скрытности»):
 * <ul>
 *     <li>light at the player (the brighter of feet and eyes): {@code dark_multiplier} at {@code dark_light_threshold}
 *     and below (×0.7 more with «Тёмная лошадка»), 1 at {@code full_light_level}, a straight line between;</li>
 *     <li>crouching or lying low: {@code crouch_multiplier};</li>
 *     <li>standing still: {@code stealth.still_multiplier}; sprinting: {@code stealth.sprint_multiplier};</li>
 *     <li>in a hiding spot: {@code cover_multiplier} (a hidden player counts as still).</li>
 * </ul>
 *
 * @param value      visibility, 0–1
 * @param light      light level at the player, 0–15
 * @param lightShare the light factor
 * @param low        crouching or lying low
 * @param motion     still, walking or running
 * @param hiding     the hiding spot, if any
 */
public record Exposure(double value, int light, double lightShare, boolean low, Motion motion, HidingKind hiding) {
	public static final Exposure NONE = new Exposure(0.0, 0, 0.0, false, Motion.STILL, HidingKind.NONE);

	/** How the player moves, for visibility and footsteps. */
	public enum Motion {
		STILL,
		WALK,
		RUN;
	}

	public static Exposure of(int light, boolean low, Motion motion, HidingKind hiding, boolean darkHorse, BalanceDefinition balance) {
		BalanceDefinition.Visibility rules = balance.visibility();
		BalanceDefinition.Stealth stealth = balance.stealth();
		double lightShare = lightShare(light, rules, darkHorse);
		Motion counted = hiding.hidden() ? Motion.STILL : motion;
		double value = lightShare;
		value *= low ? rules.crouchMultiplier() : 1.0;
		value *= switch (counted) {
			case STILL -> stealth.stillMultiplier();
			case WALK -> 1.0;
			case RUN -> stealth.sprintMultiplier();
		};
		value *= hiding.hidden() ? rules.coverMultiplier() : 1.0;
		return new Exposure(Math.clamp(value, 0.0, 1.0), light, lightShare, low, counted, hiding);
	}

	/** The light factor: dark_multiplier in the dark, 1 in full light, a straight line between. */
	public static double lightShare(int light, BalanceDefinition.Visibility rules, boolean darkHorse) {
		if (light <= rules.darkLightThreshold()) {
			return rules.darkMultiplier() * (darkHorse ? Habit.DARK_HORSE_DARK : 1.0);
		}

		if (light >= rules.fullLightLevel()) {
			return 1.0;
		}

		double t = (light - rules.darkLightThreshold()) / (double) (rules.fullLightLevel() - rules.darkLightThreshold());
		return rules.darkMultiplier() + (1.0 - rules.darkMultiplier()) * t;
	}

	/** How far an enemy with a clear view sees the player, in blocks. */
	public double range(BalanceDefinition balance) {
		return this.value * balance.visibility().rangeFullLight();
	}

	public int percent() {
		return (int) Math.round(this.value * 100);
	}
}
