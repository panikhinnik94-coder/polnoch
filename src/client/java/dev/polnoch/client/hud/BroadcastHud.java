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
 *     <li><b>«ЭФИР»</b>: the live rating of the broadcast and the reward multiplier the risk has earned — since v0.6.2
 *     (Issue #22: nothing in the corners in play) a line of the overview ({@link TrialHud}, held Tab), no plate in the
 *     top right corner;</li>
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
	private static final int FRAME = 0xC0D2EBD6;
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
	}

	/** The rating of the broadcast and where it goes: «54 ▲» (a line of the overview since v0.6.2). */
	static String rating(BroadcastPayload broadcast) {
		String trend = broadcast.trend() > 0 ? " ▲" : broadcast.trend() < 0 ? " ▼" : "";
		return broadcast.rating() + trend;
	}

	/** The multiplier of the rewards the risk has earned: «×1.4». */
	static String multiplier(BroadcastPayload broadcast) {
		return String.format(Locale.ROOT, "×%.1f", broadcast.multiplier());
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
