package dev.polnoch.sound;

import java.util.Locale;

import net.minecraft.sounds.SoundEvent;

import dev.polnoch.registry.PolnochSounds;

/**
 * A short accent of the round's sound (stage 10) — «стингер»: it marks a moment and has no place in the world, so
 * the round sends it to the players it is for and their clients play it over the music ({@code net.SoundCuePayload}).
 * Each moment has its own, so it is known by ear:
 *
 * <ul>
 * <li>{@link #SPOTTED} — an enemy saw the player; {@link #HEARD} — an enemy heard them and turns to look;</li>
 * <li>{@link #LOST} — the chase lost them; {@link #CLEAR} — nobody looks for them any more;</li>
 * <li>{@link #GRAB} — an enemy caught them; {@link #DOWN} — they fell unconscious; {@link #TEAMMATE_DOWN} — a teammate
 *     did; {@link #REVIVE} — they are back on their feet;</li>
 * <li>{@link #TASK} — a task is done; {@link #STAGE} — a stage of the trial is; {@link #WIN} and {@link #LOSE} — the
 *     round ended;</li>
 * <li>{@link #BROADCAST_PEAK} and {@link #BROADCAST_LULL} — «Диктор» goes on the air; {@link #POWER_ON} and
 *     {@link #POWER_OFF} — a floor got its light or lost it.</li>
 * </ul>
 */
public enum SoundCue {
	SPOTTED("stinger.spotted"),
	HEARD("stinger.heard"),
	LOST("stinger.lost"),
	CLEAR("stinger.clear"),
	GRAB("stinger.grab"),
	DOWN("stinger.down"),
	TEAMMATE_DOWN("stinger.teammate_down"),
	REVIVE("stinger.revive"),
	TASK("stinger.task"),
	STAGE("stinger.stage"),
	WIN("stinger.win"),
	LOSE("stinger.lose"),
	BROADCAST_PEAK("broadcast.peak"),
	BROADCAST_LULL("broadcast.lull"),
	POWER_ON("power.on"),
	POWER_OFF("power.off");

	private final String sound;

	SoundCue(String sound) {
		this.sound = sound;
	}

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** The name of its sound event in the catalog. */
	public String soundName() {
		return this.sound;
	}

	public SoundEvent sound() {
		return PolnochSounds.require(this.sound);
	}

	public static SoundCue byOrdinal(int ordinal) {
		SoundCue[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
