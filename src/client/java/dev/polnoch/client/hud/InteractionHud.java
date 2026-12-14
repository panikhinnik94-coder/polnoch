package dev.polnoch.client.hud;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.interaction.ClientInteraction;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.InteractionHudPayload;

/**
 * Under the crosshair (stage 2; the control room's look since stage 11): the hint for what the player aims at — a key in
 * a frame and the action («[ПКМ] открыть») — and, while a hold runs, the ring around the crosshair: thirty-two segments
 * of a dial lighting clockwise from the top, with the name of what is being done under it. A notice (an interrupted
 * hold) shows below in red.
 */
public final class InteractionHud {
	public static final Identifier ID = Polnoch.id("interaction_hud");

	private static final int SEGMENTS = 32;
	private static final float RADIUS = 12.0F;

	private InteractionHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, ID, HudLayout.shown(InteractionHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		// The lock pick's game takes the place under the crosshair, and its keys mean other things there.
		if (minecraft.player == null || ClientGear.lockpick().active()) {
			return;
		}

		InteractionHudPayload hud = ClientInteraction.hud();
		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() / 2;
		int textY = cy + 18;
		float elapsed = ClientInteraction.elapsed(deltaTracker.getGameTimeDeltaPartialTick(false));
		boolean ring = ClientInteraction.holding() && elapsed >= hud.tapTicks();

		int width = hintWidth(graphics.guiWidth(), graphics.guiHeight());

		if (ring) {
			float fraction = Math.clamp(elapsed / Math.max(1, hud.duration()), 0.0F, 1.0F);
			ring(graphics, cx, cy, fraction, Ui.AMBER);
			textY += Ui.hint(graphics, hud.label(), cx, textY, Ui.AMBER, width, 2) * Ui.LINE + 3;
		} else if (!isEmpty(hud.hint())) {
			textY += Ui.hint(graphics, hud.hint(), cx, textY, Ui.INK, width, 2) * Ui.LINE + 3;
		}

		if (!isEmpty(hud.message())) {
			Ui.hint(graphics, hud.message(), cx, textY, Ui.RED, width, 2);
		}
	}

	/**
	 * How wide the hint under the crosshair may be: up to 300 points, clear of the panels of the edges at its height
	 * ({@link HudLayout#centerRoom}). The panels of the body measure their place under it with the same width.
	 */
	public static int hintWidth(int guiWidth, int guiHeight) {
		int top = guiHeight / 2 + 16;
		return Math.min(300, Math.max(120, HudLayout.centerRoom(guiWidth, top, top + 2 * Ui.LINE + 4)));
	}

	/**
	 * A dial around the crosshair: thirty-two short segments, the first {@code fraction} of them lit clockwise from the
	 * top, a brighter segment at the head of the lit arc.
	 */
	static void ring(GuiGraphicsExtractor graphics, int cx, int cy, float fraction, int color) {
		Matrix3x2fStack pose = graphics.pose();
		int lit = Math.round(fraction * SEGMENTS);
		int off = Ui.withAlpha(0xFF000000, 0.55F);

		for (int i = 0; i < SEGMENTS; i++) {
			pose.pushMatrix();
			pose.translate(cx, cy);
			pose.rotate((float) (2 * Math.PI * i / SEGMENTS));
			int top = Math.round(-RADIUS) - 2;
			boolean on = i < lit;
			int length = i % 4 == 0 ? 5 : 3;
			graphics.fill(-1, top - 1, 1, top + length, on ? 0xC0000000 : off);
			graphics.fill(0, top, 1, top + length - 1, on ? (i == lit - 1 ? 0xFFFFF1C4 : color) : Ui.withAlpha(color, 0.25F));
			pose.popMatrix();
		}
	}

	static void ring(GuiGraphicsExtractor graphics, int cx, int cy, float fraction) {
		ring(graphics, cx, cy, fraction, Ui.AMBER);
	}

	static boolean isEmpty(Component component) {
		return component.getString().isEmpty();
	}
}
