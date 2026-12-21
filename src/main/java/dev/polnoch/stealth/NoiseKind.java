package dev.polnoch.stealth;

import java.util.Locale;

import dev.polnoch.data.balance.BalanceDefinition;

/**
 * Kinds of noise. Each has a base radius from the balance ({@code noise_radius.*}, the Bible's «Радиус шума»); a noise
 * can be made louder or quieter than its base (footsteps on metal, «Лёгкий шаг», the voice's loudness), so the radius
 * of each {@link Noise} is its own. Stage 2 made the first sources (doors, landing, sliding); stage 3 adds footsteps,
 * broken glass, thrown items, the voice and a gasp for air; stage 4 the alarm shout of an enemy (its radius is the
 * enemy's own, the base is the loudest voice); stage 5 the gear, searching containers and the decoy (each with the
 * radius of its own data; the base is a walking step).
 */
public enum NoiseKind {
	/** A door opened or closed by hand, a hiding spot entered or left quietly. */
	DOOR,
	/** A door slammed or pushed open, boards torn off, a hiding spot burst out of. */
	DOOR_SLAM,
	/** A landing after a jump or a vault. */
	LANDING,
	/** Running steps and a slide on the floor. */
	RUN,
	/** A step while crouching (or crawling). */
	CROUCH_STEP,
	/** A step while walking. */
	WALK,
	/** A step on broken glass. */
	GLASS,
	/** A thrown bottle or brick hitting something. */
	THROWN,
	/** The voice (Simple Voice Chat at stage 10, until then the hook and a debug command). */
	VOICE,
	/** A gasp for air after holding the breath too long. */
	GASP,
	/** An enemy raising the alarm when it spots someone (stage 4): other enemies hear it and come. */
	SHOUT,
	/** Gear in use (stage 5): a bandage, a battery, a lock pick slipping, the crack of a shocker or of «Искра». */
	GEAR,
	/** Rummaging through a container for loot (stage 5). */
	SEARCH,
	/** The chirps of the decoy of «Сверчок» (stage 5). */
	DECOY,
	/** A tripwire set off: the bottles on it clatter (stage 6). */
	TRIPWIRE,
	/** An alarm the script of a trial rings where something happened (stage 6): the action {@code noise}. */
	ALARM,
	/** An IV stand knocked over (stage 15): it clatters on the tiles. */
	CLATTER,
	/** A gurney pushed or shoved out of the way (stage 15). */
	GURNEY,
	/** The winch of the lift being turned (stage 15): chains and a groaning drum. */
	WINCH,
	/** A breaker thrown up or down (stage 15). */
	BREAKER,
	/**
	 * A trap of stage 7 set off: the snap of a bear trap, a doll's scream, the bell over a door, a firecracker's bang, the
	 * hiss of gas. The radius is the trap's own ({@code noise} of its file), the base is a thrown bottle.
	 */
	TRAP,
	/**
	 * A knock on a pipe of the foundry (stage 16): heard around like a door — and by an enemy that hears through the pipes
	 * ({@code behavior.hears_pipes}, the Stoker) wherever it is.
	 */
	PIPE,
	/** A bucket of coal clanking as its carrier walks, scooped or thrown into a firebox (stage 16). */
	BUCKET,
	/** A risen board of the parquet under a foot (stage 17): upright it groans, creeping half as loud. */
	CREAK,
	/** A drawer of the catalogue slammed: the card is not in it (stage 17). */
	DRAWER,
	/** A carriage of the mobile stacks rolling on its rails (stage 17). */
	STACKS,
	/** A cracked rack coming down across its aisle (stage 17). */
	COLLAPSE,
	/** A capsule of the pneumatic post going (stage 17). */
	POST;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.noise." + id();
	}

	/** The base radius of this kind, in blocks (the voice: its quietest). */
	public double radius(BalanceDefinition.NoiseRadius radii) {
		return switch (this) {
			case DOOR -> radii.door();
			case DOOR_SLAM -> radii.doorSlam();
			case LANDING -> radii.landing();
			case RUN -> radii.run();
			case CROUCH_STEP -> radii.crouchStep();
			case WALK, GASP, GEAR, SEARCH, DECOY -> radii.walk();
			case GLASS -> radii.glassUnderfoot();
			case THROWN, TRIPWIRE, TRAP -> radii.thrownItem();
			case VOICE -> radii.voiceMin();
			case SHOUT, ALARM -> radii.voiceMax();
			case CLATTER -> radii.ivStand();
			case GURNEY -> radii.gurney();
			case WINCH -> radii.winch();
			case BREAKER -> radii.breaker();
			case PIPE -> radii.pipe();
			case BUCKET -> radii.bucket();
			case CREAK -> radii.creak();
			case DRAWER -> radii.drawer();
			case STACKS -> radii.stacks();
			case COLLAPSE -> radii.collapse();
			case POST -> radii.post();
		};
	}

	public static NoiseKind byOrdinal(int ordinal) {
		NoiseKind[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
