package dev.polnoch.client.hud;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.interaction.ClientInteraction;
import dev.polnoch.net.InteractionHudPayload;

/**
 * Under the crosshair: the hint for what the player aims at, and while a hold runs, a ring around the crosshair that
 * fills up and the name of what is being done. A notice (an interrupted hold) shows below in red.
 */
public final class InteractionHud {
	public static final Identifier ID = Polnoch.id("interaction_hud");

	private static final int SEGMENTS = 48;
	private static final float RADIUS = 11.0F;
	private static final int RING_BACK = 0x90000000;
	private static final int RING_FILL = 0xFFF2C94C;
	private static final int HINT = 0xFFE6E6E6;
	private static final int LABEL = 0xFFF2C94C;
	private static final int MESSAGE = 0xFFFF6B5E;

	private InteractionHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, ID, InteractionHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		// The lock pick's game takes the place under the crosshair, and its keys mean other things there.
		if (minecraft.player == null || ClientGear.lockpick().active()) {
			return;
		}

		InteractionHudPayload hud = ClientInteraction.hud();
		Font font = minecraft.font;
		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() / 2;
		int textY = cy + 16;
		float elapsed = ClientInteraction.elapsed(deltaTracker.getGameTimeDeltaPartialTick(false));
		boolean ring = ClientInteraction.holding() && elapsed >= hud.tapTicks();

		if (ring) {
			float fraction = Math.clamp(elapsed / Math.max(1, hud.duration()), 0.0F, 1.0F);
			ring(graphics, cx, cy, fraction);
			graphics.centeredText(font, hud.label(), cx, textY, LABEL);
			textY += font.lineHeight + 3;
		} else if (!isEmpty(hud.hint())) {
			graphics.centeredText(font, hud.hint(), cx, textY, HINT);
			textY += font.lineHeight + 3;
		}

		if (!isEmpty(hud.message())) {
			graphics.centeredText(font, hud.message(), cx, textY, MESSAGE);
		}
	}

	/** A ring of short dashes around the crosshair; the first {@code fraction} of them lit, clockwise from the top. */
	static void ring(GuiGraphicsExtractor graphics, int cx, int cy, float fraction) {
		Matrix3x2fStack pose = graphics.pose();
		int lit = Math.round(fraction * SEGMENTS);

		for (int i = 0; i < SEGMENTS; i++) {
			pose.pushMatrix();
			pose.translate(cx, cy);
			pose.rotate((float) (2 * Math.PI * i / SEGMENTS));
			int top = Math.round(-RADIUS) - 2;
			graphics.fill(-1, top, 1, top + 4, i < lit ? RING_FILL : RING_BACK);
			pose.popMatrix();
		}
	}

	static boolean isEmpty(Component component) {
		return component.getString().isEmpty();
	}
}
