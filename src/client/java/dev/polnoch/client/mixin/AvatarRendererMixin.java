package dev.polnoch.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Avatar;

import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;

import dev.polnoch.client.body.BodyAnimations;
import dev.polnoch.client.fx.Clouding;

/**
 * A vault and a slide last less than a second: the body lies flat at once instead of slowly turning over as when
 * starting to crawl. Stage 8: a player in an enemy's hands turns with its animation. Stage 9: to a clouded player the
 * others are shadows — black figures without a name, without anything in their hands ({@link Clouding}).
 */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
	@Unique
	private static final RenderStateDataKey<Boolean> POLNOCH_SHADOW = RenderStateDataKey.create(() -> "polnoch:shadow");

	@Inject(method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;FF)V",
			at = @At("HEAD"))
	private void polnoch$lieFlat(AvatarRenderState state, PoseStack poseStack, float bodyRot, float scale, CallbackInfo ci) {
		BodyAnimations.lieFlat(state);
	}

	/** Stage 8: a player in an enemy's hands is turned about the hips with its animation (pulled out, thrown). */
	@Inject(method = "setupRotations(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;FF)V",
			at = @At("TAIL"))
	private void polnoch$tilt(AvatarRenderState state, PoseStack poseStack, float bodyRot, float scale, CallbackInfo ci) {
		BodyAnimations.tilt(state, poseStack);
	}

	/** Stage 9: a teammate seen by a clouded player is a shadow. */
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
			at = @At("TAIL"))
	private void polnoch$shadow(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
		boolean shadow = Clouding.shadowed(entity);
		state.setData(POLNOCH_SHADOW, shadow);

		if (shadow) {
			state.nameTag = null;
			state.scoreText = null;
			state.showCape = false;
		}
	}

	@Inject(method = "getTextureLocation(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)Lnet/minecraft/resources/Identifier;",
			at = @At("RETURN"), cancellable = true)
	private void polnoch$shadowSkin(AvatarRenderState state, CallbackInfoReturnable<Identifier> cir) {
		if (Boolean.TRUE.equals(state.getData(POLNOCH_SHADOW))) {
			cir.setReturnValue(Clouding.SHADOW_SKIN);
		}
	}

	@Inject(method = "shouldRenderLayers(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)Z", at = @At("RETURN"), cancellable = true)
	private void polnoch$shadowBare(AvatarRenderState state, CallbackInfoReturnable<Boolean> cir) {
		if (Boolean.TRUE.equals(state.getData(POLNOCH_SHADOW))) {
			cir.setReturnValue(false);
		}
	}
}
