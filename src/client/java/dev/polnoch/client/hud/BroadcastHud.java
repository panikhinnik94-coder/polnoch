package dev.polnoch.client.hud;

import java.util.Locale;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.broadcast.ClientBroadcast;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.net.BroadcastPayload;
import dev.polnoch.net.OperatorPayload;

/**
 * Stage 7 on the screen:
 *
 * <ul>
 *     <li><b>«ЭФИР»</b>: a plate in the top right corner — a red dot that blinks while the show is on, the live rating
 *     of the broadcast (an arrow up or down as it moves; it flashes when it changes) and the reward multiplier the risk
 *     has earned;</li>
 *     <li><b>the operator's view</b>: a player who dropped out and watches a camera sees the picture framed like a
 *     monitor — corner marks, «REC», the camera's number and name, and the keys to switch. The corner marks are drawn
 *     under the rest of the HUD (the trial's panel and «ЭФИР» cover the top ones), the words over it.</li>
 * </ul>
 */
public final class BroadcastHud {
	public static final Identifier ID = Polnoch.id("broadcast_hud");
	public static final Identifier FRAME_ID = Polnoch.id("operator_frame");

	private static final int BACK = 0xC0101010;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int RED = 0xFFE0302A;
	private static final int UP = 0xFF7FD67F;
	private static final int DOWN = 0xFFE08A5A;
	private static final int FLASH = 0xFFFFE27A;
	private static final int FRAME = 0xC0E6E6E6;
	/** The operator's monitor: how far its corner marks are from the edges, and how long their arms are. */
	private static final int MARGIN = 12;
	private static final int ARM = 18;

	private BroadcastHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, FRAME_ID, BroadcastHud::frame);
		HudElementRegistry.addLast(ID, BroadcastHud::extract);
	}

	/** Whether the player watches a camera now (and the round's results are not up). */
	private static boolean operating(Minecraft minecraft) {
		return minecraft.player != null && ClientTrialState.inRound() && ResultsHud.results() == null && ClientBroadcast.operator().active();
	}

	/** The corner marks of the operator's monitor, under the rest of the HUD. */
	private static void frame(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!operating(Minecraft.getInstance())) {
			return;
		}

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();

		for (int[] corner : new int[][] {{MARGIN, MARGIN, 1, 1}, {width - MARGIN, MARGIN, -1, 1}, {MARGIN, height - MARGIN, 1, -1},
				{width - MARGIN, height - MARGIN, -1, -1}}) {
			int cx = corner[0];
			int cy = corner[1];
			graphics.fill(Math.min(cx, cx + corner[2] * ARM), Math.min(cy, cy + corner[3] * 2), Math.max(cx, cx + corner[2] * ARM),
					Math.max(cy, cy + corner[3] * 2), FRAME);
			graphics.fill(Math.min(cx, cx + corner[2] * 2), Math.min(cy, cy + corner[3] * ARM), Math.max(cx, cx + corner[2] * 2),
					Math.max(cy, cy + corner[3] * ARM), FRAME);
		}
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player == null || !ClientTrialState.inRound() || ResultsHud.results() != null) {
			return;
		}

		if (operating(minecraft)) {
			operator(graphics, minecraft.font, ClientBroadcast.operator());
		}

		BroadcastPayload broadcast = ClientBroadcast.broadcast();

		if (broadcast.active()) {
			plate(graphics, minecraft.font, broadcast);
		}
	}

	/** «● ЭФИР 63 ▲ ×1.4» in the top right corner. */
	private static void plate(GuiGraphicsExtractor graphics, Font font, BroadcastPayload broadcast) {
		boolean blink = System.currentTimeMillis() / 600L % 2L == 0L;
		Component label = Component.translatable("hud.polnoch.broadcast.on_air");
		String rating = Integer.toString(broadcast.rating());
		String trend = broadcast.trend() > 0 ? " ▲" : broadcast.trend() < 0 ? " ▼" : "";
		String multiplier = String.format(Locale.ROOT, "×%.1f", broadcast.multiplier());
		int width = 10 + font.width(label) + 6 + font.width(rating + trend) + 8 + font.width(multiplier) + 6;
		int height = font.lineHeight + 6;
		int x = graphics.guiWidth() - width - 4;
		int y = 4;
		graphics.fill(x, y, x + width, y + height, BACK);
		graphics.fill(x, y + height - 1, x + width, y + height, RED);

		if (blink) {
			graphics.fill(x + 4, y + 4, x + 8, y + 8, RED);
		}

		int textX = x + 11;
		int textY = y + 3;
		graphics.text(font, label, textX, textY, TEXT, true);
		textX += font.width(label) + 6;
		int ratingColor = ClientBroadcast.sinceChange() < 400L ? FLASH : broadcast.trend() > 0 ? UP : broadcast.trend() < 0 ? DOWN : TEXT;
		graphics.text(font, rating + trend, textX, textY, ratingColor, true);
		textX += font.width(rating + trend) + 8;
		graphics.text(font, multiplier, textX, textY, MUTED, true);
	}

	/** The words of the operator's monitor. */
	private static void operator(GuiGraphicsExtractor graphics, Font font, OperatorPayload operator) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();

		// At the foot of the picture (the trial's panel and «ЭФИР» take the top): «● REC», the camera, the keys.
		boolean blink = System.currentTimeMillis() / 500L % 2L == 0L;
		Component name = operator.name().isEmpty() ? Component.literal(operator.id()) : Component.translatable(operator.name());
		Component title = Component.translatable("hud.polnoch.operator.camera", operator.index(), operator.count(), name);
		Component rec = Component.translatable("hud.polnoch.operator.rec");
		Component keys = Component.translatable("hud.polnoch.operator.keys", ClientGear.moduleKey().getTranslatedKeyMessage(),
				ClientGear.nightVisionKey().getTranslatedKeyMessage(), ClientPings.key().getTranslatedKeyMessage());
		int keysY = height - MARGIN - 6 - font.lineHeight;
		int titleY = keysY - font.lineHeight - 4;
		int titleX = (width - font.width(title)) / 2;

		if (blink) {
			graphics.fill(titleX - font.width(rec) - 16, titleY + 1, titleX - font.width(rec) - 11, titleY + 6, RED);
		}

		graphics.text(font, rec, titleX - font.width(rec) - 8, titleY, RED, true);
		graphics.text(font, title, titleX, titleY, TEXT, true);
		graphics.text(font, keys, (width - font.width(keys)) / 2, keysY, MUTED, true);
	}
}
