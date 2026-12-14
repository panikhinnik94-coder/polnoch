package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.client.gear.ClientGear;

/**
 * The game's own HUD in a round (stage 11). While the player is in play, the hearts, the armour, the food, the bar of
 * experience (and the locator bar in its place), the level, the effect icons and the name of the held item belong to
 * nothing the trial has — the control room shows health, stamina, the device and the module ({@link StatusHud}) and
 * draws the hotbar itself ({@link KitHud}). The chat stays, lifted over the panels of the bottom left corner and shown
 * between them and the objective: the lines that have no room there wait in the opened chat. Outside a round, and for a
 * player who watches, the game draws them as always. Under a screen of the control room none of them is drawn: its
 * glass shows the world only.
 */
public final class VanillaHud {
	private VanillaHud() {
	}

	public static void register() {
		hideInPlay(VanillaHudElements.HEALTH_BAR);
		hideInPlay(VanillaHudElements.ARMOR_BAR);
		hideInPlay(VanillaHudElements.FOOD_BAR);
		hideInPlay(VanillaHudElements.INFO_BAR);
		hideInPlay(VanillaHudElements.INFO_BAR_FOREGROUND);
		hideInPlay(VanillaHudElements.EXPERIENCE_LEVEL);
		hideInPlay(VanillaHudElements.MOB_EFFECTS);
		hideInPlay(VanillaHudElements.HELD_ITEM_TOOLTIP);
		hideInPlay(VanillaHudElements.AIR_BAR);
		HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, original -> HudLayout.shown(original));
		// The chat stays (the briefing and the lines of the broadcast come there), but over the panel «СОСТОЯНИЕ», not on it.
		HudElementRegistry.replaceElement(VanillaHudElements.CHAT, original -> (graphics, deltaTracker) -> chat(original, graphics, deltaTracker));
		HudElementRegistry.replaceElement(VanillaHudElements.HOTBAR, original -> (graphics, deltaTracker) -> {
			if (HudLayout.covered()) {
				return;
			}

			if (inPlay()) {
				KitHud.extract(graphics, deltaTracker);
			} else {
				original.extractRenderState(graphics, deltaTracker);
			}
		});
	}

	private static void hideInPlay(Identifier element) {
		HudElementRegistry.replaceElement(element, original -> (graphics, deltaTracker) -> draw(original, graphics, deltaTracker));
	}

	private static void draw(HudElement original, GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!inPlay() && !HudLayout.covered()) {
			original.extractRenderState(graphics, deltaTracker);
		}
	}

	/**
	 * The chat in play: its bottom line over «СОСТОЯНИЕ», and only the lines that fit under «ЗАДАНИЕ» (a line of the
	 * chat is 9 points high). The opened chat shows them all.
	 */
	private static void chat(HudElement original, GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (HudLayout.covered()) {
			return;
		}

		int lift = inPlay() ? Math.max(0, graphics.guiHeight() - 40 - (HudLayout.cornerTop() - 4)) : 0;

		if (lift == 0) {
			original.extractRenderState(graphics, deltaTracker);
			return;
		}

		int bottom = graphics.guiHeight() - 40 - lift;
		boolean open = Minecraft.getInstance().gui.screen() instanceof ChatScreen;
		int lines = open ? Integer.MAX_VALUE : (bottom - (HudLayout.leftBottom() + 4)) / 9;

		if (lines <= 0) {
			return;
		}

		if (!open) {
			graphics.enableScissor(0, bottom - lines * 9, graphics.guiWidth(), bottom + 2);
		}

		graphics.pose().pushMatrix();
		graphics.pose().translate(0.0F, -lift);
		original.extractRenderState(graphics, deltaTracker);
		graphics.pose().popMatrix();

		if (!open) {
			graphics.disableScissor();
		}
	}

	/** In play in a round, on their feet or down (not watching): the control room's HUD replaces the game's. */
	public static boolean inPlay() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && !player.isSpectator() && ClientGear.inPlay(player);
	}
}
