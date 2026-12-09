package dev.polnoch.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.client.atmosphere.LampFlicker;

/**
 * Stage 9: a block the server sets wins over this client's own flicker of a faulty lamp ({@link LampFlicker}) — the
 * power of a section goes out, the lamp stays as the server says.
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "setServerVerifiedBlockState", at = @At("HEAD"))
	private void polnoch$serverWins(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
		LampFlicker.serverSet(pos);
	}
}
