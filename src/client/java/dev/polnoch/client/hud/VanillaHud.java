package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.gear.ClientGear;

/**
 * The game's own HUD in a round (stage 11). While the player is in play, the hearts, the armour, the food, the bar of
 * experience (and the locator bar in its place), the level, the effect icons and the name of the held item belong to
 * nothing the trial has — the line over the kit shows health, stamina, the device and the module ({@link StatusHud}) and
 * the control room draws the hotbar itself ({@link KitHud}). Since v0.6.2 (Issue #22) the chat in play is the players'
 * talk only — what the broadcast says is in the subtitles, what is read is over the kit, what the round tells is a card
 * under the compass ({@code Notices}) — and stays where the game keeps it, over the line of the body and the gear. The
 * list of the players (Tab) is the round's overview in a round ({@link TrialHud}). Outside a round, and for a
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
		// v0.6.2: in a round the key of the player list holds up the round's overview instead.
		HudElementRegistry.replaceElement(VanillaHudElements.PLAYER_LIST, original -> (graphics, deltaTracker) -> {
			if (!ClientTrialState.hud().active() && !HudLayout.covered()) {
				original.extractRenderState(graphics, deltaTracker);
			}
		});
		// The chat stays — the players' talk (v0.6.2: what the round says comes to the middle, Notices).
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

	/** The chat: where the game keeps it — over the line of the body and the gear in play (v0.6.2: nothing to dodge there). */
	private static void chat(HudElement original, GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!HudLayout.covered()) {
			original.extractRenderState(graphics, deltaTracker);
		}
	}

	/** In play in a round, on their feet or down (not watching): the control room's HUD replaces the game's. */
	public static boolean inPlay() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player != null && !player.isSpectator() && ClientGear.inPlay(player);
	}
}
