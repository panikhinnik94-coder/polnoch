package dev.polnoch.client.body;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.Motion;
import dev.polnoch.client.enemy.HeldPlayer;
import dev.polnoch.prop.WinchBlock;

/**
 * Poses of a player's model seen from outside, on top of the game's own: a wounded player limps on the right leg and
 * holds the right side, a badly wounded one more so; an unconscious one crawls with the head down; a player who
 * helps someone up reaches down with both hands; a vault is a dive with the arms ahead, a slide goes one arm first;
 * in an enemy's hands the body moves with the enemy's animation (stage 8, {@link HeldPlayer}); at the wheel of a
 * turning winch the arms go round with it (v0.6.1).
 */
public final class BodyAnimations {
	private static final float LIMP_WOUNDED = 0.5F;
	private static final float LIMP_BADLY_WOUNDED = 0.85F;
	/** v0.6.1: ticks of one turn of the winch's wheel (its animated texture, tools/gen_textures.py). */
	private static final int CRANK_TURN = 16;

	private BodyAnimations() {
	}

	/** Lies flat at once during a vault or a slide (the game turns a body over in about half a second). */
	public static void lieFlat(AvatarRenderState render) {
		Player player = player(render);
		BodyState state = player == null ? null : ClientBody.state(player).orElse(null);

		if (state != null && !state.downed()) {
			Motion motion = motion(player, state);

			if (motion == Motion.VAULT || motion == Motion.SLIDE) {
				render.swimAmount = 1.0F;
			}
		}
	}

	public static void apply(PlayerModel model, AvatarRenderState render) {
		Minecraft minecraft = Minecraft.getInstance();
		Player player = player(render);

		if (player == null) {
			return;
		}

		BodyState state = ClientBody.state(player).orElse(null);

		if (state == null) {
			return;
		}

		Motion motion = motion(player, state);

		if (state.downed()) {
			unconscious(model, render);
		} else if (motion == Motion.VAULT) {
			vault(model);
		} else if (motion == Motion.SLIDE) {
			slide(model);
		} else if (motion == Motion.NONE && (state.stage() == HealthStage.WOUNDED || state.stage() == HealthStage.BADLY_WOUNDED)) {
			limp(model, render, state.stage() == HealthStage.WOUNDED ? LIMP_WOUNDED : LIMP_BADLY_WOUNDED);
		}

		if (!state.downed() && helping(minecraft, player)) {
			model.rightArm.xRot = -1.05F;
			model.leftArm.xRot = -1.05F;
			model.rightArm.yRot = -0.15F;
			model.leftArm.yRot = 0.15F;
			model.rightArm.zRot = 0.0F;
			model.leftArm.zRot = 0.0F;
		} else if (!state.downed() && motion == Motion.NONE && cranking(minecraft, player)) {
			crank(model, render);
		}

		// Stage 8: in an enemy's hands the body moves with its animation (grabbed, pulled out, thrown, dragged).
		HeldPlayer.apply(model, player, state, partial(render));
	}

	/** Stage 8: the whole body of a player in an enemy's hands, turned about the hips (the renderer's setupRotations). */
	public static void tilt(AvatarRenderState render, PoseStack poseStack) {
		Player player = player(render);
		BodyState state = player == null ? null : ClientBody.state(player).orElse(null);

		if (state != null) {
			HeldPlayer.tilt(player, state, partial(render), poseStack);
		}
	}

	/** The part of a tick this frame is past the last one. */
	private static float partial(AvatarRenderState render) {
		return render.ageInTicks - (float) Math.floor(render.ageInTicks);
	}

	/** The right leg hardly bends, the body tips towards it on every step, the right arm holds the side. */
	private static void limp(PlayerModel model, AvatarRenderState render, float strength) {
		float step = render.walkAnimationPos * 0.6662F;
		float speed = Math.min(1.0F, render.walkAnimationSpeed);
		model.rightLeg.xRot *= 1.0F - 0.7F * strength;
		model.leftLeg.xRot *= 1.0F + 0.25F * strength;
		float sway = Mth.sin(step) * speed * 0.14F * strength;
		model.body.zRot += sway;
		model.head.zRot += sway * 0.6F;
		model.rightArm.xRot = model.rightArm.xRot * 0.2F - 0.45F * strength;
		model.rightArm.yRot = -0.35F * strength;
		model.rightArm.zRot = 0.1F * strength;
		model.leftArm.zRot -= sway;
	}

	/** Crawling unconscious: the head hangs, the arms drag slowly. */
	private static void unconscious(PlayerModel model, AvatarRenderState render) {
		model.head.xRot = Math.min(model.head.xRot, 0.0F) * 0.4F - 0.6F;
		float drag = Mth.sin(render.walkAnimationPos * 0.35F) * Math.min(1.0F, render.walkAnimationSpeed) * 0.5F;
		model.rightArm.xRot = -2.6F + drag;
		model.leftArm.xRot = -2.2F - drag;
		model.rightLeg.xRot *= 0.4F;
		model.leftLeg.xRot *= 0.4F;
	}

	/** Over an obstacle head first: arms stretched ahead, legs together. */
	private static void vault(PlayerModel model) {
		model.rightArm.xRot = -2.9F;
		model.leftArm.xRot = -2.9F;
		model.rightArm.yRot = 0.0F;
		model.leftArm.yRot = 0.0F;
		model.rightArm.zRot = -0.18F;
		model.leftArm.zRot = 0.18F;
		model.rightLeg.xRot = 0.12F;
		model.leftLeg.xRot = -0.12F;
	}

	/** A slide: one arm ahead, the other back, the legs apart. */
	private static void slide(PlayerModel model) {
		model.rightArm.xRot = -2.7F;
		model.leftArm.xRot = 0.6F;
		model.rightArm.zRot = -0.1F;
		model.leftArm.zRot = 0.3F;
		model.rightLeg.xRot = -0.35F;
		model.leftLeg.xRot = 0.35F;
	}

	/** The player a render state belongs to, if it is one. */
	private static Player player(AvatarRenderState render) {
		Minecraft minecraft = Minecraft.getInstance();
		Entity entity = minecraft.level == null ? null : minecraft.level.getEntity(render.id);
		return entity instanceof Player player ? player : null;
	}

	/** The local player's move as the client makes it; others' as the server confirmed it. */
	private static Motion motion(Player player, BodyState state) {
		return player == Minecraft.getInstance().player ? ClientBody.get().motion() : state.motion();
	}

	/**
	 * v0.6.1: both hands on the rim of the winch's wheel, going round with it — a turn in {@value #CRANK_TURN} ticks, as
	 * the wheel's own texture turns; one arm pushes as the other pulls.
	 */
	private static void crank(PlayerModel model, AvatarRenderState render) {
		float turn = render.ageInTicks * (float) (Math.PI * 2.0 / CRANK_TURN);
		float sin = Mth.sin(turn);
		float cos = Mth.cos(turn);
		model.rightArm.xRot = -1.2F + 0.38F * sin;
		model.leftArm.xRot = -1.2F - 0.38F * sin;
		model.rightArm.yRot = -0.3F + 0.18F * cos;
		model.leftArm.yRot = 0.3F + 0.18F * cos;
		model.rightArm.zRot = 0.0F;
		model.leftArm.zRot = 0.0F;
	}

	/**
	 * v0.6.1: whether the player turns the wheel of a winch right now — they stand in front of a winch whose wheel turns
	 * (the server turns it only while somebody holds it, or while the cabin creeps by itself). Other players do not know
	 * who holds the use button, so the place tells it.
	 */
	private static boolean cranking(Minecraft minecraft, Player player) {
		BlockPos feet = player.blockPosition();

		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				BlockPos at = feet.offset(dx, 0, dz);
				BlockState block = minecraft.level.getBlockState(at);

				if (WinchBlock.wheelTurning(block)) {
					Direction front = block.getValue(WinchBlock.FACING);
					double ahead = (player.getX() - (at.getX() + 0.5)) * front.getStepX() + (player.getZ() - (at.getZ() + 0.5)) * front.getStepZ();

					if (ahead > 0.4) {
						return true;
					}
				}
			}
		}

		return false;
	}

	/** Whether the player is helping an unconscious teammate up right now. */
	private static boolean helping(Minecraft minecraft, Player player) {
		String name = player.getName().getString();

		for (Player other : minecraft.level.players()) {
			if (other == player) {
				continue;
			}

			BodyState state = ClientBody.state(other).orElse(null);

			if (state != null && state.downed() && state.revive() > 0 && name.equals(state.reviver())) {
				return true;
			}
		}

		return false;
	}
}
