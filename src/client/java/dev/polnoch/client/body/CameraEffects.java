package dev.polnoch.client.body;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;

import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.client.fx.Shake;

/**
 * How the body moves the first-person camera: a limp dips and rolls the view on every step of the bad leg (twice as
 * much when badly wounded), a vault pitches it over the obstacle, a slide leans it, crawling sways it, and an
 * unconscious player's view lies tilted and swims slowly. Stage 9: a blow or a grab shakes it ({@link Shake}).
 */
public final class CameraEffects {
	private CameraEffects() {
	}

	public static void apply(CameraRenderState camera, PoseStack poseStack) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (!camera.isFirstPerson || player == null || minecraft.getCameraEntity() != player) {
			return;
		}

		BodyState state = ClientBody.state(player).orElse(null);

		if (state == null) {
			return;
		}

		float partialTick = camera.cameraEntityPartialTicks;
		float time = player.tickCount + partialTick;
		float walk = player.walkAnimation.position(partialTick);
		float speed = Math.min(1.0F, player.walkAnimation.speed(partialTick));
		float roll = 0.0F;
		float pitch = 0.0F;

		if (state.downed()) {
			roll += 14.0F + 2.0F * Mth.sin(time * 0.05F);
			pitch += 5.0F + 1.5F * Mth.sin(time * 0.07F);
		} else {
			float progress = ClientBody.get().moveProgress(partialTick);

			switch (ClientBody.get().motion()) {
				case VAULT -> {
					float arc = Mth.sin(progress * Mth.PI);
					pitch += 16.0F * arc;
					roll += 4.0F * arc;
				}
				case SLIDE -> {
					float lean = Mth.sin(Math.min(1.0F, progress * 4.0F) * Mth.HALF_PI) * (1.0F - progress);
					roll += 9.0F * lean;
					pitch -= 4.0F * lean;
				}
				case PRONE -> roll += 2.0F * Mth.sin(walk * 0.5F) * speed;
				case NONE -> {
				}
			}

			if (state.stage() == HealthStage.WOUNDED || state.stage() == HealthStage.BADLY_WOUNDED) {
				float strength = state.stage() == HealthStage.WOUNDED ? 1.0F : 2.0F;
				float step = Mth.sin(walk * 0.6662F);
				roll += strength * 1.4F * step * speed;
				pitch += strength * 0.9F * Math.max(0.0F, step) * speed;
			}
		}

		// Stage 9: a blow or a grab shakes the camera (not with «без тряски»).
		float[] shake = Shake.offsets(player.tickCount, partialTick, time);
		roll += shake[0];
		pitch += shake[1];

		if (shake[2] != 0.0F) {
			poseStack.rotateDegrees(Axis.YP, shake[2]);
		}

		if (roll != 0.0F) {
			poseStack.rotateDegrees(Axis.ZP, roll);
		}

		if (pitch != 0.0F) {
			poseStack.rotateDegrees(Axis.XP, pitch);
		}
	}
}
