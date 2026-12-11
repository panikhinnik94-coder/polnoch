package dev.polnoch.client.sound;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The settings of the sound (stage 10): how loud the music of a round is, the subtitles of the voices, the acoustics,
 * the microphone as a source of noise — its switch, its threshold with a live meter, the calibration — and the overlay
 * of the sound. Opened by its key ({@code key.polnoch.sound}, Y) anywhere, also in a round, and from the lobby. The
 * buttons bear their names only; the value is written next to each, as on the screen of the effects. The real settings
 * screen of the interface comes at stage 11.
 */
public final class SoundSettingsScreen extends Screen {
	public static final String MUSIC = "screen.polnoch.sound.music";
	public static final String SUBTITLES = "screen.polnoch.sound.subtitles";
	public static final String ACOUSTICS = "screen.polnoch.sound.acoustics";
	public static final String MICROPHONE = "screen.polnoch.sound.microphone";
	public static final String THRESHOLD = "screen.polnoch.sound.threshold";
	public static final String CALIBRATE = "screen.polnoch.sound.calibrate";
	public static final String OVERLAY = "screen.polnoch.sound.overlay";
	public static final String DONE = "screen.polnoch.sound.done";

	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int ON = 0xFF7FD67F;
	private static final int OFF = 0xFFE8C547;
	private static final int BUTTON_WIDTH = 150;
	private static final int ROW = 23;
	private static final int ROWS = 7;

	private final Screen parent;

	public SoundSettingsScreen(Screen parent) {
		super(Component.translatable("screen.polnoch.sound.title"));
		this.parent = parent;
	}

	private int top() {
		return Math.max(38, Math.min(52, this.height - 34 - ROWS * ROW));
	}

	private int left() {
		return this.width / 2 - BUTTON_WIDTH - 6;
	}

	@Override
	protected void init() {
		int x = left();
		int y = top();
		MicInput.monitor(true);
		addRenderableWidget(Button.builder(Component.translatable(MUSIC), pressed -> SoundSettings.cycleMusic()).bounds(x, y, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(SUBTITLES), pressed -> SoundSettings.setSubtitles(!SoundSettings.subtitles()))
				.bounds(x, y + ROW, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(ACOUSTICS), pressed -> SoundSettings.setAcoustics(!SoundSettings.acoustics()))
				.bounds(x, y + ROW * 2, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(MICROPHONE), pressed -> SoundSettings.setMicrophone(!SoundSettings.microphone()))
				.bounds(x, y + ROW * 3, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(THRESHOLD), pressed -> SoundSettings.cycleThreshold())
				.bounds(x, y + ROW * 4, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(CALIBRATE), pressed -> {
			if (SoundSettings.microphone()) {
				MicInput.calibrate();
			}
		}).bounds(x, y + ROW * 5, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(OVERLAY), pressed -> SoundHud.setOverlay(!SoundHud.overlay()))
				.bounds(x, y + ROW * 6, BUTTON_WIDTH, 20).build());
		addRenderableWidget(Button.builder(Component.translatable(DONE), pressed -> onClose()).bounds(this.width / 2 - 50, this.height - 26, 100, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		int wide = Math.min(360, this.width - 40);
		graphics.centeredText(this.font, this.title, this.width / 2, 8, TEXT);
		int line = 20;

		for (FormattedCharSequence text : this.font.split(Component.translatable("screen.polnoch.sound.subtitle"), wide)) {
			graphics.centeredText(this.font, text, this.width / 2, line, MUTED);
			line += this.font.lineHeight + 1;
		}

		int percent = Math.round(SoundSettings.music() * 100.0F);
		value(graphics, Component.translatable("screen.polnoch.sound.music.value", percent), 0, percent > 0 ? ON : OFF);
		value(graphics, Component.translatable(SoundSettings.subtitles() ? "screen.polnoch.sound.subtitles.on" : "screen.polnoch.sound.subtitles.off"), 1,
				SoundSettings.subtitles() ? ON : OFF);
		String effects = ClientAcoustics.effects().replace(' ', '_');
		value(graphics, Component.translatable("screen.polnoch.sound.acoustics." + effects), 2,
				effects.equals("off") || effects.equals("other_mod") || effects.equals("failed") ? OFF : ON);
		String microphone = MicInput.status();
		value(graphics, Component.translatable("screen.polnoch.sound.microphone." + microphone), 3,
				microphone.equals("listening") || microphone.equals("idle") || microphone.equals("test") ? ON : OFF);

		// The threshold: the number, and the live meter with its notch (what is right of the notch the enemies hear).
		int x = left() + BUTTON_WIDTH + 12;
		int y = top() + ROW * 4;
		graphics.text(this.font, Component.translatable("screen.polnoch.sound.threshold.value", Math.round(SoundSettings.threshold() * 100.0F)), x, y + 1,
				TEXT, true);
		SoundHud.meter(graphics, x, y + 13, Math.max(40, Math.min(120, this.width - x - 10)), 4, MicInput.level(), SoundSettings.threshold(),
				MicInput.level() > SoundSettings.threshold());
		value(graphics, Component.translatable(MicInput.calibrating() ? "screen.polnoch.sound.calibrate.listening"
				: SoundSettings.microphone() ? "screen.polnoch.sound.calibrate.hint" : "screen.polnoch.sound.calibrate.off"), 5, MicInput.calibrating() ? ON : MUTED);
		value(graphics, Component.translatable(SoundHud.overlay() ? "screen.polnoch.sound.overlay.on" : "screen.polnoch.sound.overlay.off"), 6,
				SoundHud.overlay() ? ON : MUTED);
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
	public void removed() {
		MicInput.monitor(false);
		super.removed();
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
