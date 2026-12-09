package dev.polnoch.client.mixin;

import java.util.List;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

import dev.polnoch.client.body.CameraEffects;
import dev.polnoch.client.fx.ScreenEffects;

/**
 * First-person camera of the body. Hooked after the hurt shake, which the game always applies (the walking bob can
 * be switched off in the options; these movements are part of the game and cannot). Stage 9: after the game has
 * extracted a frame, the post effects of the mod write their numbers and ask for their chains; the list the game
 * prepares the chains of a frame from has them in it, after the game's own ({@link ScreenEffects}).
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
	@Inject(method = "bobHurt", at = @At("TAIL"))
	private void polnoch$moveCamera(CameraRenderState camera, PoseStack poseStack, CallbackInfo ci) {
		CameraEffects.apply(camera, poseStack);
	}

	@Inject(method = "extract", at = @At("RETURN"))
	private void polnoch$postEffects(DeltaTracker deltaTracker, boolean advanceGameTime, CallbackInfo ci) {
		ScreenEffects.extract((GameRenderer) (Object) this);
	}

	@ModifyVariable(method = "preparePostEffects", at = @At("HEAD"), argsOnly = true)
	private List<Identifier> polnoch$requestChains(List<Identifier> requested) {
		return ScreenEffects.withRequested(requested);
	}
}
