package dev.polnoch.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

import dev.polnoch.client.light.ClientLights;

/** Stage 9, dynamic light: an entity in the beam of a lamp is lit by it ({@link ClientLights}). */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
	@Inject(method = "getBlockLightLevel", at = @At("RETURN"), cancellable = true)
	private void polnoch$dynamicLight(Entity entity, BlockPos pos, CallbackInfoReturnable<Integer> cir) {
		int dynamic = ClientLights.at(pos);

		if (dynamic > cir.getReturnValueI()) {
			cir.setReturnValue(dynamic);
		}
	}
}
