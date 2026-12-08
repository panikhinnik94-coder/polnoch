package dev.polnoch.client.hud;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Points of the world on the screen, for the panels that mark the world (stage 12). The game's projection
 * ({@code GameRenderer.projectPointToScreen}) gives x and y in [-1, 1] for a point on the screen, but a point behind the
 * camera comes out mirrored, and on 26.x its depth does not tell it apart (seen in CI: the patrol route behind the camera
 * of the map editor was drawn upside down at the top of the screen). So the side of the camera a point is on is told by the
 * camera's look, and a point behind gets the depth 2, which the panels read as «behind» (x and y stay as projected:
 * {@link PingHud} turns them round to pull a mark behind to the right edge).
 */
final class HudProjection {
	/** In third person the camera stands about this far behind the eyes (in front of them, looking back, when mirrored). */
	private static final double THIRD_PERSON_DISTANCE = 4.0;
	/** A point nearer the camera's plane than this is behind it. */
	private static final double NEAR = 0.05;

	private HudProjection() {
	}

	static Vec3 project(Minecraft minecraft, Vec3 world) {
		Vec3 ndc = minecraft.gameRenderer.projectPointToScreen(world);
		Entity camera = minecraft.getCameraEntity();

		if (camera == null) {
			return ndc;
		}

		CameraType type = minecraft.options.getCameraType();
		Vec3 look = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());

		if (type.isMirrored()) {
			look = look.scale(-1.0);
		}

		Vec3 eye = camera.getEyePosition();
		Vec3 from = type.isFirstPerson() ? eye : eye.subtract(look.scale(THIRD_PERSON_DISTANCE));
		return world.subtract(from).dot(look) > NEAR ? ndc : new Vec3(ndc.x, ndc.y, 2.0);
	}
}
