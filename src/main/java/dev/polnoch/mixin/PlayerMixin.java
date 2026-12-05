package dev.polnoch.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.body.BodyPoses;

/**
 * The body's hooks in the player: a player who crawls, vaults, slides or lies unconscious is kept in the swimming
 * pose (on land, the crawl: a box 0.6 blocks high), and the local player's movement follows a vault or slide instead
 * of the usual walking.
 */
@Mixin(Player.class)
public abstract class PlayerMixin implements BodyPoses.PoseRefresher {
	@Shadow
	protected abstract void updatePlayerPose();

	@Inject(method = "getDesiredPose", at = @At("RETURN"), cancellable = true)
	private void polnoch$lieLow(CallbackInfoReturnable<Pose> cir) {
		if (BodyPoses.forceProne((Player) (Object) this)) {
			cir.setReturnValue(Pose.SWIMMING);
		}
	}

	@Inject(method = "travel", at = @At("HEAD"), cancellable = true)
	private void polnoch$followMove(Vec3 input, CallbackInfo ci) {
		if (BodyPoses.overrideTravel((Player) (Object) this)) {
			ci.cancel();
		}
	}

	@Override
	public void polnoch$refreshPose() {
		this.updatePlayerPose();
	}
}
