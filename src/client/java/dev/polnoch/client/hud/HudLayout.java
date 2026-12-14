package dev.polnoch.client.hud;

import net.minecraft.client.Minecraft;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ui.CrtScreen;
import dev.polnoch.client.ui.UiSettings;

/**
 * Where the panels of the round's HUD stand (stage 11), for every size of the interface — from the narrowest a player
 * has (341x256 points: a 4:3 window at the interface scale of 3; 427x240 is 1280x720 at the scale of 3, 2560x1440 at
 * the scale of 6 and the window of the client test) to a wide monitor:
 *
 * <pre>
 *  ┌ ЗАДАНИЕ ──────┐      ── компас ──        ┌ ● ЭФИР ┐
 *  │ этап, задачи  │    комната игрока      ┌ ГРУППА ─┐
 *  └───────────────┘   заголовок, карточки  │товарищи │
 *                                           └─────────┘
 *                          +  глаза, кольцо, подсказка   субтитры
 *  ┌ СОСТОЯНИЕ ┐        строка над комплектом       ┌ ЗАМЕТНОСТЬ ┐
 *  └───────────┘   [руки][расходники][задание]      └────────────┘
 * </pre>
 *
 * Four columns at the edges: the objective at the top left, the broadcast and the team at the top right, the player's
 * state and visibility in the bottom corners (beside the kit, or above it on a narrow screen). Each panel says here
 * where it ended up this frame; what stands in the middle — the cards, the title of the round, the hints under the
 * crosshair, the line above the kit, the panels of the body and the lock pick — asks {@link #centerRoom} how wide it may
 * be at its height, so it never covers a panel of the edges. A panel that still has less room wraps its texts, then cuts
 * them ({@code Ui.fit}), rather than grow into its neighbour.
 */
public final class HudLayout {
	/** The kit (the hotbar of the round) in the middle of the bottom edge. */
	public static final int KIT_WIDTH = 186;
	public static final int KIT_HEIGHT = 20;
	/** The panels of the bottom corners. */
	public static final int CORNER_WIDTH = 106;
	public static final int EDGE = 6;
	/** The widest a panel of the top columns gets. */
	public static final int COLUMN_MAX = 210;

	/** The top left column (the objective) this frame: its bottom and its right edge; nothing there: 0 and the edge. */
	private static int leftBottom;
	private static int leftRight = EDGE;
	/** The top right column («ЭФИР», the team): its bottom and its left edge. */
	private static int rightBottom;
	private static int rightLeft = Integer.MAX_VALUE;
	/** The tops of the panels of the bottom corners in the last frame (their labels included); none: below the screen. */
	private static int cornerTop = Integer.MAX_VALUE;
	private static int rightCornerTop = Integer.MAX_VALUE;
	/** Where the middle column starts under the compass (and the room the player is in). */
	private static int centerTop = 32;

	private HudLayout() {
	}

	/** How wide the compass is on a screen this wide; 0 when the player turned it off. */
	public static int compassWidth(int guiWidth) {
		if (!UiSettings.compass()) {
			return 0;
		}

		return Math.clamp(guiWidth * 30 / 100, 110, 200);
	}

	/** The widest a panel of the top columns may be: up to the compass, with a gap. */
	public static int columnWidth(int guiWidth) {
		int compass = compassWidth(guiWidth);
		int room = (guiWidth - compass) / 2 - EDGE - 6;
		return Math.clamp(room, 110, COLUMN_MAX);
	}

	/** The top of the left column: under the debug plate, when there is one. */
	public static int leftTop() {
		return ClientDebugState.isEnabled() ? 32 : 9;
	}

	/** The top of the right column: under the plate «ЭФИР» while the broadcast is on. */
	public static int rightTop() {
		return BroadcastHud.plateShown() ? BroadcastHud.plateBottom() + 9 : 9;
	}

	/** A new frame of the top columns: empty until their panels say where they ended (the plate «ЭФИР» is in at once). */
	static void clearColumns(int guiWidth) {
		leftBottom = 0;
		leftRight = EDGE;
		rightBottom = 0;
		rightLeft = Integer.MAX_VALUE;

		if (BroadcastHud.plateShown()) {
			setRight(BroadcastHud.plateBottom(), guiWidth - EDGE - BroadcastHud.plateWidth());
		}
	}

	static void setLeft(int bottom, int right) {
		leftBottom = bottom;
		leftRight = right;
	}

	static void setRight(int bottom, int left) {
		rightBottom = Math.max(rightBottom, bottom);
		rightLeft = Math.min(rightLeft, left);
	}

	/** The bottom of the left column (0 when it is empty): the chat and the sound picture stay under it. */
	public static int leftBottom() {
		return leftBottom;
	}

	/** The bottom of the right column (0 when it is empty): the subtitles and the debug panels come under it. */
	public static int rightBottom() {
		return rightBottom;
	}

	public static int cornerTop() {
		return cornerTop;
	}

	static void setCornerTop(int y) {
		cornerTop = y;
	}

	public static int rightCornerTop() {
		return rightCornerTop;
	}

	static void setRightCornerTop(int y) {
		rightCornerTop = y;
	}

	/** Where the middle column starts: under the compass, its marks and the line of the player's room. */
	public static int centerTop() {
		return centerTop;
	}

	static void setCenterTop(int y) {
		centerTop = y;
	}

	/**
	 * How wide a thing in the middle of the screen may be between {@code top} and {@code bottom}: it stays clear of the
	 * panels of the edges that reach that height, by a gap of 6 on each side, symmetrically around the middle.
	 */
	public static int centerRoom(int guiWidth, int top, int bottom) {
		int left = EDGE;
		int right = guiWidth - EDGE;

		if (top < leftBottom + 4) {
			left = Math.max(left, leftRight);
		}

		if (top < rightBottom + 4) {
			right = Math.min(right, rightLeft);
		}

		if (bottom > cornerTop) {
			left = Math.max(left, EDGE + cornerWidth(guiWidth));
		}

		if (bottom > rightCornerTop) {
			right = Math.min(right, guiWidth - EDGE - cornerWidth(guiWidth));
		}

		int half = Math.min(guiWidth / 2 - left, right - guiWidth / 2) - 6;
		return Math.max(0, half * 2);
	}

	/** The left edge of the kit. */
	public static int kitLeft(int guiWidth) {
		return guiWidth / 2 - KIT_WIDTH / 2;
	}

	/**
	 * Whether the panels of the bottom corners stand beside the kit (a screen wide enough), or above it, one on each
	 * side: on a narrow screen (a 4:3 window: 341 points) the kit takes the whole middle of the bottom edge.
	 */
	public static boolean cornersBesideKit(int guiWidth) {
		return kitLeft(guiWidth) - EDGE - 6 >= 90;
	}

	/** The width the panels of the bottom corners get on this screen: they stop short of the kit, or of each other. */
	public static int cornerWidth(int guiWidth) {
		if (cornersBesideKit(guiWidth)) {
			return Math.min(kitLeft(guiWidth) - EDGE - 6, CORNER_WIDTH);
		}

		return Math.clamp(guiWidth / 2 - EDGE - 6, 80, CORNER_WIDTH);
	}

	/** The bottom of the panels of the bottom corners. */
	public static int cornerBottom(int guiWidth, int guiHeight) {
		return cornersBesideKit(guiWidth) ? guiHeight - EDGE : guiHeight - KIT_HEIGHT - EDGE - 6;
	}

	/** Whether a screen of the control room is open over the game: the HUD steps aside, the glass shows the world only. */
	public static boolean covered() {
		return Minecraft.getInstance().gui.screen() instanceof CrtScreen;
	}

	/** A panel of the HUD that is not drawn while a screen of the control room is open ({@link #covered()}). */
	public static HudElement shown(HudElement element) {
		return (graphics, deltaTracker) -> {
			if (!covered()) {
				element.extractRenderState(graphics, deltaTracker);
			}
		};
	}
}
