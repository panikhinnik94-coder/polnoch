package dev.polnoch.client.hud;

import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ui.UiSettings;

/**
 * Where the panels of the round's HUD stand (stage 11), for every size of the interface — from the narrowest a player has
 * (427x240 points: 1280x720 at the interface scale of 3, the window of the client test) to a wide monitor:
 *
 * <pre>
 *  ┌ ЗАДАНИЕ ──────┐      ── компас ──       ┌ ● ЭФИР ┐
 *  │ этап, задачи  │     уведомления         │субтитры│
 *  ├ ГРУППА ───────┤
 *  │ товарищи      │           +  глаза, кольцо, подсказка
 *  └───────────────┘
 *  ┌ СОСТОЯНИЕ ┐   [руки][расходники][задание]   ┌ ЗАМЕТНОСТЬ ┐
 *  └───────────┘                                 └────────────┘
 * </pre>
 *
 * The left column never reaches the compass, the bottom corners never reach the kit (it is {@link #KIT_WIDTH} wide in
 * the middle): a panel that has less room cuts its texts ({@code Ui.fit}) instead of growing into its neighbour.
 */
public final class HudLayout {
	/** The kit (the hotbar of the round) in the middle of the bottom edge. */
	public static final int KIT_WIDTH = 186;
	public static final int KIT_HEIGHT = 20;
	/** The panels of the bottom corners. */
	public static final int CORNER_WIDTH = 106;
	public static final int EDGE = 6;

	/** The bottom of the left column this frame (the objective, then the team under it). */
	private static int leftBottom;

	private HudLayout() {
	}

	/** How wide the compass is on a screen this wide; 0 when the player turned it off. */
	public static int compassWidth(int guiWidth) {
		if (!UiSettings.compass()) {
			return 0;
		}

		return Math.clamp(guiWidth * 30 / 100, 110, 200);
	}

	/** The widest the left column may be: up to the compass, with a gap. */
	public static int leftWidth(int guiWidth) {
		int compass = compassWidth(guiWidth);
		int room = (guiWidth - compass) / 2 - EDGE - 6;
		return Math.clamp(room, 110, 210);
	}

	/** The top of the left column: under the debug plate, when there is one. */
	public static int leftTop() {
		return ClientDebugState.isEnabled() ? 32 : 9;
	}

	public static int leftBottom() {
		return leftBottom;
	}

	static void setLeftBottom(int y) {
		leftBottom = y;
	}

	/** The left edge of the kit. */
	public static int kitLeft(int guiWidth) {
		return guiWidth / 2 - KIT_WIDTH / 2;
	}

	/** The width the panels of the bottom corners get on this screen: they stop short of the kit. */
	public static int cornerWidth(int guiWidth) {
		return Math.clamp(kitLeft(guiWidth) - EDGE - 6, 80, CORNER_WIDTH);
	}
}
