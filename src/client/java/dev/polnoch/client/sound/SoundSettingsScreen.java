package dev.polnoch.client.sound;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import dev.polnoch.client.ui.SettingsScreen;
import dev.polnoch.client.ui.Ui;

/**
 * The settings of the sound (stage 10): how loud the music of a round is, the subtitles of the voices, the acoustics,
 * the microphone as a source of noise — its switch, its threshold with a live meter, the calibration — and the overlay
 * of the sound. Opened by its key ({@code key.polnoch.sound}, Y) anywhere, also in a round; since stage 11 it is the tab
 * «Звук» of the desk of the settings ({@link SettingsScreen}). The keys bear their names only; the value is written next
 * to each.
 *
 * <p>The client test measures every text of the screen in every language of the mod in its window, the narrowest a
 * player has ({@link #tight}): a value never ends up in small print unnoticed, nor the header past its lines.
 */
public final class SoundSettingsScreen extends SettingsScreen {
	public static final String MUSIC = "screen.polnoch.sound.music";
	public static final String SUBTITLES = "screen.polnoch.sound.subtitles";
	public static final String ACOUSTICS = "screen.polnoch.sound.acoustics";
	public static final String MICROPHONE = "screen.polnoch.sound.microphone";
	public static final String THRESHOLD = "screen.polnoch.sound.threshold";
	public static final String CALIBRATE = "screen.polnoch.sound.calibrate";
	public static final String OVERLAY = "screen.polnoch.sound.overlay";
	/** The key that closes the desk (stage 11: one for every tab). */
	public static final String DONE = SettingsScreen.DONE;
	/** The explanation under the rows. */
	public static final String HEADER = "screen.polnoch.sound.subtitle";
	/** The lines the explanation under the rows takes at most. */
	public static final int HEADER_LINES = 3;

	public SoundSettingsScreen(Screen parent) {
		super(Component.translatable("screen.polnoch.sound.title"), parent, 3);
	}

	@Override
	protected void rows() {
		MicInput.monitor(true);
		row(0, Component.translatable(MUSIC), pressed -> SoundSettings.cycleMusic());
		row(1, Component.translatable(SUBTITLES), pressed -> SoundSettings.setSubtitles(!SoundSettings.subtitles()));
		row(2, Component.translatable(ACOUSTICS), pressed -> SoundSettings.setAcoustics(!SoundSettings.acoustics()));
		row(3, Component.translatable(MICROPHONE), pressed -> SoundSettings.setMicrophone(!SoundSettings.microphone()));
		row(4, Component.translatable(THRESHOLD), pressed -> SoundSettings.cycleThreshold());
		row(5, Component.translatable(CALIBRATE), pressed -> {
			if (SoundSettings.microphone()) {
				MicInput.calibrate();
			}
		});
		row(6, Component.translatable(OVERLAY), pressed -> SoundHud.setOverlay(!SoundHud.overlay()));
	}

	@Override
	protected int rowCount() {
		return 7;
	}

	/**
	 * The texts written next to the keys, by their lang keys, and the lines each has at full size: two in a row, one over
	 * the meter of the threshold.
	 */
	@Override
	protected Map<String, Integer> valueTexts() {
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

	/** The values, and the explanation under the rows at the width of the content ({@link #HEADER_LINES} at most). */
	@Override
	public List<String> tight(Function<String, String> language) {
		List<String> tight = new ArrayList<>(super.tight(language));
		String header = language.apply(HEADER);

		if (header == null) {
			tight.add(HEADER + ": no text");
		} else {
			int lines = Ui.split(Component.literal(header), contentWidth()).size();

			if (lines > HEADER_LINES) {
				tight.add(HEADER + ": " + lines + " lines of " + HEADER_LINES);
			}
		}

		return tight;
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int percent = Math.round(SoundSettings.music() * 100.0F);
		value(graphics, Component.translatable("screen.polnoch.sound.music.value", percent), 0, percent > 0 ? Ui.GREEN : Ui.AMBER);
		value(graphics, Component.translatable(SoundSettings.subtitles() ? "screen.polnoch.sound.subtitles.on" : "screen.polnoch.sound.subtitles.off"), 1,
				SoundSettings.subtitles() ? Ui.GREEN : Ui.AMBER);
		String effects = ClientAcoustics.effects().replace(' ', '_');
		value(graphics, Component.translatable("screen.polnoch.sound.acoustics." + effects), 2,
				effects.equals("off") || effects.equals("other_mod") || effects.equals("failed") ? Ui.AMBER : Ui.GREEN);
		String microphone = MicInput.status();
		value(graphics, Component.translatable("screen.polnoch.sound.microphone." + microphone), 3,
				microphone.equals("listening") || microphone.equals("idle") || microphone.equals("test") ? Ui.GREEN : Ui.AMBER);

		// The threshold: the number, and under it the live meter with its notch (what is right of the notch the enemies
		// hear).
		int y = rowTop(4);
		lines(graphics, Component.translatable("screen.polnoch.sound.threshold.value", Math.round(SoundSettings.threshold() * 100.0F)), y - 1, 10, 1,
				Ui.INK);
		SoundHud.meter(graphics, valueLeft(), y + 13, Math.max(40, Math.min(120, valueWidth())), 4, MicInput.level(), SoundSettings.threshold(),
				MicInput.level() > SoundSettings.threshold());
		value(graphics, Component.translatable(MicInput.calibrating() ? "screen.polnoch.sound.calibrate.listening"
				: SoundSettings.microphone() ? "screen.polnoch.sound.calibrate.hint" : "screen.polnoch.sound.calibrate.off"), 5,
				MicInput.calibrating() ? Ui.GREEN : Ui.DIM);
		value(graphics, Component.translatable(SoundHud.overlay() ? "screen.polnoch.sound.overlay.on" : "screen.polnoch.sound.overlay.off"), 6,
				SoundHud.overlay() ? Ui.GREEN : Ui.DIM);
		note(graphics, Component.translatable(HEADER), rowCount(), Ui.DIM);
	}

	@Override
	public void removed() {
		MicInput.monitor(false);
		super.removed();
	}
}
