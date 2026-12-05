package dev.polnoch.body;

import java.util.Locale;
import java.util.Optional;

import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.player.PlayerRole;

/**
 * Health stages from the Bible: цел → ранен (хромота, кровавый след) → тяжело ранен → без сознания → выбыл.
 * The first three follow the player's health ({@code health.*_below_percent} in the balance); «без сознания»
 * comes from a fatal hit and lasts until a teammate helps or time runs out. «Выбыл» is the role {@link PlayerRole#OUT}.
 */
public enum HealthStage {
	INTACT,
	WOUNDED,
	BADLY_WOUNDED,
	DOWNED;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** The round role that shows this stage. */
	public PlayerRole role() {
		return switch (this) {
			case INTACT -> PlayerRole.INTACT;
			case WOUNDED -> PlayerRole.WOUNDED;
			case BADLY_WOUNDED -> PlayerRole.BADLY_WOUNDED;
			case DOWNED -> PlayerRole.DOWNED;
		};
	}

	/** Whether the player limps and bleeds. */
	public boolean hurt() {
		return this == WOUNDED || this == BADLY_WOUNDED;
	}

	/** Stage of a player who is not unconscious, by health. */
	public static HealthStage forHealth(float health, float maxHealth, BalanceDefinition.Health rules) {
		double percent = maxHealth <= 0 ? 100 : health * 100.0 / maxHealth;

		if (percent < rules.badlyWoundedBelowPercent()) {
			return BADLY_WOUNDED;
		}

		return percent < rules.woundedBelowPercent() ? WOUNDED : INTACT;
	}

	/** The stage a health role stands for (intact, wounded, badly wounded, downed). */
	public static Optional<HealthStage> ofRole(PlayerRole role) {
		return switch (role) {
			case INTACT -> Optional.of(INTACT);
			case WOUNDED -> Optional.of(WOUNDED);
			case BADLY_WOUNDED -> Optional.of(BADLY_WOUNDED);
			case DOWNED -> Optional.of(DOWNED);
			default -> Optional.empty();
		};
	}
}
