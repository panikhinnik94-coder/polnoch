package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.atmosphere.ClientZone;
import dev.polnoch.client.fx.FxSettings;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.ui.UiSettings;
import dev.polnoch.net.ObjectiveMarksPayload;

/**
 * The soft glow round the things the current tasks want (v0.5.1, the playtest of v0.5.0: they did not stand out of the
 * clutter), as the server marks them ({@link ObjectiveMarksPayload}): a dim halo on the screen over an item to pick up
 * (warm) or an object to use (cold), when it is near — {@value #NEAR} blocks — or, through the night vision device, up
 * to {@value #NIGHT_VISION} blocks, and only in plain sight (nothing solid between the eyes and it). It fades out towards
 * the edge of its range and breathes slowly (not with «без мерцания»). How strong it is: the difficulty's
 * {@code objective_glow} («высокая» halves it) times the player's own setting ({@link UiSettings#glow}, «Интерфейс»).
 */
public final class ObjectiveGlowHud {
	public static final Identifier ID = Polnoch.id("objective_glow");
	private static final Identifier SPRITE = Polnoch.id("ui/glow");
	/** The glow shows this near, blocks… */
	public static final double NEAR = 6.0;
	/** …and this far through the night vision device. */
	public static final double NIGHT_VISION = 16.0;
	/** It fades out over the last blocks of its range. */
	private static final double FADE = 2.5;
	/** How big the halo is, blocks across. */
	private static final double SIZE = 1.6;
	private static final int WARM = 0xFFE2B0;
	private static final int COLD = 0xC8E6FF;
	private static final int DEVICE = 0xD2FFD2;

	private static volatile ObjectiveMarksPayload marks = ObjectiveMarksPayload.NONE;
	private static int shown;

	private ObjectiveGlowHud() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(ObjectiveMarksPayload.TYPE, (payload, context) -> marks = payload);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> marks = ObjectiveMarksPayload.NONE);
	}

	public static void register() {
		HudElementRegistry.addFirst(ID, HudLayout.shown(ObjectiveGlowHud::extract));
	}

	/** The marks as the server last sent them. */
	public static ObjectiveMarksPayload marks() {
		return marks;
	}

	/** How many glows the last frame drew (the client test reads it). */
	public static int shown() {
		return shown;
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		ObjectiveMarksPayload payload = marks;
		int drawn = 0;

		try {
			if (player == null || minecraft.level == null || !ClientTrialState.inRound() || !ClientZone.inside(minecraft) || payload.marks().isEmpty()) {
				return;
			}

			float strength = payload.strength() * UiSettings.glow() / 100.0F;

			if (strength <= 0.01F) {
				return;
			}

			float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
			boolean device = ClientGear.inPlay(player) && ClientGear.state(player).nightVision();
			double range = device ? NIGHT_VISION : NEAR;
			Vec3 eye = player.getEyePosition(partialTick);
			float seconds = (player.tickCount + partialTick) / 20.0F;
			double perBlock = graphics.guiHeight() / (2.0 * Math.tan(Math.toRadians(minecraft.options.fov().get()) / 2.0));

			for (ObjectiveMarksPayload.Mark mark : payload.marks()) {
				Vec3 at = mark.kind() == ObjectiveMarksPayload.ITEM ? Vec3.atBottomCenterOf(mark.pos()).add(0.0, 0.15, 0.0) : Vec3.atCenterOf(mark.pos());
				double distance = eye.distanceTo(at);

				if (distance > range || distance < 0.3) {
					continue;
				}

				BlockHitResult hit = minecraft.level.clip(new ClipContext(eye, at, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, CollisionContext.empty()));

				if (hit.getType() != HitResult.Type.MISS && !hit.getBlockPos().equals(mark.pos())) {
					continue;
				}

				Vec3 ndc = HudProjection.project(minecraft, at);

				if (ndc.z > 1.0 || Math.abs(ndc.x) > 1.1 || Math.abs(ndc.y) > 1.1) {
					continue;
				}

				int x = (int) Math.round((ndc.x + 1.0) / 2.0 * graphics.guiWidth());
				int y = (int) Math.round((1.0 - ndc.y) / 2.0 * graphics.guiHeight());
				int size = Math.clamp((int) Math.round(SIZE * perBlock / distance), 10, 96);
				float fade = (float) Math.clamp((range - distance) / FADE, 0.0, 1.0);
				float breath = FxSettings.noFlicker() ? 1.0F : 0.82F + 0.18F * Mth.sin(seconds * 2.1F + (mark.pos().getX() + mark.pos().getZ()) * 0.7F);
				float alpha = Math.clamp(strength * fade * breath * (device ? 0.75F : 0.5F), 0.0F, 1.0F);
				int rgb = device ? DEVICE : mark.kind() == ObjectiveMarksPayload.ITEM ? WARM : COLD;
				int color = Math.round(alpha * 255.0F) << 24 | rgb;
				graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SPRITE, x - size / 2, y - size / 2, size, size, color);
				drawn++;
			}
		} finally {
			shown = drawn;
		}
	}
}
