package dev.polnoch.stealth;

import java.util.Locale;

import dev.polnoch.data.balance.BalanceDefinition;

/**
 * Kinds of noise. Each takes its radius from the balance ({@code noise_radius.*}, the Bible's «Радиус шума»).
 * Stage 2 makes the first sources (doors, landing, sliding); stage 3 adds steps, glass, thrown items and the voice,
 * and makes enemies listen.
 */
public enum NoiseKind {
	/** A door opened or closed by hand. */
	DOOR,
	/** A door slammed or pushed open, boards torn off. */
	DOOR_SLAM,
	/** A landing after a jump or a vault. */
	LANDING,
	/** Running steps and a slide on the floor. */
	RUN;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** How far this noise carries, in blocks. */
	public double radius(BalanceDefinition.NoiseRadius radii) {
		return switch (this) {
			case DOOR -> radii.door();
			case DOOR_SLAM -> radii.doorSlam();
			case LANDING -> radii.landing();
			case RUN -> radii.run();
		};
	}
}
