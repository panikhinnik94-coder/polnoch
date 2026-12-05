package dev.polnoch.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;

import dev.polnoch.client.body.CameraEffects;

/**
 * First-person camera of the body. Hooked after the hurt shake, which the game always applies (the walking bob can
 * be switched off in the options; these movements are part of the game and cannot).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Inject(method = "bobHurt", at = @At("TAIL"))
	private void polnoch$moveCamera(CameraRenderState camera, PoseStack poseStack, CallbackInfo ci) {
		CameraEffects.apply(camera, poseStack);
	}
}
