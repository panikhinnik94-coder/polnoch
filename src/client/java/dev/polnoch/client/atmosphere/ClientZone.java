package dev.polnoch.client.atmosphere;

import org.joml.Vector3f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.client.renderer.state.level.SkyRenderState;
import net.minecraft.util.Mth;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.client.ClientTrialState;
import dev.polnoch.net.AtmospherePayload;
import dev.polnoch.trial.Atmosphere;
import dev.polnoch.trial.instance.InstancePool;

/**
 * The zone the player is in (stage 9): the atmosphere of the trial as the server sent it ({@link AtmospherePayload}),
 * and what it does to the game's own picture while the player is inside the pavilion —
 *
 * <ul>
 * <li><b>the brightness slider does not help</b>: the lightmap's brightness (the option «Яркость», gamma) is held at
 *     the darkest, whatever the player set;</li>
 * <li><b>the lamps' light and the deepest dark</b> take the colours of the zone (the lightmap's block light tint and
 *     ambient colour);</li>
 * <li><b>the fog</b> of the zone closes in at its distance, in its colour; <b>the sky</b> (the void beyond the map)
 *     takes its colour.</li>
 * </ul>
 *
 * The rest of the look — the darkness curve, the grade — is the post effect {@code polnoch:world}
 * ({@code client.fx.ScreenEffects}).
 */
public final class ClientZone {
	private static final AtmospherePayload DEFAULT = AtmospherePayload.of(Atmosphere.DEFAULT);

	/** v0.6.1: how long the lamps take to turn to the colour of the next department, milliseconds. */
	static final long BLEND_MILLIS = 1500L;

	private static volatile AtmospherePayload atmosphere = DEFAULT;
	private static volatile boolean received;
	private static boolean released;
	/** v0.6.1: the colour of the lamps the blend starts from (−1: none, the new one shows at once) and when it started. */
	private static volatile int blendFrom = -1;
	private static volatile long blendStart;

	private ClientZone() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(AtmospherePayload.TYPE, (payload, context) -> {
			AtmospherePayload before = atmosphere;
			// v0.6.1: the same zone with the lamps of another department — the colour goes over smoothly, from where
			// the blend is now; anything else (a new round, a new zone) shows at once.
			boolean department = received && before.lightTint() >= 0 && payload.lightTint() >= 0 && payload.lightTint() != before.lightTint()
					&& payload.withDepartment(before.lightTint(), before.sounds()).equals(before);
			blendFrom = department ? lightTintNow(before) : -1;
			blendStart = millis();
			atmosphere = payload;
			received = true;
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			atmosphere = DEFAULT;
			received = false;
		});
	}

	/** The atmosphere of the zone (the default one until the server sent its own). */
	public static AtmospherePayload atmosphere() {
		return atmosphere;
	}

	/** Whether the server has sent the atmosphere of a round since the player joined. */
	public static boolean received() {
		return received;
	}

	/** Inside a pavilion of a round: the zone's look applies. */
	public static boolean inside(Minecraft minecraft) {
		return !released && minecraft.level != null && minecraft.player != null && ClientTrialState.inRound()
				&& InstancePool.isInstance(minecraft.level.dimension());
	}

	/**
	 * The client test looks at the same place with the zone's look on and off ("before" and "after"): released, the
	 * game draws the pavilion as it would without stage 9.
	 */
	public static void release(boolean value) {
		released = value;
	}

	public static boolean released() {
		return released;
	}

	// --- The game's picture ------------------------------------------------------------------------------

	/** The lightmap of this frame: the brightness held at the darkest, the zone's colours of light and dark. */
	public static void lightmap(LightmapRenderState state) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!inside(minecraft)) {
			return;
		}

		AtmospherePayload zone = atmosphere;
		state.brightness = 0.0F;

		if (zone.lightTint() >= 0) {
			state.blockLightTint = color(lightTintNow(zone));
		}

		if (zone.ambient() >= 0) {
			state.ambientColor = color(zone.ambient());
		}

		state.needsUpdate = true;
	}

	/** The fog of this frame: no farther than the zone's, in its colour (a nearer fog — under water, blind — stays). */
	public static void fog(FogData fog) {
		Minecraft minecraft = Minecraft.getInstance();

		if (fog == null || !inside(minecraft)) {
			return;
		}

		AtmospherePayload zone = atmosphere;
		fog.environmentalStart = Math.min(fog.environmentalStart, zone.fogStart());
		fog.environmentalEnd = Math.min(fog.environmentalEnd, zone.fogEnd());
		fog.skyEnd = Math.min(fog.skyEnd, zone.fogEnd());
		fog.cloudEnd = Math.min(fog.cloudEnd, zone.fogEnd());

		if (fog.color != null) {
			int rgb = zone.fogColor();
			fog.color.set((rgb >> 16 & 0xFF) / 255.0F, (rgb >> 8 & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F, 1.0F);
		}
	}

	/** The sky of this frame: the zone's colour. */
	public static void sky(SkyRenderState sky) {
		Minecraft minecraft = Minecraft.getInstance();

		if (sky == null || !inside(minecraft) || atmosphere.skyColor() < 0) {
			return;
		}

		sky.skyColor = color(atmosphere.skyColor());
	}

	/** The colour of the lamps this moment: the zone's, or on its way there from the last department's. */
	static int lightTintNow(AtmospherePayload zone) {
		int from = blendFrom;

		if (from < 0 || zone.lightTint() < 0) {
			return zone.lightTint();
		}

		float t = Mth.clamp((millis() - blendStart) / (float) BLEND_MILLIS, 0.0F, 1.0F);
		return t >= 1.0F ? zone.lightTint() : lerp(t, from, zone.lightTint());
	}

	/** A colour between two, channel by channel. */
	static int lerp(float t, int from, int to) {
		int red = Math.round(Mth.lerp(t, from >> 16 & 0xFF, to >> 16 & 0xFF));
		int green = Math.round(Mth.lerp(t, from >> 8 & 0xFF, to >> 8 & 0xFF));
		int blue = Math.round(Mth.lerp(t, from & 0xFF, to & 0xFF));
		return red << 16 | green << 8 | blue;
	}

	private static long millis() {
		return System.nanoTime() / 1_000_000L;
	}

	private static Vector3f color(int rgb) {
		return new Vector3f((rgb >> 16 & 0xFF) / 255.0F, (rgb >> 8 & 0xFF) / 255.0F, (rgb & 0xFF) / 255.0F);
	}
}
