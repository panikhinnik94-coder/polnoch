package dev.polnoch.client.mixin;

import java.util.Map;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.client.sounds.SoundEngine;

import dev.polnoch.client.sound.ClientAcoustics;

/**
 * Stage 10: every sound the game starts passes here. In the pavilion of a round the game's own footsteps of players
 * are not played (the round has its own, by the floor and the gait), and a sound of the world gets its acoustics: it
 * is heard from the doorway its way comes through, as far away as that way is long, muffled by walls and closed doors,
 * in the reverberation of the room ({@link ClientAcoustics}).
 */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
	@Shadow
	@Final
	private Map<SoundInstance, ChannelAccess.ChannelHandle> instanceToChannel;

	@Inject(method = "play", at = @At("HEAD"), cancellable = true)
	private void polnoch$ownFootsteps(SoundInstance instance, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (ClientAcoustics.silenced(instance)) {
			cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
		}
	}

	@Inject(method = "play", at = @At("RETURN"))
	private void polnoch$acoustics(SoundInstance instance, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (cir.getReturnValue() == SoundEngine.PlayResult.STARTED) {
			ChannelAccess.ChannelHandle handle = this.instanceToChannel.get(instance);

			if (handle != null) {
				ClientAcoustics.started(instance, handle);
			}
		}
	}
}
