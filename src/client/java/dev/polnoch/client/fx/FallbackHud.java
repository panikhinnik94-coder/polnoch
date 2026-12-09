package dev.polnoch.client.fx;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.atmosphere.ClientZone;

/**
 * The fallback of the post effects (stage 9): when they cannot run (a shader pack of Iris, a chain that failed to load,
 * the simple effects chosen in the settings), the HUD draws what it can of them with flat overlays — the dark red edges
 * of a chase, the tunnel of a held breath, the flash of a blow or a grab, the sick tint of the clouding. The device, the
 * hiding spots and the vignette draw their own overlays as before stage 9 ({@code GearHud}, {@code StealthHud},
 * {@code ClientAtmosphere}).
 */
public final class FallbackHud {
	public static final Identifier ID = Polnoch.id("effects_fallback");
	private static final int STRIPS = 12;

	private FallbackHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, ID, FallbackHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || !ScreenEffects.fallback() || ScreenEffects.disabled() || !ClientZone.inside(minecraft)) {
			return;
		}

		float[] senses = ScreenEffects.senses();
		float strength = FxSettings.strength();
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();

		// The clouding: a sick tint that breathes.
		float clouded = Clouding.level() * (0.25F + 0.75F * strength);

		if (clouded > 0.01F) {
			float breath = 0.5F + 0.5F * Mth.sin(player.tickCount * 0.11F);
			int alpha = Math.round((0x30 + 0x20 * breath) * clouded);
			graphics.fill(0, 0, width, height, alpha << 24 | 0x6E7A1E);
		}

		// The chase: dark red edges.
		edges(graphics, width, height, senses[1], 0x5A0806, 0xB0);
		// The breath held: dark edges closing in.
		edges(graphics, width, height, senses[2], 0x000000, 0xE0);

		// A blow, a grab: a flash.
		float flash = senses[4] * strength * (FxSettings.noFlicker() ? 0.3F : 1.0F);

		if (flash > 0.01F) {
			graphics.fill(0, 0, width, height, Math.round(0x90 * flash) << 24 | 0xB01010);
		}
	}

	/** Edges of a colour, as wide as {@code amount} (0..1) of the half screen, as dark as {@code alpha} at the border. */
	private static void edges(GuiGraphicsExtractor graphics, int width, int height, float amount, int rgb, int alpha) {
		if (amount <= 0.01F) {
			return;
		}

		int band = Math.round(Math.min(width, height) * 0.45F * amount);

		for (int i = 0; i < STRIPS; i++) {
			float share = 1.0F - i / (float) STRIPS;
			int color = Math.round(alpha * amount * share * share) << 24 | rgb;
			int from = band * i / STRIPS;
			int to = band * (i + 1) / STRIPS;
			graphics.fill(from, 0, to, height, color);
			graphics.fill(width - to, 0, width - from, height, color);
			graphics.fill(to, from, width - to, to, color);
			graphics.fill(to, height - to, width - to, height - from, color);
		}
	}
}
