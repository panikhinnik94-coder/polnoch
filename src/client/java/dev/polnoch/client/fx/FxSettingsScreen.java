package dev.polnoch.client.fx;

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
		graphics.centeredText(this.font, this.title, this.width / 2, 12, TEXT);
		graphics.centeredText(this.font, Component.translatable("screen.polnoch.effects.subtitle"), this.width / 2, 24, MUTED);
		int x = left() + BUTTON_WIDTH + 12;
		int y = top() + 6;
		int percent = Math.round(FxSettings.strength() * 100.0F);
		graphics.text(this.font, Component.translatable("screen.polnoch.effects.strength.value", percent), x, y, percent > 0 ? ON : OFF, true);
		graphics.text(this.font, Component.translatable(FxSettings.noFlicker() ? "screen.polnoch.effects.flicker.off" : "screen.polnoch.effects.flicker.on"),
				x, y + ROW, FxSettings.noFlicker() ? OFF : ON, true);
		graphics.text(this.font, Component.translatable(FxSettings.noShake() ? "screen.polnoch.effects.shake.off" : "screen.polnoch.effects.shake.on"),
				x, y + ROW * 2, FxSettings.noShake() ? OFF : ON, true);
		Component simple = Component.translatable(FxSettings.simple() ? "screen.polnoch.effects.simple.on" : "screen.polnoch.effects.simple.off");
		graphics.text(this.font, simple, x, y + ROW * 3, FxSettings.simple() ? OFF : ON, true);

		// Why the effects fall back, if they do without being asked to.
		String reason = ScreenEffects.fallbackReason();
		int line = top() + ROW * 4 + 8;

		if (reason.equals("iris") || reason.equals("failed")) {
			for (FormattedCharSequence text : this.font.split(Component.translatable("screen.polnoch.effects.fallback." + reason), Math.min(360, this.width - 40))) {
				graphics.centeredText(this.font, text, this.width / 2, line, OFF);
				line += this.font.lineHeight + 1;
			}
		}

		for (FormattedCharSequence text : this.font.split(Component.translatable("screen.polnoch.effects.hint"), Math.min(360, this.width - 40))) {
			graphics.centeredText(this.font, text, this.width / 2, line, MUTED);
			line += this.font.lineHeight + 1;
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
