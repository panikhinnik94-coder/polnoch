package dev.polnoch.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

import dev.polnoch.client.body.BodyAnimations;

/** Third-person poses of the body: limping, the unconscious crawl, helping someone up, vaulting and sliding. */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin {
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
	private void polnoch$animateBody(AvatarRenderState state, CallbackInfo ci) {
		BodyAnimations.apply((PlayerModel) (Object) this, state);
	}
}
