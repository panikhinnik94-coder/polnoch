package dev.polnoch.client.hud;

import java.util.Locale;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.net.StealthDebugPayload;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.NoiseKind;

/**
 * The stealth debug overlay (debug mode, {@code /polnoch debug on}): a panel at the top right with every player in play —
 * visibility, the range at which an enemy sees them, light, how they move, where they hide, their last noise and breath
 * — a label over each other player with the same numbers, and a mark at every noise of the last three seconds with its
 * kind and radius, fading as it gets older. The numbers are the server's, exactly as it counts them.
 */
public final class StealthDebugHud {
	public static final Identifier ID = Polnoch.id("stealth_debug_hud");

	private static final int BACKGROUND = 0xB0000000;
	private static final int ACCENT = 0xFF4FA3D9;
	private static final int TITLE = 0xFF8FD0FF;
	private static final int TEXT = 0xFFD8D8D8;
	private static final int NOISE = 0xFFFFB347;
	private static final int MARGIN = 12;

	private StealthDebugHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, StealthDebugHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!ClientDebugState.isEnabled() || !ClientTrialState.inRound() || minecraft.player == null || minecraft.level == null) {
			return;
		}

		ClientStealth.debug().ifPresent(payload -> {
			float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
			noises(graphics, minecraft, payload);
			labels(graphics, minecraft, payload, partialTick);
			panel(graphics, minecraft.font, payload);
		});
	}

	/** One player's numbers: «42 % · 10.1 bl · light 7 · low · walk · locker · noise 6.0 · breath 80 %». */
	static Component line(StealthDebugPayload.PlayerLine line) {
		String range = String.format(Locale.ROOT, "%.1f", line.range() / 10.0);
		String noise = String.format(Locale.ROOT, "%.1f", line.lastNoise() / 10.0);
		Component motion = Component.translatable("hud.polnoch.stealth.motion." + motionId(line.motion()));
		Component hiding = Component.translatable(HidingKind.byOrdinal(line.hiding()).langKey());
		return Component.translatable(line.low() ? "hud.polnoch.debug.stealth.line_low" : "hud.polnoch.debug.stealth.line", line.visibility(), range,
				line.light(), motion, hiding, noise, line.breath());
	}

	private static String motionId(int ordinal) {
		return switch (ordinal) {
			case 0 -> "still";
			case 2 -> "run";
			default -> "walk";
		};
	}

	private static void panel(GuiGraphicsExtractor graphics, Font font, StealthDebugPayload payload) {
		Component title = Component.translatable("hud.polnoch.debug.stealth.title");
		int width = font.width(title);
		Component[] lines = new Component[payload.players().size()];

		for (int i = 0; i < lines.length; i++) {
			StealthDebugPayload.PlayerLine player = payload.players().get(i);
			lines[i] = Component.translatable("hud.polnoch.debug.stealth.player", player.name(), line(player));
			width = Math.max(width, font.width(lines[i]));
		}

		width += 12;
		int height = font.lineHeight * (lines.length + 1) + 8 + lines.length;
		int x = graphics.guiWidth() - width - 4;
		int y = 4;
		graphics.fill(x, y, x + width, y + height, BACKGROUND);
		graphics.fill(x + width - 2, y, x + width, y + height, ACCENT);
		graphics.text(font, title, x + 5, y + 4, TITLE, true);

		for (int i = 0; i < lines.length; i++) {
			graphics.text(font, lines[i], x + 5, y + 5 + (font.lineHeight + 1) * (i + 1), TEXT, true);
		}
	}

	/** Over every other player: their visibility and range. */
	private static void labels(GuiGraphicsExtractor graphics, Minecraft minecraft, StealthDebugPayload payload, float partialTick) {
		for (StealthDebugPayload.PlayerLine line : payload.players()) {
			Entity entity = minecraft.level.getEntity(line.entity());

			if (entity == null || entity == minecraft.player) {
				continue;
			}

			int[] spot = onScreen(minecraft, graphics, entity.getPosition(partialTick).add(0, entity.getBbHeight() + 0.9, 0));

			if (spot != null) {
				graphics.centeredText(minecraft.font, line(line), spot[0], spot[1], TITLE);
			}
		}
	}

	/** A ring and «kind radius» at every recent noise, fading with age. */
	private static void noises(GuiGraphicsExtractor graphics, Minecraft minecraft, StealthDebugPayload payload) {
		for (StealthDebugPayload.NoiseLine noise : payload.noises()) {
			int[] spot = onScreen(minecraft, graphics, noise.pos());

			if (spot == null) {
				continue;
			}

			float fade = Math.clamp(1.0F - noise.age() / 60.0F, 0.25F, 1.0F);
			int color = Math.round(fade * 255) << 24 | (NOISE & 0xFFFFFF);
			int x = spot[0];
			int y = spot[1];
			graphics.fill(x - 4, y - 4, x + 5, y - 3, color);
			graphics.fill(x - 4, y + 4, x + 5, y + 5, color);
			graphics.fill(x - 4, y - 3, x - 3, y + 4, color);
			graphics.fill(x + 4, y - 3, x + 5, y + 4, color);
			Component kind = Component.translatable(NoiseKind.byOrdinal(noise.kind()).langKey());
			Component text = Component.translatable("hud.polnoch.debug.stealth.noise", kind, String.format(Locale.ROOT, "%.1f", noise.radius() / 10.0));
			graphics.centeredText(minecraft.font, text, x, y + 7, color);
		}
	}

	/** Where a point of the world is on the screen, or null when it is behind the camera or off the screen. */
	private static int[] onScreen(Minecraft minecraft, GuiGraphicsExtractor graphics, Vec3 world) {
		Vec3 ndc = minecraft.gameRenderer.projectPointToScreen(world);

		if (ndc.z > 1.0 || Math.abs(ndc.x) > 1.0 || Math.abs(ndc.y) > 1.0) {
			return null;
		}

		int x = (int) Math.round((ndc.x + 1.0) / 2.0 * graphics.guiWidth());
		int y = (int) Math.round((1.0 - ndc.y) / 2.0 * graphics.guiHeight());
		return new int[] {Math.clamp(x, MARGIN, graphics.guiWidth() - MARGIN), Math.clamp(y, MARGIN, graphics.guiHeight() - MARGIN)};
	}
}
