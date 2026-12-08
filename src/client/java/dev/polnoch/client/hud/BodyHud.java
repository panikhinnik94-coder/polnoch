package dev.polnoch.client.hud;

import java.util.Optional;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.StaminaState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.broadcast.ClientBroadcast;
import dev.polnoch.client.body.ClientBody;

/**
 * The body on the screen: the stamina bar in place of the food bar (food means nothing inside a round), red edges
 * when badly wounded, the unconscious screen (timer, who is helping), and whom a player who is out is watching.
 */
public final class BodyHud {
	public static final Identifier ID = Polnoch.id("body_hud");

	private static final int BAR_WIDTH = 81;
	private static final int BAR_BACK = 0xC0101010;
	private static final int BAR_BORDER = 0xFF3A3A3A;
	private static final int STAMINA = 0xFFE8C547;
	private static final int STAMINA_LOW = 0xFFE07A2E;
	private static final int EXHAUSTED = 0xFFB3261E;
	private static final int DOWNED_TITLE = 0xFFFF4A3D;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int REVIVE = 0xFF7FD67F;
	private static final int MUTED = 0xFFA0A0A0;

	private BodyHud() {
	}

	public static void register() {
		HudElementRegistry.replaceElement(VanillaHudElements.FOOD_BAR, original -> (graphics, deltaTracker) -> {
			Minecraft minecraft = Minecraft.getInstance();

			if (minecraft.player != null && ClientBody.state(minecraft.player).isPresent()) {
				stamina(graphics, minecraft.player, deltaTracker);
			} else {
				original.extractRenderState(graphics, deltaTracker);
			}
		});
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, ID, BodyHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || minecraft.level == null) {
			return;
		}

		Optional<BodyState> state = ClientBody.state(player);
		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);

		if (state.isPresent() && state.get().downed()) {
			downed(graphics, minecraft, state.get(), partialTick);
		} else if (state.isPresent() && state.get().stage() == HealthStage.BADLY_WOUNDED) {
			edges(graphics, 0x46, player.tickCount + partialTick);
		}

		if (state.isPresent() && state.get().grabbed()) {
			grabbed(graphics, minecraft, state.get(), partialTick);
		}

		// Stage 7: an operator at a camera reads the camera's keys on its monitor instead (BroadcastHud).
		if (player.isSpectator() && ClientTrialState.inRound() && !ClientBroadcast.operator().active()) {
			watching(graphics, minecraft);
		}
	}

	/** Held by an enemy (stage 4): red edges, «grabbed», which key to press to break free and how far the player got. */
	private static void grabbed(GuiGraphicsExtractor graphics, Minecraft minecraft, BodyState state, float partialTick) {
		Font font = minecraft.font;
		int cx = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() / 2 + 26;
		float time = minecraft.player.tickCount + partialTick;
		edges(graphics, 0xB0, time * 2.0F);
		graphics.centeredText(font, Component.translatable("hud.polnoch.body.grabbed"), cx, y, DOWNED_TITLE);
		graphics.centeredText(font, Component.translatable("hud.polnoch.body.grabbed.hint", minecraft.options.keyJump.getTranslatedKeyMessage()), cx,
				y + font.lineHeight + 4, TEXT);
		int barWidth = 120;
		int left = cx - barWidth / 2;
		int top = y + (font.lineHeight + 4) * 2 + 2;
		graphics.fill(left - 1, top - 1, left + barWidth + 1, top + 6, BAR_BORDER);
		graphics.fill(left, top, left + barWidth, top + 5, BAR_BACK);
		graphics.fill(left, top, left + Math.round(barWidth * Math.clamp(state.struggle(), 0, 100) / 100.0F), top + 5, REVIVE);
	}

	/** The stamina bar where the food bar was: amber, orange when low, red and blinking while exhausted. */
	private static void stamina(GuiGraphicsExtractor graphics, Player player, DeltaTracker deltaTracker) {
		if (player.isSpectator() || player.getAbilities().instabuild) {
			return;
		}

		StaminaState stamina = ClientBody.stamina(player);
		int right = graphics.guiWidth() / 2 + 91;
		int left = right - BAR_WIDTH;
		int top = graphics.guiHeight() - 39 + 2;
		int bottom = top + 5;
		graphics.fill(left - 1, top - 1, right + 1, bottom + 1, BAR_BORDER);
		graphics.fill(left, top, right, bottom, BAR_BACK);
		int filled = Math.round(BAR_WIDTH * Math.clamp(stamina.percent(), 0, 100) / 100.0F);
		int color;

		if (stamina.exhausted()) {
			boolean blink = (player.tickCount / 5) % 2 == 0;
			color = blink ? EXHAUSTED : 0xFF7A1A14;
		} else {
			color = stamina.percent() < 30 ? STAMINA_LOW : STAMINA;
		}

		if (filled > 0) {
			graphics.fill(right - filled, top, right, bottom, color);
		}
	}

	/** Unconscious: the screen darkens and reddens; how long help can still come, and who is helping. */
	private static void downed(GuiGraphicsExtractor graphics, Minecraft minecraft, BodyState state, float partialTick) {
		Font font = minecraft.font;
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		long now = minecraft.level.getGameTime();
		float time = minecraft.player.tickCount + partialTick;
		graphics.fill(0, 0, width, height, 0x60200000);
		edges(graphics, 0x90, time);

		// Below the hint under the crosshair (clear of the trial panel at the top left) and, on small screens, above the
		// action bar (its text starts 72 pixels above the bottom).
		int cx = width / 2;
		int y = Math.max(height / 2 + 26, Math.min(height / 2 + 30, height - 72 - (font.lineHeight * 2 + 6)));
		graphics.centeredText(font, Component.translatable("hud.polnoch.body.downed"), cx, y, DOWNED_TITLE);
		long seconds = state.downedSecondsLeft(now);
		Component timer = Component.translatable("hud.polnoch.body.downed.timer", String.format("%d:%02d", seconds / 60, seconds % 60));
		graphics.centeredText(font, timer, cx, y + font.lineHeight + 4, seconds <= 10 ? DOWNED_TITLE : TEXT);

		if (state.revive() > 0 && !state.reviver().isEmpty() && !state.reviver().equals(minecraft.player.getName().getString())) {
			int barY = y + (font.lineHeight + 4) * 2 + 2;
			graphics.centeredText(font, Component.translatable("hud.polnoch.body.downed.reviving", state.reviver()), cx, barY, REVIVE);
			int barWidth = 120;
			int left = cx - barWidth / 2;
			int top = barY + font.lineHeight + 3;
			graphics.fill(left - 1, top - 1, left + barWidth + 1, top + 5, BAR_BORDER);
			graphics.fill(left, top, left + barWidth, top + 4, BAR_BACK);
			graphics.fill(left, top, left + Math.round(barWidth * state.revive() / 1000.0F), top + 4, REVIVE);
		} else if (!state.selfRevive()) {
			graphics.centeredText(font, Component.translatable("hud.polnoch.body.downed.wait"), cx, y + (font.lineHeight + 4) * 2 + 2, MUTED);
		}
	}

	/** Red edges at the top and bottom of the screen, beating like a pulse. */
	private static void edges(GuiGraphicsExtractor graphics, int alpha, float time) {
		float beat = 0.75F + 0.25F * Mth.sin(time * 0.35F);
		int a = Math.clamp(Math.round(alpha * beat), 0, 255);
		int red = a << 24 | 0x8A0A0A;
		int clear = 0x008A0A0A;
		int band = graphics.guiHeight() / 5;
		graphics.fillGradient(0, 0, graphics.guiWidth(), band, red, clear);
		graphics.fillGradient(0, graphics.guiHeight() - band, graphics.guiWidth(), graphics.guiHeight(), clear, red);
	}

	/** Out of play and seeing through a teammate's eyes: whose, and how to leave. */
	private static void watching(GuiGraphicsExtractor graphics, Minecraft minecraft) {
		Entity camera = minecraft.getCameraEntity();
		Font font = minecraft.font;
		int cx = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() - 58;
		Component text = camera instanceof Player watched && camera != minecraft.player
				? Component.translatable("hud.polnoch.body.watching", watched.getName())
				: Component.translatable("hud.polnoch.body.free_camera");
		graphics.centeredText(font, text, cx, y, TEXT);
	}
}
