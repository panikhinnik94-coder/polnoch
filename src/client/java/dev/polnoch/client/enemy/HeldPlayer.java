package dev.polnoch.client.enemy;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Quaternionf;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

import dev.polnoch.body.BodyState;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.model.Clip;
import dev.polnoch.enemy.model.EntityModels;

/**
 * A player in an enemy's hands (stage 8): their body moves with the enemy's animation, on its clock — shaken while it
 * holds them («grabbed» with its «grab»), yanked out of a hiding spot («pulled_out» with its «pull»), flung away
 * («thrown» with its «throw»), hauled along the floor («dragged» with the crawler's «drag»). The poses are
 * {@code assets/polnoch/animations/player.animation.json} ({@code tools/entity_anims.py}, {@code player_set}): its
 * «body» bone turns the whole body about the hips ({@link #tilt}), the other bones are the limbs and the head
 * ({@link #apply}: the limbs take the pose, the head adds it to where the player looks).
 */
public final class HeldPlayer {
	/** The hips, blocks above the feet: the whole body turns about them. */
	private static final float HIPS = 0.75F;
	/** How long the last holder of a thrown player is remembered, ticks. */
	private static final int REMEMBER = 30;
	private static final float FADE_IN = 0.15F;

	private static final Map<Integer, int[]> LAST_HOLDER = new HashMap<>();
	private static SetIndex index;
	private static Pose pose;

	private HeldPlayer() {
	}

	/** A pose of the player's: the clip, where it is, how strongly it shows. */
	private record Held(SetIndex.Indexed clip, float time, float weight) {
	}

	/** Limbs and head of a held player; true when there was a pose to take. */
	public static boolean apply(PlayerModel model, Player player, BodyState state, float partial) {
		Held held = held(player, state, partial);

		if (held == null) {
			return false;
		}

		sample(held);
		limb(model.rightArm, "right_arm", held.weight);
		limb(model.leftArm, "left_arm", held.weight);
		limb(model.rightLeg, "right_leg", held.weight);
		limb(model.leftLeg, "left_leg", held.weight);
		int head = index.bones.indexOf("head");

		if (head >= 0) {
			model.head.xRot += pose.rotation[head * 3] * Mth.DEG_TO_RAD * held.weight;
			model.head.yRot += pose.rotation[head * 3 + 1] * Mth.DEG_TO_RAD * held.weight;
			model.head.zRot += pose.rotation[head * 3 + 2] * Mth.DEG_TO_RAD * held.weight;
		}

		return true;
	}

	/**
	 * The whole body of a held player turned about the hips by the «body» bone: called where the renderer has turned
	 * the body to its yaw (y up, the front towards −z), before the model is flipped into its own space — so a model's
	 * turn about x or y goes the other way here.
	 */
	public static void tilt(Player player, BodyState state, float partial, PoseStack poseStack) {
		Held held = held(player, state, partial);

		if (held == null) {
			return;
		}

		sample(held);
		int body = index.bones.indexOf("body");

		if (body < 0 || (pose.mask[body] & Pose.ROTATION) == 0) {
			return;
		}

		float x = pose.rotation[body * 3] * held.weight;
		float y = pose.rotation[body * 3 + 1] * held.weight;
		float z = pose.rotation[body * 3 + 2] * held.weight;
		poseStack.translate(0.0F, HIPS, 0.0F);
		poseStack.mulPose(new Quaternionf().rotationZYX(z * Mth.DEG_TO_RAD, -y * Mth.DEG_TO_RAD, -x * Mth.DEG_TO_RAD));
		poseStack.translate(0.0F, -HIPS, 0.0F);
	}

	private static void limb(ModelPart part, String bone, float weight) {
		int i = index.bones.indexOf(bone);

		if (i < 0 || (pose.mask[i] & Pose.ROTATION) == 0) {
			return;
		}

		part.xRot = Mth.lerp(weight, part.xRot, pose.rotation[i * 3] * Mth.DEG_TO_RAD);
		part.yRot = Mth.lerp(weight, part.yRot, pose.rotation[i * 3 + 1] * Mth.DEG_TO_RAD);
		part.zRot = Mth.lerp(weight, part.zRot, pose.rotation[i * 3 + 2] * Mth.DEG_TO_RAD);
	}

	private static void sample(Held held) {
		pose.reset();
		pose.sample(held.clip, held.time);
	}

	/** What the enemy that holds the player (or has just thrown them) makes their body do now. */
	private static Held held(Player player, BodyState state, float partial) {
		if (index == null) {
			index = EnemyAnimations.index(EntityModels.get().player());
			pose = new Pose(index.size());
		}

		boolean grabbed = state != null && state.grabbed();
		int holderId;

		if (grabbed) {
			holderId = state.grabbedBy();
			LAST_HOLDER.put(player.getId(), new int[] {holderId, player.tickCount});
		} else {
			int[] last = LAST_HOLDER.get(player.getId());

			if (last == null || player.tickCount - last[1] > REMEMBER || player.tickCount < last[1]) {
				LAST_HOLDER.remove(player.getId());
				return null;
			}

			holderId = last[0];
		}

		EnemyAnimator holder = EnemyAnimations.byId(holderId).orElse(null);

		if (holder == null) {
			return null;
		}

		float seconds = holder.gestureSeconds(EnemyGesture.THROW, partial);

		if (seconds >= 0.0F) {
			return synced("thrown", seconds, holder.gestureStrike(EnemyGesture.THROW));
		}

		if (!grabbed) {
			return null;
		}

		seconds = holder.gestureSeconds(EnemyGesture.PULL, partial);

		if (seconds >= 0.0F) {
			return synced("pulled_out", seconds, holder.gestureStrike(EnemyGesture.PULL));
		}

		seconds = holder.baseSeconds(partial, "drag");

		if (seconds >= 0.0F) {
			return looping("dragged", seconds);
		}

		seconds = holder.baseSeconds(partial, "grab");
		return looping("grabbed", Math.max(0.0F, seconds));
	}

	/** A clip of the player lined up with the enemy's: the two strikes (the yank, the fling) come together. */
	private static Held synced(String name, float seconds, float holderStrike) {
		SetIndex.Indexed clip = index.pick(name);

		if (clip == null) {
			return null;
		}

		float strike = clip.clip().marker(Clip.STRIKE, clip.clip().length() * 0.4F);
		float time = holderStrike <= 0.0F ? seconds
				: seconds < holderStrike ? seconds * strike / holderStrike : strike + (seconds - holderStrike);
		return new Held(clip, Math.min(time, clip.clip().length()), fadeIn(seconds));
	}

	private static Held looping(String name, float seconds) {
		SetIndex.Indexed clip = index.pick(name);

		if (clip == null) {
			return null;
		}

		float length = Math.max(0.05F, clip.clip().length());
		return new Held(clip, seconds % length, fadeIn(seconds));
	}

	private static float fadeIn(float seconds) {
		float t = Mth.clamp(seconds / FADE_IN, 0.0F, 1.0F);
		return t * t * (3.0F - 2.0F * t);
	}
}
