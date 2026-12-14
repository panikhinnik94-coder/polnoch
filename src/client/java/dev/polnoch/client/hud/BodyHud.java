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
import dev.polnoch.client.interaction.ClientInteraction;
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
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, ID, HudLayout.shown(BodyHud::extract));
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
		// Under the hint below the crosshair (the shocker's, one or two lines), like the panel of the unconscious.
		Component hint = ClientInteraction.hud().hint();
		int hintLines = hint == null || hint.getString().isEmpty() ? 0
				: Ui.hintLines(hint, InteractionHud.hintWidth(graphics.guiWidth(), graphics.guiHeight()), 2);
		int y = Math.min(graphics.guiHeight() / 2 + 18 + hintLines * Ui.LINE + 8, graphics.guiHeight() - HudLayout.KIT_HEIGHT - 50);
		float time = minecraft.player.tickCount + partialTick;
		edges(graphics, 0xB0, time * 2.0F);
		int width = Math.min(150, Math.max(120, HudLayout.centerRoom(graphics.guiWidth(), y - 5, y + 35)));
		Ui.panel(graphics, cx - width / 2, y - 5, width, 40, Ui.GLASS, Ui.RED);
		Ui.centered(graphics, Component.translatable("hud.polnoch.body.grabbed"), cx, y, Ui.blink(250) ? Ui.RED : DOWNED_TITLE);
		Ui.hint(graphics, Component.translatable("hud.polnoch.body.grabbed.hint", minecraft.options.keyJump.getTranslatedKeyMessage()), cx, y + 12,
				Ui.INK);
		Ui.bar(graphics, cx - (width - 30) / 2, y + 26, width - 30, 4, Math.clamp(state.struggle(), 0, 100) / 100.0F, Ui.GREEN);
	}

	/** Unconscious: the screen darkens and reddens; how long help can still come, and who is helping. */
	private static void downed(GuiGraphicsExtractor graphics, Minecraft minecraft, BodyState state, float partialTick) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		long now = minecraft.level.getGameTime();
		float time = minecraft.player.tickCount + partialTick;
		graphics.fill(0, 0, width, height, 0x60200000);
		edges(graphics, 0x90, time);

		// Under the hint below the crosshair (one or two lines, or none) and above the line of the action over the kit:
		// three lines when there is room, the title and the most useful line when there is not.
		int cx = width / 2;
		Component hint = ClientInteraction.hud().hint();
		int hintLines = hint == null || hint.getString().isEmpty() ? 0 : Ui.hintLines(hint, InteractionHud.hintWidth(width, height), 2);
		int y = height / 2 + 18 + hintLines * Ui.LINE + 6;
		int limit = height - HudLayout.KIT_HEIGHT - 34;
		int lines = Math.clamp((limit - y - 4) / Ui.LINE, 2, 3);
		boolean reviving = state.revive() > 0 && !state.reviver().isEmpty() && !state.reviver().equals(minecraft.player.getName().getString());
		int panelHeight = lines * Ui.LINE + 6 + (reviving ? 4 : 0);
		// Clear of «СОСТОЯНИЕ» and «ЗАМЕТНОСТЬ» when they reach its height.
		int panelWidth = Math.min(220, Math.max(140, HudLayout.centerRoom(width, y - 4, y - 4 + panelHeight)));
		Ui.panel(graphics, cx - panelWidth / 2, y - 4, panelWidth, panelHeight, Ui.GLASS, Ui.RED);
		Ui.centered(graphics, Component.translatable("hud.polnoch.body.downed"), cx, y, DOWNED_TITLE);
		long seconds = state.downedSecondsLeft(now);
		Component timer = Component.translatable("hud.polnoch.body.downed.timer", String.format("%d:%02d", seconds / 60, seconds % 60));
		int timerColor = seconds <= 10 ? (Ui.blink(300) ? Ui.RED : Ui.RED_DIM) : Ui.INK;
		int row = y + Ui.LINE;

		if (lines >= 3 || !reviving) {
			Ui.centered(graphics, Ui.fit(timer, panelWidth - 10), cx, row, timerColor);
			row += Ui.LINE;
		}

		if (reviving && row < y + lines * Ui.LINE) {
			Ui.centered(graphics, Ui.fit(Component.translatable("hud.polnoch.body.downed.reviving", state.reviver()), panelWidth - 10), cx, row, Ui.GREEN);
			Ui.bar(graphics, cx - 60, row + 10, 120, 2, state.revive() / 1000.0F, Ui.GREEN);
		} else if (!state.selfRevive() && row < y + lines * Ui.LINE) {
			Ui.centered(graphics, Ui.fit(Component.translatable("hud.polnoch.body.downed.wait"), panelWidth - 10), cx, row, Ui.DIM);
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
