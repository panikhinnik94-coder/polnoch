package dev.polnoch.client.hud;

import net.minecraft.client.Minecraft;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;

import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ui.CrtScreen;
import dev.polnoch.client.ui.UiSettings;

/**
 * Where the round's HUD stands (stage 11; v0.6.2, Issue #22: «нужно только необходимое и чтобы оно было более
 * центрично, а не бегать глазами по углам экрана в тонне текста»), for every size of the interface — from the narrowest
 * a player has (341x256 points: a 4:3 window at the interface scale of 3; 427x240 is 1280x720 at the scale of 3, 2560x1440
 * at the scale of 6 and the window of the client test) to a wide monitor:
 *
 * <pre>
 *                     ── компас ──  41:20
 *                   ▢ задача  1/2 +1
 *                    комната (тускло)
 *                  заголовок, карточки
 *
 *                      ( глаза )
 *                          +           ← дуги врагов, значок заметности
 *                        👁 ▮▮▯          и дыхание в укрытии под прицелом
 *                     подсказка
 *
 *                  субтитры, строка
 *               ♥▪▪▪  ▬▬▬▬  ◎ 82%  ⌁ ▪▪   ← тело и снаряжение над комплектом
 *               [руки][расходники][задание]
 * </pre>
 *
 * Nothing stands in the corners in play: the way at the top of the middle (the compass, the task, the room), the danger
 * and the hands at the crosshair, the body and the gear over the kit; the round's overview comes up in the middle while
 * Tab is held. The columns of the edges that stage 11 had («ЗАДАНИЕ», «ГРУППА», «ЭФИР», «СОСТОЯНИЕ», «ЗАМЕТНОСТЬ») are
 * gone; only the panels of debugging stand at the edges (the chat — the players' talk — stays where the game keeps it).
 */
public final class HudLayout {
	/** The kit (the hotbar of the round) in the middle of the bottom edge. */
	public static final int KIT_WIDTH = 186;
	public static final int KIT_HEIGHT = 20;
	/** How far from the edges of the screen the HUD keeps. */
	public static final int EDGE = 6;
	/** v0.6.2: the strip of the compass — its top and height (the marks of the team hang under it, 9 points). */
	public static final int COMPASS_TOP = 4;
	public static final int COMPASS_HEIGHT = 14;
	/** v0.6.2: the line of the body and the gear over the kit: its height. */
	public static final int STATUS_ROW = 10;
	/** The widest a thing in the middle gets: wider, a line is no longer read at a glance. */
	public static final int MIDDLE_MAX = 300;

	/** Where the middle column starts under the compass (the task and the room the player is in). */
	private static int centerTop = 32;
	/** v0.6.2: the top of the line above the kit (the action bar of the round) in the last frame; none: the stack's bottom. */
	private static int actionTop = Integer.MAX_VALUE;

	private HudLayout() {
	}

	/** How wide the compass is on a screen this wide; 0 when the player turned it off. */
	public static int compassWidth(int guiWidth) {
		if (!UiSettings.compass()) {
			return 0;
		}

		return Math.clamp(guiWidth * 30 / 100, 110, 200);
	}

	/**
	 * v0.6.2: where the way starts under the compass — the line of the task, then the room: under the strip and the marks
	 * of the team hanging from it; at the top, under the clock, when the compass is off.
	 */
	public static int wayTop(int guiWidth) {
		return compassWidth(guiWidth) > 0 ? COMPASS_TOP + COMPASS_HEIGHT + 13 : COMPASS_TOP + 12;
	}

	/** v0.6.2: the top of the line of the body and the gear over the kit. */
	public static int statusTop(int guiHeight) {
		return guiHeight - KIT_HEIGHT - 6 - STATUS_ROW;
	}

	/** v0.6.2: the bottom of what stands over that line — the line of the action bar, the subtitles over it. */
	public static int stackBottom(int guiHeight) {
		return statusTop(guiHeight) - 4;
	}

	/** v0.6.2: the top of the line of the action bar in the last frame (the subtitles go over it); none: the stack's bottom. */
	public static int actionTop(int guiHeight) {
		return Math.min(actionTop, stackBottom(guiHeight));
	}

	public static void setActionTop(int y) {
		actionTop = y;
	}

	/** The top of the left edge for the panels of debugging and of the sound: under the debug plate, when there is one. */
	public static int leftTop() {
		return ClientDebugState.isEnabled() ? 32 : 9;
	}

	/** The top of the right edge for the panels of debugging: under the compass's strip and the clock beside it. */
	public static int rightTop() {
		return COMPASS_TOP + COMPASS_HEIGHT + 4;
	}

	/** Where the middle column starts: under the compass, its marks, the line of the task and the player's room. */
	public static int centerTop() {
		return centerTop;
	}

	static void setCenterTop(int y) {
		centerTop = y;
	}

	/**
	 * How wide a thing in the middle of the screen may be: the screen less its edges, symmetrically around the middle
	 * (nothing stands at the sides in play since v0.6.2; the arguments say where the thing is, for the day something does).
	 */
	public static int centerRoom(int guiWidth, int top, int bottom) {
		return Math.max(0, guiWidth - 2 * EDGE - 12);
	}

	/** The left edge of the kit. */
	public static int kitLeft(int guiWidth) {
		return guiWidth / 2 - KIT_WIDTH / 2;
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
