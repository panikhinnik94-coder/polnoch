package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
 * draws the hotbar itself ({@link KitHud}). Outside a round, and for a player who watches, the game draws them as
 * always.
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
		HudElementRegistry.replaceElement(VanillaHudElements.HOTBAR, original -> (graphics, deltaTracker) -> {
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
		if (!inPlay()) {
			original.extractRenderState(graphics, deltaTracker);
		}
	}

	/** In play in a round, on their feet or down (not watching): the control room's HUD replaces the game's. */
	public static boolean inPlay() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && !player.isSpectator() && ClientGear.inPlay(player);
	}
}
