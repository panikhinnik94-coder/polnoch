package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.fx.ScreenEffects;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.StealthState;

/**
 * Stealth on the screen:
 *
 * <ul>
 *     <li><b>The eye</b> above the stamina bar: how visible the player is (the eye opens wider and the bar fills and
 *     turns from grey to yellow to red) and, for a moment after each of their noises, sound waves as wide as the
 *     noise was loud;</li>
 *     <li><b>the view from a hiding spot</b>: in a locker the world shows only through its louvres, in a crate between
 *     its boards, under a bed below its edge; the view closes like a door when the player gets in;</li>
 *     <li><b>breath</b>: while hidden, a bar of the breath left and whether it is held;</li>
 *     <li><b>the heartbeat</b>: red edges pulse with each beat when an enemy is near — strongly in a hiding spot, faintly
 *     in the open (stage 6).</li>
 * </ul>
 */
public final class StealthHud {
	public static final Identifier ID = Polnoch.id("stealth_hud");
	public static final Identifier VIEW_ID = Polnoch.id("hiding_view");

	private static final int BAR_WIDTH = 60;
	private static final int BACK = 0xC0101010;
	private static final int BORDER = 0xFF3A3A3A;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int BREATH = 0xFF7FB8E6;
	private static final int BREATH_HELD = 0xFFBFE3FF;
	private static final int BREATHLESS = 0xFFB3261E;
	private static final int DARK = 0xFF050505;

	private StealthHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, VIEW_ID, StealthHud::view);
		HudElementRegistry.addLast(ID, StealthHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || !ClientTrialState.inRound() || ClientBody.state(player).isEmpty() || player.isSpectator()) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		StealthState state = ClientStealth.state(player);
		HidingKind hiding = ClientStealth.hiding(player);
		eye(graphics, minecraft, state, partialTick);

		if (hiding.hidden()) {
			breath(graphics, minecraft, state, hiding);
		}
	}

	/** The eye and the visibility bar, right-aligned above the stamina bar; sound waves after a noise. */
	private static void eye(GuiGraphicsExtractor graphics, Minecraft minecraft, StealthState state, float partialTick) {
		int right = graphics.guiWidth() / 2 + 91;
		int top = graphics.guiHeight() - 39 - 9;
		int barLeft = right - BAR_WIDTH;
		int value = Math.clamp(state.visibility(), 0, 100);
		int color = visibilityColor(value);

		// The bar.
		graphics.fill(barLeft - 1, top + 1, right + 1, top + 6, BORDER);
		graphics.fill(barLeft, top + 2, right, top + 5, BACK);
		int filled = Math.round(BAR_WIDTH * value / 100.0F);

		if (filled > 0) {
			graphics.fill(barLeft, top + 2, barLeft + filled, top + 5, color);
		}

		// The eye: an almond that opens with visibility, a pupil in the middle.
		int cx = barLeft - 11;
		int cy = top + 3;
		int open = Math.max(0, Math.round(3.0F * value / 100.0F + 0.4F));
		graphics.fill(cx - 7, cy, cx + 8, cy + 1, color);

		for (int dx = -6; dx <= 6; dx++) {
			int h = Math.round(open * (1.0F - (dx * dx) / 49.0F));

			if (h > 0) {
				graphics.fill(cx + dx, cy - h, cx + dx + 1, cy - h + 1, color);
				graphics.fill(cx + dx, cy + h, cx + dx + 1, cy + h + 1, color);
			}
		}

		if (open > 0) {
			graphics.fill(cx - 1, cy - 1, cx + 2, cy + 2, color);
		}

		// Sound waves to the left of the eye for a second after the player's own noise.
		float since = ClientStealth.sinceNoise(partialTick);

		if (since < 20.0F && state.noiseRadius() > 0) {
			int alpha = Math.round(255 * (1.0F - since / 20.0F));
			int waves = Math.clamp(Math.round(state.noiseRadius() / 40.0F), 1, 5);
			int wave = (alpha << 24) | 0xE6E6E6;

			for (int i = 0; i < waves; i++) {
				int x = cx - 11 - i * 3;
				int h = 2 + i;
				graphics.fill(x, cy - h, x + 1, cy + h + 1, wave);
			}
		}
	}

	/** Grey when hard to see, yellow in between, red when easy to see. */
	static int visibilityColor(int percent) {
		if (percent < 25) {
			return 0xFF8A8F94;
		}

		return percent < 60 ? 0xFFE8C547 : 0xFFE0533D;
	}

	/** Hidden: where, and the breath bar under it. */
	private static void breath(GuiGraphicsExtractor graphics, Minecraft minecraft, StealthState state, HidingKind hiding) {
		Font font = minecraft.font;
		int cx = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() - 39 - 30;
		Component label = state.holding() ? Component.translatable("hud.polnoch.stealth.holding_breath")
				: Component.translatable("hud.polnoch.stealth.hidden", Component.translatable(hiding.langKey()));
		graphics.centeredText(font, label, cx, y, state.holding() ? BREATH_HELD : TEXT);
		int width = 80;
		int left = cx - width / 2;
		int top = y + font.lineHeight + 2;
		graphics.fill(left - 1, top - 1, left + width + 1, top + 4, BORDER);
		graphics.fill(left, top, left + width, top + 3, BACK);
		int filled = Math.round(width * Math.clamp(state.breath(), 0, 100) / 100.0F);
		int color = state.breathless() ? BREATHLESS : state.holding() ? BREATH_HELD : BREATH;

		if (filled > 0) {
			graphics.fill(left, top, left + filled, top + 3, color);
		}
	}

	// --- The view from a hiding spot ---------------------------------------------------------------------

	private static void view(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || !ClientTrialState.inRound() || player.isSpectator() || minecraft.getCameraEntity() != player
				|| !minecraft.options.getCameraType().isFirstPerson()) {
			return;
		}

		HidingKind hiding = ClientStealth.hiding(player);
		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		StealthState state = ClientStealth.state(player);

		if (hiding.enclosed()) {
			// Keep the head within the front of the spot every frame, not only every tick.
			ClientStealth.clampLook(player, state, hiding);
		}

		float shut = Math.clamp(ClientStealth.hiddenFor(partialTick) / ClientStealth.SHUT_TICKS, 0.0F, 1.0F);

		// Stage 9: the view from a hiding spot and the beating edges are post effects (polnoch:hiding, polnoch:senses);
		// the HUD draws them only when the post effects do not.
		if (!ScreenEffects.drawing()) {
			switch (hiding) {
				case LOCKER -> locker(graphics, shut);
				case CRATE -> crate(graphics, shut);
				case UNDER_BED -> underBed(graphics, shut);
				default -> {
				}
			}

			if (state.threat() > 0) {
				// In the open the edges only hint at it (stage 6); in a hiding spot they throb.
				pulse(graphics, ClientStealth.sinceBeat(partialTick), state.threat(), hiding.hidden() ? 1.0F : 0.5F);
			}
		}

		if (hiding.enclosed()) {
			Component hint = Component.translatable("hud.polnoch.stealth.inside_hint", ClientStealth.breathKey().getTranslatedKeyMessage());
			graphics.centeredText(minecraft.font, hint, graphics.guiWidth() / 2, graphics.guiHeight() - 39 - 44, MUTED);
		}
	}

	/** Louvres: the world shows through four narrow slits across the middle of a dark steel door. */
	private static void locker(GuiGraphicsExtractor graphics, float shut) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		// The door swings shut from the left while the player gets in.
		int door = Math.round(width * shut);
		int dark = withAlpha(DARK, 0.45F + 0.55F * shut);
		int[] slits = slitRows(height);
		int slit = Math.max(3, height / 26);
		int y = 0;

		for (int top : slits) {
			graphics.fill(0, y, door, top, dark);
			// Shadows at the edges of each slit: the louvre blades.
			graphics.fillGradient(0, top, door, top + slit / 2, withAlpha(DARK, 0.55F * shut), 0);
			y = top + slit;
		}

		graphics.fill(0, y, door, height, dark);
		graphics.fill(door, 0, width, height, withAlpha(DARK, 0.6F * (1.0F - shut)));
	}

	/** The tops of the louvre slits, between 36 % and 62 % of the height. */
	static int[] slitRows(int height) {
		int first = height * 36 / 100;
		int step = height * 8 / 100;
		return new int[] {first, first + step, first + step * 2, first + step * 3};
	}

	/** Between boards: three narrow vertical gaps in the front of a crate. */
	private static void crate(GuiGraphicsExtractor graphics, float shut) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int dark = withAlpha(0xFF0B0704, 0.45F + 0.55F * shut);
		int gap = Math.max(4, width / 40);
		int[] gaps = {width * 30 / 100, width * 50 / 100, width * 70 / 100};
		// The lid comes down from the top while the player gets in.
		int lid = Math.round(height * shut);
		int x = 0;

		for (int left : gaps) {
			graphics.fill(x, 0, left, lid, dark);
			x = left + gap;
		}

		graphics.fill(x, 0, width, lid, dark);
		graphics.fill(0, lid, width, height, withAlpha(0xFF0B0704, 0.6F * (1.0F - shut)));
	}

	/** Under a bed: its underside fills the top of the view; the floor shows below its edge. */
	private static void underBed(GuiGraphicsExtractor graphics, float shut) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int edge = Math.round(height * (0.25F + 0.37F * shut));
		graphics.fill(0, 0, width, Math.max(0, edge - height / 12), withAlpha(DARK, 0.92F));
		graphics.fillGradient(0, Math.max(0, edge - height / 12), width, edge, withAlpha(DARK, 0.92F), 0);
	}

	/** Red edges beating with the heart. */
	private static void pulse(GuiGraphicsExtractor graphics, float sinceBeat, int threat, float strength) {
		float beat = Mth.clamp(1.0F - sinceBeat / 8.0F, 0.0F, 1.0F);
		int alpha = Math.clamp(Math.round((0x30 + 0x20 * threat) * beat * strength), 0, 255);

		if (alpha <= 0) {
			return;
		}

		int red = alpha << 24 | 0x8A0A0A;
		int clear = 0x008A0A0A;
		int band = graphics.guiWidth() / 8;
		graphics.fillGradient(0, 0, graphics.guiWidth(), graphics.guiHeight() / 6, red, clear);
		graphics.fillGradient(0, graphics.guiHeight() - graphics.guiHeight() / 6, graphics.guiWidth(), graphics.guiHeight(), clear, red);

		if (band > 0) {
			graphics.fill(0, 0, 2, graphics.guiHeight(), red);
			graphics.fill(graphics.guiWidth() - 2, 0, graphics.guiWidth(), graphics.guiHeight(), red);
		}
	}

	private static int withAlpha(int color, float alpha) {
		return Math.clamp(Math.round(alpha * 255), 0, 255) << 24 | (color & 0xFFFFFF);
	}
}
