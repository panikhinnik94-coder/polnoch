package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.net.PolnochNetwork;

/** Top-left label shown while debug mode is on: mod version and network protocol. */
public final class DebugHud {
	public static final Identifier ID = Polnoch.id("debug_hud");

	private static final int BACKGROUND = 0xB0000000;
	private static final int ACCENT = 0xFFB3261E;
	private static final int TITLE = 0xFFFF5A4E;
	private static final int TEXT = 0xFFD8D8D8;

	private DebugHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, DebugHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!ClientDebugState.isEnabled()) {
			return;
		}

		Font font = Minecraft.getInstance().font;
		Component title = Component.translatable("hud.polnoch.debug.title");
		Component info = Component.translatable("hud.polnoch.debug.info", Polnoch.modVersion(), PolnochNetwork.versionString());

		int x = 4;
		int y = 4;
		int width = Math.max(font.width(title), font.width(info)) + 12;
		int height = font.lineHeight * 2 + 8;

		graphics.fill(x, y, x + width, y + height, BACKGROUND);
		graphics.fill(x, y, x + 2, y + height, ACCENT);
		graphics.text(font, title, x + 7, y + 4, TITLE, true);
		graphics.text(font, info, x + 7, y + 5 + font.lineHeight, TEXT, true);
	}
}
