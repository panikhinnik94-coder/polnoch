package dev.polnoch.client.sound;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * The settings of the sound (stage 10): how loud the music of a round is, the subtitles of the voices, the acoustics,
 * the microphone as a source of noise — its switch, its threshold with a live meter, the calibration — and the overlay
 * of the sound. Opened by its key ({@code key.polnoch.sound}, Y) anywhere, also in a round, and from the lobby. The
 * buttons bear their names only; the value is written next to each, as on the screen of the effects.
 *
 * <p>The buttons and the values share the width of the screen: in the narrowest window a player has (427 points — a
 * 1280x720 display at the interface scale of 3, and the window of the client test) the values get 273 points, two
 * lines each. A text that still needs more — a longer translation — is written in small print, never cut; the client
 * test measures every text of the screen in every language of the mod ({@link #tight}). The real settings screen of
 * the interface comes at stage 11.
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
	/** The line under the title. */
	public static final String HEADER = "screen.polnoch.sound.subtitle";
	/** The lines a value takes next to its button at most, and the header under the title. */
	public static final int VALUE_LINES = 2;
	public static final int HEADER_LINES = 3;

	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int ON = 0xFF7FD67F;
	private static final int OFF = 0xFFE8C547;
	private static final int BUTTON_WIDTH = 128;
	private static final int GAP = 10;
	/** The buttons with their values are this wide at most, and keep this far from the edges of the screen. */
	private static final int CONTENT = 420;
	private static final int MARGIN = 8;
	private static final int HEADER_TOP = 20;
	private static final int ROW = 23;
	private static final int ROWS = 7;

	private final Screen parent;
	private int top;

	public SoundSettingsScreen(Screen parent) {
		super(Component.translatable("screen.polnoch.sound.title"));
		this.parent = parent;
	}

	private int content() {
		return Math.min(CONTENT, this.width - MARGIN * 2);
	}

	private int left() {
		return (this.width - content()) / 2;
	}

	private int valueLeft() {
		return left() + BUTTON_WIDTH + GAP;
	}

	/** How wide the text next to a button may be on this screen. */
	public int valueWidth() {
		return Math.max(60, content() - BUTTON_WIDTH - GAP);
	}

	private int headerWidth() {
		return Math.min(360, this.width - 40);
	}

	/**
	 * The texts written next to the buttons, by their keys, and the lines each has at full size: two in a row, one over
	 * the meter of the threshold.
	 */
	public static Map<String, Integer> valueTexts() {
		Map<String, Integer> texts = new LinkedHashMap<>();
		texts.put("screen.polnoch.sound.music.value", 1);

		for (String state : List.of("on", "off")) {
			texts.put("screen.polnoch.sound.subtitles." + state, VALUE_LINES);
		}

		for (String state : List.of("ready", "idle", "no_efx", "failed", "off", "other_mod")) {
			texts.put("screen.polnoch.sound.acoustics." + state, VALUE_LINES);
		}

		for (String state : List.of("off", "idle", "listening", "unavailable", "test")) {
			texts.put("screen.polnoch.sound.microphone." + state, VALUE_LINES);
		}

		texts.put("screen.polnoch.sound.threshold.value", 1);

		for (String state : List.of("hint", "listening", "off")) {
			texts.put("screen.polnoch.sound.calibrate." + state, VALUE_LINES);
		}

		for (String state : List.of("on", "off")) {
			texts.put("screen.polnoch.sound.overlay." + state, VALUE_LINES);
		}

		return texts;
	}

	/**
	 * The texts of this screen that do not fit at full size in a language, given its texts by their keys: «key: 3 lines
	 * of 2» each, empty when all fit. The client test asks it for every language of the mod in its window, the narrowest
	 * a player has, so that no translation ends up in small print unnoticed.
	 */
	public List<String> tight(Function<String, String> language) {
		List<String> tight = new ArrayList<>();
		Map<String, Integer> texts = new LinkedHashMap<>(valueTexts());
		texts.put(HEADER, HEADER_LINES);

		for (Map.Entry<String, Integer> text : texts.entrySet()) {
			String written = language.apply(text.getKey());

			if (written == null) {
				tight.add(text.getKey() + ": no text");
				continue;
			}

			// The longest a number gets: «100 %».
			Component shown = Component.literal(written.replace("%s", "100").replace("%%", "%"));
			int lines = this.font.split(shown, text.getKey().equals(HEADER) ? headerWidth() : valueWidth()).size();

			if (lines > text.getValue()) {
				tight.add(text.getKey() + ": " + lines + " lines of " + text.getValue());
			}
		}

		return tight;
	}

	@Override
	protected void init() {
		// The rows start under the header, however many lines it takes in this language.
		int header = this.font.split(Component.translatable(HEADER), headerWidth()).size();
		this.top = Math.max(HEADER_TOP + header * (this.font.lineHeight + 1) + 4, Math.min(52, this.height - 34 - ROWS * ROW));
		int x = left();
		int y = this.top;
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
		graphics.centeredText(this.font, this.title, this.width / 2, 8, TEXT);
		int line = HEADER_TOP;

		for (FormattedCharSequence text : this.font.split(Component.translatable(HEADER), headerWidth())) {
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

		// The threshold: the number, and under it the live meter with its notch (what is right of the notch the enemies
		// hear).
		int x = valueLeft();
		int y = this.top + ROW * 4;
		lines(graphics, Component.translatable("screen.polnoch.sound.threshold.value", Math.round(SoundSettings.threshold() * 100.0F)), y, 10, 1, TEXT);
		SoundHud.meter(graphics, x, y + 13, Math.max(40, Math.min(120, valueWidth())), 4, MicInput.level(), SoundSettings.threshold(),
				MicInput.level() > SoundSettings.threshold());
		value(graphics, Component.translatable(MicInput.calibrating() ? "screen.polnoch.sound.calibrate.listening"
				: SoundSettings.microphone() ? "screen.polnoch.sound.calibrate.hint" : "screen.polnoch.sound.calibrate.off"), 5, MicInput.calibrating() ? ON : MUTED);
		value(graphics, Component.translatable(SoundHud.overlay() ? "screen.polnoch.sound.overlay.on" : "screen.polnoch.sound.overlay.off"), 6,
				SoundHud.overlay() ? ON : MUTED);
	}

	/** The value of the setting in {@code row}, right of its button: one line in the middle of it, or two. */
	private void value(GuiGraphicsExtractor graphics, Component text, int row, int color) {
		lines(graphics, text, this.top + ROW * row, 20, VALUE_LINES, color);
	}

	/**
	 * A text right of the buttons, in the middle of the {@code height} points under {@code y}: up to {@code rows} lines
	 * at full size; a text that needs more is written in small print, twice as many lines of half the size, so that it
	 * does not lose its end.
	 */
	private void lines(GuiGraphicsExtractor graphics, Component text, int y, int height, int rows, int color) {
		int step = this.font.lineHeight + 1;
		int x = valueLeft();
		List<FormattedCharSequence> lines = this.font.split(text, valueWidth());

		if (lines.size() <= rows) {
			int first = y + (height - lines.size() * step) / 2 + 1;

			for (int i = 0; i < lines.size(); i++) {
				graphics.text(this.font, lines.get(i), x, first + i * step, color, true);
			}

			return;
		}

		lines = this.font.split(text, valueWidth() * 2);
		int shown = Math.min(rows * 2, lines.size());
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y + Math.max(0, (height - shown * step / 2) / 2) + 1);
		pose.scale(0.5F, 0.5F);

		for (int i = 0; i < shown; i++) {
			graphics.text(this.font, lines.get(i), 0, i * step, color, true);
		}

		pose.popMatrix();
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
