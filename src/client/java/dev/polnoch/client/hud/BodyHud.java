package dev.polnoch.client.hud;

import java.util.Optional;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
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
import dev.polnoch.client.ui.Ui;

/**
 * The body on the screen: red edges when badly wounded, the unconscious screen (timer, who is helping), the grab and
 * how far the player got breaking free, and whom a player who is out is watching. Stamina is on the panel «СОСТОЯНИЕ»
 * since stage 11 ({@link StatusHud}), where the food bar of the game was a bar of stamina before.
 */
public final class BodyHud {
	public static final Identifier ID = Polnoch.id("body_hud");

	private static final int DOWNED_TITLE = 0xFFFF4A3D;

	private BodyHud() {
	}

	public static void register() {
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
		int cx = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() / 2 + 30;
		float time = minecraft.player.tickCount + partialTick;
		edges(graphics, 0xB0, time * 2.0F);
		int width = 150;
		Ui.panel(graphics, cx - width / 2, y - 5, width, 40, Ui.GLASS, Ui.RED);
		Ui.centered(graphics, Component.translatable("hud.polnoch.body.grabbed"), cx, y, Ui.blink(250) ? Ui.RED : DOWNED_TITLE);
		Ui.hint(graphics, Component.translatable("hud.polnoch.body.grabbed.hint", minecraft.options.keyJump.getTranslatedKeyMessage()), cx, y + 12,
				Ui.INK);
		Ui.bar(graphics, cx - 60, y + 26, 120, 4, Math.clamp(state.struggle(), 0, 100) / 100.0F, Ui.GREEN);
	}

	/** Unconscious: the screen darkens and reddens; how long help can still come, and who is helping. */
	private static void downed(GuiGraphicsExtractor graphics, Minecraft minecraft, BodyState state, float partialTick) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		long now = minecraft.level.getGameTime();
		float time = minecraft.player.tickCount + partialTick;
		graphics.fill(0, 0, width, height, 0x60200000);
		edges(graphics, 0x90, time);

		// Below the hint under the crosshair (clear of the trial panel at the top left) and, on small screens, above the
		// action bar (its text starts 72 pixels above the bottom).
		int cx = width / 2;
		int y = Math.max(height / 2 + 26, Math.min(height / 2 + 30, height - 72 - 26));
		int panelWidth = Math.min(width - 16, 220);
		Ui.panel(graphics, cx - panelWidth / 2, y - 5, panelWidth, 42, Ui.GLASS, Ui.RED);
		Ui.centered(graphics, Component.translatable("hud.polnoch.body.downed"), cx, y, DOWNED_TITLE);
		long seconds = state.downedSecondsLeft(now);
		Component timer = Component.translatable("hud.polnoch.body.downed.timer", String.format("%d:%02d", seconds / 60, seconds % 60));
		Ui.centered(graphics, Ui.fit(timer, panelWidth - 10), cx, y + 11, seconds <= 10 ? (Ui.blink(300) ? Ui.RED : Ui.RED_DIM) : Ui.INK);

		if (state.revive() > 0 && !state.reviver().isEmpty() && !state.reviver().equals(minecraft.player.getName().getString())) {
			Ui.centered(graphics, Ui.fit(Component.translatable("hud.polnoch.body.downed.reviving", state.reviver()), panelWidth - 10), cx, y + 22,
					Ui.GREEN);
			Ui.bar(graphics, cx - 60, y + 33, 120, 2, state.revive() / 1000.0F, Ui.GREEN);
		} else if (!state.selfRevive()) {
			Ui.centered(graphics, Ui.fit(Component.translatable("hud.polnoch.body.downed.wait"), panelWidth - 10), cx, y + 22, Ui.DIM);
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
		int cx = graphics.guiWidth() / 2;
		int y = graphics.guiHeight() - 58;
		Component text = camera instanceof Player watched && camera != minecraft.player
				? Component.translatable("hud.polnoch.body.watching", watched.getName())
				: Component.translatable("hud.polnoch.body.free_camera");
		Ui.hint(graphics, text, cx, y, Ui.INK);
	}
}
