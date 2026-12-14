package dev.polnoch.client.fx;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import dev.polnoch.client.ui.SettingsScreen;
import dev.polnoch.client.ui.Ui;

/**
 * The settings of the effects (stage 9), the accessibility of the picture: the strength of the effects, no flicker, no
 * shake, the simple effects (the HUD's overlays instead of post effects). Opened by its key ({@code key.polnoch.effects},
 * U) anywhere, also in a round, and from the desk of the settings; since stage 11 it is the tab «Эффекты» of that desk
 * ({@link SettingsScreen}). The keys bear their names only; the value is written next to each.
 */
public final class FxSettingsScreen extends SettingsScreen {
	public static final String STRENGTH = "screen.polnoch.effects.strength";
	public static final String FLICKER = "screen.polnoch.effects.flicker";
	public static final String SHAKE = "screen.polnoch.effects.shake";
	public static final String SIMPLE = "screen.polnoch.effects.simple";
	/** The key that closes the desk (stage 11: one for every tab). */
	public static final String DONE = SettingsScreen.DONE;

	public FxSettingsScreen(Screen parent) {
		super(Component.translatable("screen.polnoch.effects.title"), parent, 2);
	}

	@Override
	protected void rows() {
		row(0, Component.translatable(STRENGTH), pressed -> FxSettings.cycleStrength());
		row(1, Component.translatable(FLICKER), pressed -> FxSettings.setNoFlicker(!FxSettings.noFlicker()));
		row(2, Component.translatable(SHAKE), pressed -> FxSettings.setNoShake(!FxSettings.noShake()));
		row(3, Component.translatable(SIMPLE), pressed -> FxSettings.setSimple(!FxSettings.simple()));
	}

	@Override
	protected int rowCount() {
		return 4;
	}

	@Override
	protected Map<String, Integer> valueTexts() {
		Map<String, Integer> texts = new LinkedHashMap<>(texts(1, "screen.polnoch.effects.strength.value"));
		texts.putAll(texts(VALUE_LINES, "screen.polnoch.effects.flicker.on", "screen.polnoch.effects.flicker.off", "screen.polnoch.effects.shake.on",
				"screen.polnoch.effects.shake.off", "screen.polnoch.effects.simple.on", "screen.polnoch.effects.simple.off"));
		return texts;
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int percent = Math.round(FxSettings.strength() * 100.0F);
		value(graphics, Component.translatable("screen.polnoch.effects.strength.value", percent), 0, percent > 0 ? Ui.GREEN : Ui.AMBER);
		value(graphics, Component.translatable(FxSettings.noFlicker() ? "screen.polnoch.effects.flicker.off" : "screen.polnoch.effects.flicker.on"), 1,
				FxSettings.noFlicker() ? Ui.AMBER : Ui.GREEN);
		value(graphics, Component.translatable(FxSettings.noShake() ? "screen.polnoch.effects.shake.off" : "screen.polnoch.effects.shake.on"), 2,
				FxSettings.noShake() ? Ui.AMBER : Ui.GREEN);
		value(graphics, Component.translatable(FxSettings.simple() ? "screen.polnoch.effects.simple.on" : "screen.polnoch.effects.simple.off"), 3,
				FxSettings.simple() ? Ui.AMBER : Ui.GREEN);

		// Why the effects fall back, if they do without being asked to; what the strength is.
		String reason = ScreenEffects.fallbackReason();
		Component note = reason.equals("iris") || reason.equals("failed") ? Component.translatable("screen.polnoch.effects.fallback." + reason)
				: Component.translatable("screen.polnoch.effects.subtitle");
		note(graphics, note, rowCount(), reason.equals("iris") || reason.equals("failed") ? Ui.AMBER : Ui.DIM);
	}
}
