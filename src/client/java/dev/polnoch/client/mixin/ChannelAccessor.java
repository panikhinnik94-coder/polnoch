package dev.polnoch.client.mixin;

import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Stage 10: the OpenAL source of a channel of the game's sound engine — the acoustics put a filter on it and send it
 * to the reverberation of the room ({@code client.sound.Efx}).
 */
@Mixin(Channel.class)
public interface ChannelAccessor {
	@Accessor("source")
	int polnoch$getSource();
}
