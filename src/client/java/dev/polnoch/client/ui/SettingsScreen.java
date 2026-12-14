package dev.polnoch.client.ui;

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

import dev.polnoch.client.fx.FxSettingsScreen;
import dev.polnoch.client.sound.SoundSettingsScreen;

/**
 * «ПУЛЬТ НАСТРОЕК» (stage 11): the settings of the mod as one desk with four tabs — the interface, accessibility, the
 * effects (stage 9), the sound (stage 10). Every tab is a screen of rows: a key on the left with the setting's name,
 * what it is set to now on the right, in a line or two. The keys bear their names only, so the client test presses
 * them by their lang keys.
 *
 * <p>The values share the width of the screen with the keys: in the narrowest window a player has (427 points — a
 * 1280x720 display at the interface scale of 3, and the window of the client test) a value gets
 * {@link #valueWidth()} points, {@link #VALUE_LINES} lines of the terminal font. A text that needs more — a longer
 * translation — is written in small print rather than cut; the client test measures every value of every tab in every
 * language of the mod ({@link #tight}) so that none ends up there unnoticed.
 */
public abstract class SettingsScreen extends CrtScreen {
	/** The tabs, in order: their lang keys. */
	public static final List<String> TABS = List.of("screen.polnoch.settings.tab.interface", "screen.polnoch.settings.tab.accessibility",
			"screen.polnoch.settings.tab.effects", "screen.polnoch.settings.tab.sound");
	public static final String DONE = "screen.polnoch.settings.done";
	/** Every tab has the desk's name: which tab is open, the row of tabs says. */
	public static final String TITLE = "screen.polnoch.settings.title";
	/** The lines a value takes next to its key at most. */
	public static final int VALUE_LINES = 2;
	protected static final int BUTTON_WIDTH = 128;
	protected static final int BUTTON_HEIGHT = 18;
	protected static final int GAP = 10;
	/** The rows with their values are this wide at most. */
	protected static final int CONTENT = 420;
	protected static final int ROW = 21;
	private static final int TAB_HEIGHT = 16;

	private final int tab;
	/** The screen to come back to when the desk closes (the lobby, or the game). */
	private final Screen back;

	protected SettingsScreen(Component title, Screen parent, int tab) {
		super(title, parent);
		this.tab = tab;
		this.back = parent;
	}

	/** Which tab of the desk this is ({@link #TABS}). */
	public int tabIndex() {
		return this.tab;
	}

	/** The tab of another setting, with the same way back. */
	public static Screen tab(int index, Screen parent) {
		return switch (index) {
			case 0 -> new InterfaceSettingsScreen(parent);
			case 1 -> new AccessibilityScreen(parent);
			case 2 -> new FxSettingsScreen(parent);
			default -> new SoundSettingsScreen(parent);
		};
	}

	@Override
	protected int contentWidth() {
		return Math.min(CONTENT, this.width - MARGIN * 2);
	}

	protected int valueLeft() {
		return contentLeft() + BUTTON_WIDTH + GAP;
	}

	/** How wide the text next to a key may be on this screen. */
	public int valueWidth() {
		return Math.max(60, contentWidth() - BUTTON_WIDTH - GAP);
	}

	/** The top of the first row: under the tabs. */
	protected int rowsTop() {
		return HEADER + 4 + TAB_HEIGHT + 8;
	}

	protected int rowTop(int row) {
		return rowsTop() + row * ROW;
	}

	@Override
	protected void init() {
		int count = TABS.size();
		int gap = 4;
		int[] widths = tabWidths(this.width - MARGIN * 2 - gap * (count - 1));
		int total = gap * (count - 1);

		for (int width : widths) {
			total += width;
		}

		int left = (this.width - total) / 2;

		for (int i = 0; i < count; i++) {
			int index = i;
			addRenderableWidget(CrtButton.of(Component.translatable(TABS.get(i)), pressed -> {
				if (index != this.tab) {
					this.minecraft.gui.setScreen(tab(index, this.back));
				}
			}, left, HEADER + 4, widths[i], TAB_HEIGHT).selected(() -> index == this.tab));
			left += widths[i] + gap;
		}

		rows();
		addRenderableWidget(CrtButton.of(Component.translatable(DONE), pressed -> onClose(), this.width / 2 - 50, this.height - FOOTER - 22, 100, 18)
				.accent(Ui.AMBER));
	}

	/**
	 * The widths of the tabs in {@code room} points: equal (110 at most) when every name fits its tab, otherwise each as
	 * wide as its name needs and the rest shared out — a long name («Доступность», «Accessibility») is not cut on a narrow
	 * screen while a short one has room to spare.
	 */
	private static int[] tabWidths(int room) {
		int count = TABS.size();
		int[] needed = new int[count];
		int total = 0;
		int equal = Math.min(110, room / count);
		boolean fit = true;

		for (int i = 0; i < count; i++) {
			needed[i] = Ui.width(Component.translatable(TABS.get(i))) + 16;
			total += needed[i];
			fit &= needed[i] <= equal;
		}

		int[] widths = new int[count];

		for (int i = 0; i < count; i++) {
			widths[i] = fit ? equal : total <= room ? needed[i] + (room - total) / count : needed[i] * room / total;
		}

		return widths;
	}

	/** The keys of the tab: {@link #row} for each. */
	protected abstract void rows();

	/** A key of a row. */
	protected CrtButton row(int row, Component label, Button.OnPress press) {
		return addRenderableWidget(CrtButton.of(label, press, contentLeft(), rowTop(row) + (ROW - BUTTON_HEIGHT) / 2 - 1, BUTTON_WIDTH, BUTTON_HEIGHT));
	}

	/** The texts of the tab's values by their lang keys, and the lines each may take at full size. */
	protected abstract Map<String, Integer> valueTexts();

	/**
	 * The values of this tab that do not fit at full size in a language, given its texts by their keys: «key: 3 lines of 2»
	 * each, empty when all fit. The client test asks it for every language of the mod in its window, the narrowest a
	 * player has.
	 */
	public List<String> tight(Function<String, String> language) {
		List<String> tight = new ArrayList<>();

		for (Map.Entry<String, Integer> text : valueTexts().entrySet()) {
			String written = language.apply(text.getKey());

			if (written == null) {
				tight.add(text.getKey() + ": no text");
				continue;
			}

			// The longest a number gets: «100 %».
			Component shown = Component.literal(written.replace("%s", "100").replace("%%", "%"));
			int lines = Ui.split(shown, valueWidth()).size();

			if (lines > text.getValue()) {
				tight.add(text.getKey() + ": " + lines + " lines of " + text.getValue());
			}
		}

		return tight;
	}

	/** Helps build {@link #valueTexts}: every key with one number of lines. */
	protected static Map<String, Integer> texts(int lines, String... keys) {
		Map<String, Integer> texts = new LinkedHashMap<>();

		for (String key : keys) {
			texts.put(key, lines);
		}

		return texts;
	}

	/** The value of the setting in {@code row}, right of its key: in the middle of the row, in a line or two. */
	protected void value(GuiGraphicsExtractor graphics, Component text, int row, int color) {
		lines(graphics, text, rowTop(row), ROW - 2, VALUE_LINES, color);
	}

	/**
	 * A text right of the keys, in the middle of the {@code height} points under {@code y}: up to {@code rows} lines at
	 * full size; a text that needs more is written in small print — the next size at which the font stays sharp
	 * ({@link Ui#smaller()}: 2/3 on an interface of 3), as many lines of it as the place holds — so that it does not lose
	 * its end.
	 */
	protected void lines(GuiGraphicsExtractor graphics, Component text, int y, int height, int rows, int color) {
		int x = valueLeft();
		List<FormattedCharSequence> lines = Ui.split(text, valueWidth());

		if (lines.size() <= rows) {
			int first = y + (height - lines.size() * Ui.LINE) / 2 + 1;

			for (int i = 0; i < lines.size(); i++) {
				Ui.text(graphics, lines.get(i), x, first + i * Ui.LINE, color);
			}

			return;
		}

		float scale = Ui.smaller();
		lines = Ui.split(text, Math.round(valueWidth() / scale));
		int room = Math.max(rows, (int) (height / (Ui.LINE * scale)));
		int shown = Math.min(room, lines.size());
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y + Math.max(0, Math.round((height - shown * Ui.LINE * scale) / 2.0F)) + 1);
		pose.scale(scale, scale);

		for (int i = 0; i < shown; i++) {
			Ui.text(graphics, lines.get(i), 0, i * Ui.LINE, color);
		}

		pose.popMatrix();
	}

	/** A line of explanation under the rows, wrapped, if the screen has room for it. */
	protected void note(GuiGraphicsExtractor graphics, Component text, int row, int color) {
		Ui.paragraph(graphics, text, contentLeft(), rowTop(row) + 4, contentWidth(), color, this.height - FOOTER - 26);
	}

	@Override
	protected void extractPanels(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int rows = Math.max(1, rowCount());
		panel(graphics, contentLeft() - 6, rowsTop() - 5, contentWidth() + 12, rows * ROW + 8, null);
	}

	/** How many rows the tab has (its panel's height). */
	protected abstract int rowCount();

	@Override
	protected Component footer() {
		return Component.translatable("screen.polnoch.settings.footer");
	}

	/** An on/off value: its text, green when the setting helps, amber when it takes something away. */
	protected void toggle(GuiGraphicsExtractor graphics, int row, boolean on, String onKey, String offKey) {
		value(graphics, Component.translatable(on ? onKey : offKey), row, on ? Ui.GREEN : Ui.AMBER);
	}
}
