package dev.polnoch.client.ui;

import java.util.Map;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The tab «Интерфейс» of the desk of the settings (stage 11): the grain and the scan lines of the control room's glass,
 * the compass of the round, the tutorial hints and «show them all again»; v0.5.1: the glow round the things the tasks
 * want. Under the rows, a sample panel shows what the
 * HUD looks like with these settings.
 */
public final class InterfaceSettingsScreen extends SettingsScreen {
	public static final String GRAIN = "screen.polnoch.interface.grain";
	public static final String SCANLINES = "screen.polnoch.interface.scanlines";
	public static final String COMPASS = "screen.polnoch.interface.compass";
	public static final String HINTS = "screen.polnoch.interface.hints";
	public static final String FORGET = "screen.polnoch.interface.forget";
	public static final String GLOW = "screen.polnoch.interface.glow";

	public InterfaceSettingsScreen(Screen parent) {
		super(Component.translatable(SettingsScreen.TITLE), parent, 0);
	}

	@Override
	protected void rows() {
		row(0, Component.translatable(GRAIN), pressed -> UiSettings.setGrain(!UiSettings.grain()));
		row(1, Component.translatable(SCANLINES), pressed -> UiSettings.setScanlines(!UiSettings.scanlines()));
		row(2, Component.translatable(COMPASS), pressed -> UiSettings.setCompass(!UiSettings.compass()));
		row(3, Component.translatable(HINTS), pressed -> UiSettings.setHints(!UiSettings.hints()));
		row(4, Component.translatable(FORGET), pressed -> UiSettings.forgetHints());
		row(5, Component.translatable(GLOW), pressed -> UiSettings.cycleGlow());
	}

	@Override
	protected int rowCount() {
		return 6;
	}

	@Override
	protected Map<String, Integer> valueTexts() {
		return texts(VALUE_LINES, "screen.polnoch.interface.grain.on", "screen.polnoch.interface.grain.off", "screen.polnoch.interface.scanlines.on",
				"screen.polnoch.interface.scanlines.off", "screen.polnoch.interface.contrast_note", "screen.polnoch.interface.compass.on",
				"screen.polnoch.interface.compass.off", "screen.polnoch.interface.hints.on", "screen.polnoch.interface.hints.off",
				"screen.polnoch.interface.forget.value", "screen.polnoch.interface.glow.value", "screen.polnoch.interface.glow.off");
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (UiSettings.contrast()) {
			value(graphics, Component.translatable("screen.polnoch.interface.contrast_note"), 0, Ui.AMBER);
			value(graphics, Component.translatable("screen.polnoch.interface.contrast_note"), 1, Ui.AMBER);
		} else {
			toggle(graphics, 0, UiSettings.grain(), "screen.polnoch.interface.grain.on", "screen.polnoch.interface.grain.off");
			toggle(graphics, 1, UiSettings.scanlines(), "screen.polnoch.interface.scanlines.on", "screen.polnoch.interface.scanlines.off");
		}

		toggle(graphics, 2, UiSettings.compass(), "screen.polnoch.interface.compass.on", "screen.polnoch.interface.compass.off");
		toggle(graphics, 3, UiSettings.hints(), "screen.polnoch.interface.hints.on", "screen.polnoch.interface.hints.off");
		value(graphics, Component.translatable("screen.polnoch.interface.forget.value", UiSettings.seenCount(), Hints.ids().size()), 4, Ui.DIM);
		value(graphics, UiSettings.glow() > 0 ? Component.translatable("screen.polnoch.interface.glow.value", UiSettings.glow())
				: Component.translatable("screen.polnoch.interface.glow.off"), 5, UiSettings.glow() > 0 ? Ui.GREEN : Ui.DIM);

		// A sample of the HUD under the rows, if the screen has room for it.
		int top = rowTop(rowCount()) + 10;

		if (top + 30 < this.height - FOOTER - 26) {
			int width = Math.min(150, contentWidth());
			Ui.panel(graphics, contentLeft(), top, width, 26);
			Ui.label(graphics, Component.translatable("hud.polnoch.objective.label"), contentLeft() + 6, top - 4, Ui.DIM);
			Ui.icon(graphics, "task_done", contentLeft() + 5, top + 5, Ui.GREEN);
			Ui.text(graphics, Ui.fit(Component.translatable("screen.polnoch.interface.sample"), width - 22), contentLeft() + 17, top + 6, Ui.GREEN);
			Ui.bar(graphics, contentLeft() + 5, top + 18, width - 10, 3, 0.62F, Ui.AMBER);
		}
	}
}
