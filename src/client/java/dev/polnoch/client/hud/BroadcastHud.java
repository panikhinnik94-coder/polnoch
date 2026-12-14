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
import dev.polnoch.client.ui.Ui;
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

	private static final int TEXT = Ui.INK;
	private static final int MUTED = Ui.DIM;
	private static final int RED = Ui.RED;
	private static final int UP = Ui.GREEN;
	private static final int DOWN = Ui.ORANGE;
	private static final int FLASH = Ui.GOLD;
	private static final int FRAME = 0xC0D2EBD6;
	/** The plate keeps this far from the right edge. */
	private static final int HEDGE = 6;
	/** The operator's monitor: how far its corner marks are from the edges, and how long their arms are. */
	private static final int MARGIN = 12;
	private static final int ARM = 18;

	private BroadcastHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, FRAME_ID, HudLayout.shown(BroadcastHud::frame));
		HudElementRegistry.addLast(ID, HudLayout.shown(BroadcastHud::extract));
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

	/** Whether the plate «ЭФИР» is on the screen now (the top of the right column, over the team: {@link HudLayout}). */
	public static boolean plateShown() {
		return Minecraft.getInstance().player != null && ClientTrialState.inRound() && ResultsHud.results() == null
				&& ClientBroadcast.broadcast().active();
	}

	/** How wide the plate «ЭФИР» is now. */
	public static int plateWidth() {
		BroadcastPayload broadcast = ClientBroadcast.broadcast();
		return 12 + Ui.width(Component.translatable("hud.polnoch.broadcast.on_air")) + 6 + Ui.width(rating(broadcast) + trend(broadcast)) + 6
				+ Ui.width(multiplier(broadcast)) + 6;
	}

	private static String rating(BroadcastPayload broadcast) {
		return Integer.toString(broadcast.rating());
	}

	private static String trend(BroadcastPayload broadcast) {
		return broadcast.trend() > 0 ? " ▲" : broadcast.trend() < 0 ? " ▼" : "";
	}

	private static String multiplier(BroadcastPayload broadcast) {
		return String.format(Locale.ROOT, "×%.1f", broadcast.multiplier());
	}

	/** «● ЭФИР 63 ▲ ×1.4» in the top right corner: a lamp of the studio, the rating, its trend, the reward multiplier. */
	private static void plate(GuiGraphicsExtractor graphics, Font font, BroadcastPayload broadcast) {
		boolean blink = Ui.blink(600);
		Component label = Component.translatable("hud.polnoch.broadcast.on_air");
		String rating = rating(broadcast);
		String trend = trend(broadcast);
		String multiplier = multiplier(broadcast);
		int width = plateWidth();
		int height = 15;
		int x = graphics.guiWidth() - width - HEDGE;
		int y = 4;
		Ui.panel(graphics, x, y, width, height, Ui.GLASS, RED);
		graphics.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, Ui.withAlpha(RED, 0.6F));
		// The lamp of «on air».
		graphics.fill(x + 4, y + 5, x + 9, y + 10, blink ? RED : Ui.RED_DIM);
		int textX = x + 12;
		int textY = y + 4;
		Ui.text(graphics, label, textX, textY, blink ? Ui.INK : Ui.DIM);
		textX += Ui.width(label) + 6;
		int ratingColor = ClientBroadcast.sinceChange() < 400L ? FLASH : broadcast.trend() > 0 ? UP : broadcast.trend() < 0 ? DOWN : TEXT;
		Ui.text(graphics, rating + trend, textX, textY, ratingColor);
		textX += Ui.width(rating + trend) + 6;
		Ui.text(graphics, multiplier, textX, textY, MUTED);
	}

	/** The bottom of the plate «ЭФИР» (the team and the subtitles come under it); 4 when there is none. */
	public static int plateBottom() {
		return plateShown() ? 19 : 4;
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
		int keysY = height - MARGIN - 6 - Ui.LINE;
		int titleY = keysY - Ui.LINE - 4;
		int titleX = (width - Ui.width(title)) / 2;

		if (blink) {
			graphics.fill(titleX - Ui.width(rec) - 16, titleY + 1, titleX - Ui.width(rec) - 11, titleY + 6, RED);
		}

		Ui.text(graphics, rec, titleX - Ui.width(rec) - 8, titleY, RED);
		Ui.text(graphics, title, titleX, titleY, TEXT);
		Ui.hint(graphics, keys, width / 2, keysY, MUTED);
	}
}
