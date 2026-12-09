package dev.polnoch.client.fx;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The settings of the effects (stage 9), the accessibility of the picture: the strength of the effects, no flicker, no
 * shake, the simple effects (the HUD's overlays instead of post effects). Opened by its key ({@code key.polnoch.effects},
 * O) anywhere, also in a round, and from the lobby. The buttons bear their names only; the value is written next to
 * each. The real settings screen of the interface comes at stage 11.
 */
public final class FxSettingsScreen extends Screen {
	public static final String STRENGTH = "screen.polnoch.effects.strength";
	public static final String FLICKER = "screen.polnoch.effects.flicker";
	public static final String SHAKE = "screen.polnoch.effects.shake";
	public static final String SIMPLE = "screen.polnoch.effects.simple";
	public static final String DONE = "screen.polnoch.effects.done";

	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int ON = 0xFF7FD67F;
	private static final int OFF = 0xFFE8C547;
	private static final int BUTTON_WIDTH = 150;
	private static final int ROW = 26;

	private final Screen parent;

	public FxSettingsScreen(Screen parent) {
		super(Component.translatable("screen.polnoch.effects.title"));
		this.parent = parent;
	}

	private int top() {
		return Math.max(40, this.height / 2 - 64);
	}

	private int left() {
		return this.width / 2 - BUTTON_WIDTH - 6;
	}

	@Override
	protected void init() {
		int x = left();
		int y = top();
		addRenderableWidget(Button.builder(Component.translatable(STRENGTH), pressed -> FxSettings.cycleStrength()).bounds(x, y, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(FLICKER), pressed -> FxSettings.setNoFlicker(!FxSettings.noFlicker()))
				.bounds(x, y + ROW, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(SHAKE), pressed -> FxSettings.setNoShake(!FxSettings.noShake()))
				.bounds(x, y + ROW * 2, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(SIMPLE), pressed -> FxSettings.setSimple(!FxSettings.simple()))
				.bounds(x, y + ROW * 3, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(DONE), pressed -> onClose()).bounds(this.width / 2 - 50, this.height - 28, 100, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		int wide = Math.min(360, this.width - 40);
		graphics.centeredText(this.font, this.title, this.width / 2, 12, TEXT);
		int line = 24;

		for (FormattedCharSequence text : this.font.split(Component.translatable("screen.polnoch.effects.subtitle"), wide)) {
			graphics.centeredText(this.font, text, this.width / 2, line, MUTED);
			line += this.font.lineHeight + 1;
		}

		// Beside each button what it is set to now, in a line or two (a small window has little room on the right).
		int percent = Math.round(FxSettings.strength() * 100.0F);
		value(graphics, Component.translatable("screen.polnoch.effects.strength.value", percent), 0, percent > 0 ? ON : OFF);
		value(graphics, Component.translatable(FxSettings.noFlicker() ? "screen.polnoch.effects.flicker.off" : "screen.polnoch.effects.flicker.on"), 1,
				FxSettings.noFlicker() ? OFF : ON);
		value(graphics, Component.translatable(FxSettings.noShake() ? "screen.polnoch.effects.shake.off" : "screen.polnoch.effects.shake.on"), 2,
				FxSettings.noShake() ? OFF : ON);
		value(graphics, Component.translatable(FxSettings.simple() ? "screen.polnoch.effects.simple.on" : "screen.polnoch.effects.simple.off"), 3,
				FxSettings.simple() ? OFF : ON);

		// Why the effects fall back, if they do without being asked to.
		String reason = ScreenEffects.fallbackReason();
		line = top() + ROW * 4 + 6;

		if (reason.equals("iris") || reason.equals("failed")) {
			for (FormattedCharSequence text : this.font.split(Component.translatable("screen.polnoch.effects.fallback." + reason), wide)) {
				graphics.centeredText(this.font, text, this.width / 2, line, OFF);
				line += this.font.lineHeight + 1;
			}
		}

		for (FormattedCharSequence text : this.font.split(Component.translatable("screen.polnoch.effects.hint"), wide)) {
			graphics.centeredText(this.font, text, this.width / 2, line, MUTED);
			line += this.font.lineHeight + 1;
		}
	}

	/** The value of the setting in {@code row}, right of its button: one line in the middle of it, or two. */
	private void value(GuiGraphicsExtractor graphics, Component text, int row, int color) {
		int x = left() + BUTTON_WIDTH + 12;
		List<FormattedCharSequence> lines = this.font.split(text, Math.max(60, this.width - x - 8));
		int shown = Math.min(2, lines.size());
		int y = top() + ROW * row + (20 - shown * (this.font.lineHeight + 1)) / 2 + 1;

		for (int i = 0; i < shown; i++) {
			graphics.text(this.font, lines.get(i), x, y + i * (this.font.lineHeight + 1), color, true);
		}
	}


	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
