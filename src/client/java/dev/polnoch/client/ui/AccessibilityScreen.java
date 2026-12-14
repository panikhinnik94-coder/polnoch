package dev.polnoch.client.ui;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import dev.polnoch.client.fx.FxSettings;
import dev.polnoch.client.sound.SoundSettings;

/**
 * The tab «Доступность» of the desk of the settings (stage 11): what makes the game easier to see, read and stand, in one
 * place — the contrast of the interface (opaque black panels, no grain or lines), the subtitles of the voices, the
 * strength of the effects, no flicker, no shake. The last four are the settings of the effects (stage 9) and of the
 * sound (stage 10); here they are the same switches.
 */
public final class AccessibilityScreen extends SettingsScreen {
	public static final String CONTRAST = "screen.polnoch.accessibility.contrast";

	public AccessibilityScreen(Screen parent) {
		super(Component.translatable("screen.polnoch.accessibility.title"), parent, 1);
	}

	@Override
	protected void rows() {
		row(0, Component.translatable(CONTRAST), pressed -> UiSettings.setContrast(!UiSettings.contrast()));
		row(1, Component.translatable("screen.polnoch.sound.subtitles"), pressed -> SoundSettings.setSubtitles(!SoundSettings.subtitles()));
		row(2, Component.translatable("screen.polnoch.effects.strength"), pressed -> FxSettings.cycleStrength());
		row(3, Component.translatable("screen.polnoch.effects.flicker"), pressed -> FxSettings.setNoFlicker(!FxSettings.noFlicker()));
		row(4, Component.translatable("screen.polnoch.effects.shake"), pressed -> FxSettings.setNoShake(!FxSettings.noShake()));
	}

	@Override
	protected int rowCount() {
		return 5;
	}

	@Override
	protected Map<String, Integer> valueTexts() {
		Map<String, Integer> texts = new LinkedHashMap<>(texts(VALUE_LINES, "screen.polnoch.accessibility.contrast.on",
				"screen.polnoch.accessibility.contrast.off"));
		texts.put("screen.polnoch.effects.strength.value", 1);
		return texts;
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		value(graphics, Component.translatable(UiSettings.contrast() ? "screen.polnoch.accessibility.contrast.on" : "screen.polnoch.accessibility.contrast.off"),
				0, UiSettings.contrast() ? Ui.GREEN : Ui.DIM);
		toggle(graphics, 1, SoundSettings.subtitles(), "screen.polnoch.sound.subtitles.on", "screen.polnoch.sound.subtitles.off");
		int percent = Math.round(FxSettings.strength() * 100.0F);
		value(graphics, Component.translatable("screen.polnoch.effects.strength.value", percent), 2, percent > 0 ? Ui.INK : Ui.AMBER);
		value(graphics, Component.translatable(FxSettings.noFlicker() ? "screen.polnoch.effects.flicker.off" : "screen.polnoch.effects.flicker.on"), 3,
				FxSettings.noFlicker() ? Ui.GREEN : Ui.DIM);
		value(graphics, Component.translatable(FxSettings.noShake() ? "screen.polnoch.effects.shake.off" : "screen.polnoch.effects.shake.on"), 4,
				FxSettings.noShake() ? Ui.GREEN : Ui.DIM);
		note(graphics, Component.translatable("screen.polnoch.accessibility.note"), rowCount(), Ui.DIM);
	}
}
