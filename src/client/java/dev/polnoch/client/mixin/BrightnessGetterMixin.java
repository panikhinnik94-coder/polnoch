package dev.polnoch.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;

import dev.polnoch.client.light.ClientLights;

/**
 * Stage 9, dynamic light: the game's default brightness getter (the light of a block as the terrain, the block
 * entities and the light-sampling of models take it) gets the light of the light field's sources in it
 * ({@link ClientLights}). Not for solid blocks: their faces take the light of the air in front of them.
 */
@Mixin(LightCoordsUtil.BrightnessGetter.class)
public interface BrightnessGetterMixin {
	@Inject(method = "lambda$static$0", at = @At("RETURN"), cancellable = true, remap = false)
	private static void polnoch$dynamicLight(BlockAndLightGetter level, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
		int packed = cir.getReturnValueI();
		int lit = ClientLights.withDynamicLight(level, pos, packed);

		if (lit != packed && !level.getBlockState(pos).isSolidRender()) {
			cir.setReturnValue(lit);
		}
	}
}
