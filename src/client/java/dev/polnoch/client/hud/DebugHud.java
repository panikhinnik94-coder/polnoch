package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.PolnochNetwork;

/**
 * Top-left label shown while debug mode is on: mod version and network protocol (a strip of the control room since
 * stage 11; the panels of the left edge come under it, {@link HudLayout#leftTop()}).
 */
public final class DebugHud {
	public static final Identifier ID = Polnoch.id("debug_hud");

	private DebugHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(DebugHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (!ClientDebugState.isEnabled()) {
			return;
		}

		Component title = Component.translatable("hud.polnoch.debug.title");
		Component info = Component.translatable("hud.polnoch.debug.info", Polnoch.modVersion(), PolnochNetwork.versionString());
		int x = HudLayout.EDGE;
		int y = 4;
		int width = Math.max(Ui.width(title), Ui.width(info)) + 14;
		int height = Ui.LINE * 2 + 5;
		Ui.panel(graphics, x, y, width, height, Ui.GLASS, Ui.RED);
		graphics.fill(x + 1, y + 1, x + 3, y + height - 1, Ui.RED);
		Ui.text(graphics, title, x + 7, y + 3, Ui.RED);
		Ui.text(graphics, info, x + 7, y + 3 + Ui.LINE, Ui.INK);
	}
}
