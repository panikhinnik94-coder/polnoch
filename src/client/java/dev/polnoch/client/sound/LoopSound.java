package dev.polnoch.client.sound;

import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/**
 * A loop with no place in the world whose loudness is set from outside every tick (stage 10): a layer of the music, a
 * bed of the ambience, the player's own breath, the hum of the night vision device. It starts silent and is faded by
 * whoever owns it; the game's sound engine reads its volume every tick.
 */
final class LoopSound extends AbstractTickableSoundInstance {
	LoopSound(SoundEvent event, SoundSource source) {
		super(event, source, SoundInstance.createUnseededRandom());
		this.looping = true;
		this.delay = 0;
		this.volume = 0.0F;
		this.pitch = 1.0F;
		this.relative = true;
		this.attenuation = SoundInstance.Attenuation.NONE;
	}

	/** How loud it is from now on, 0–1. */
	void set(float gain) {
		this.volume = Math.clamp(gain, 0.0F, 1.0F);
	}

	float gain() {
		return this.volume;
	}

	/** Stops it for good (a new one is made to play it again). */
	void end() {
		stop();
	}

	@Override
	public void tick() {
	}

	@Override
	public boolean canStartSilent() {
		return true;
	}
}
