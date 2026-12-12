package dev.polnoch.client.sound;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * A {@link LoopSound} that is kept alive while it is wanted (stage 10): started when its loudness first rises over
 * zero, faded towards what its owner asks for, and stopped — its channel given back — a couple of seconds after it has
 * gone silent.
 */
final class Loop {
	/** Ticks of silence after which the sound is stopped. */
	private static final int IDLE = 40;
	/** Ticks before it is tried again after the engine refused it (no channel, no device). */
	private static final int RETRY = 20;

	private final SoundEvent event;
	private final SoundSource source;
	private final float rise;
	private final float fall;
	private LoopSound sound;
	private float gain;
	private int silent;
	private int wait;
	private int starts;

	/**
	 * @param event      what loops
	 * @param source     the game's volume slider it obeys
	 * @param riseTicks  ticks from silence to full
	 * @param fallTicks  ticks from full to silence
	 */
	Loop(SoundEvent event, SoundSource source, int riseTicks, int fallTicks) {
		this.event = event;
		this.source = source;
		this.rise = 1.0F / Math.max(1, riseTicks);
		this.fall = 1.0F / Math.max(1, fallTicks);
	}

	/** How loud it is now, 0–1. */
	float gain() {
		return this.gain;
	}

	/** Whether its sound is with the engine now. */
	boolean playing() {
		return this.sound != null;
	}

	/** How many times it was started. */
	int starts() {
		return this.starts;
	}

	/** One tick: a step towards {@code target} (0–1), scaled by {@code volume}. */
	void tick(Minecraft client, float target, float volume) {
		float wanted = Math.clamp(target, 0.0F, 1.0F);
		this.gain = wanted > this.gain ? Math.min(wanted, this.gain + this.rise) : Math.max(wanted, this.gain - this.fall);
		float heard = this.gain * Math.clamp(volume, 0.0F, 1.0F);

		if (this.sound != null && !client.getSoundManager().isActive(this.sound)) {
			// The engine dropped it (a reload of the sounds, another device).
			this.sound = null;
		}

		if (heard > 0.0005F) {
			this.silent = 0;

			if (this.sound == null) {
				if (this.wait > 0) {
					this.wait--;
					return;
				}

				LoopSound started = new LoopSound(this.event, this.source);
				started.set(heard);
				client.getSoundManager().play(started);

				if (client.getSoundManager().isActive(started)) {
					this.sound = started;
					this.starts++;
				} else {
					this.wait = RETRY;
				}

				return;
			}

			this.sound.set(heard);
		} else if (this.sound != null) {
			this.sound.set(0.0F);

			if (++this.silent > IDLE) {
				stop(client);
			}
		}
	}

	/** Silence at once. */
	void stop(Minecraft client) {
		if (this.sound != null) {
			this.sound.end();
			client.getSoundManager().stop(this.sound);
			this.sound = null;
		}

		this.gain = 0.0F;
		this.silent = 0;
	}
}
