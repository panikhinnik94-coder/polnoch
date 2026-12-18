package dev.polnoch.client.ui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import dev.polnoch.Polnoch;

/**
 * The look of the interface (stage 11): the control room of the Institute — CRT monitors, a monospace dot-matrix font,
 * film grain. Every panel of the HUD and every screen draws through these helpers, so the whole interface shares one
 * palette, one font and one way of framing (docs/architecture/client.md, «Интерфейс»).
 *
 * <p>The font is {@code polnoch:terminal} (tools/gen_ui.py): every text the interface writes is styled with it here, so
 * the code that lays out a panel measures what it draws. A glyph the terminal does not have comes from the game's own
 * font. The icons are 9x9 white sprites ({@code polnoch:ui/<name>}), tinted by the colour they are drawn with.
 */
public final class Ui {
	public static final FontDescription FONT = new FontDescription.Resource(Polnoch.id("terminal"));
	public static final Identifier GRAIN = Polnoch.id("textures/gui/crt/grain.png");
	public static final int GRAIN_SIZE = 128;
	/** v0.6.3: the lines of a picture tube, one pixel wide, every odd row black ({@code tools/gen_ui.py}). */
	private static final Identifier SCANLINES = Polnoch.id("textures/gui/crt/scanlines.png");
	private static final int SCANLINES_HEIGHT = 512;
	public static final int ICON = 9;

	// --- The palette: phosphor on dark glass, a few signal colours -----------------------------------------------------

	/** Text: pale phosphor. */
	public static final int INK = 0xFFD2EBD6;
	/** Secondary text, labels. */
	public static final int DIM = 0xFF86A08D;
	/** What is off, closed, empty. */
	public static final int FAINT = 0xFF4C6052;
	/** The glass of a panel. */
	public static final int GLASS = 0xD8050907;
	/** The glass of a screen's panels (a little lighter than the screen's own background). */
	public static final int GLASS_SCREEN = 0xE00A100C;
	/** The line around a panel. */
	public static final int BEZEL = 0xFF27352C;
	/** The corner marks of a panel, like a viewfinder's. */
	public static final int CORNER = 0xFF6F9C7A;
	public static final int GREEN = 0xFF74E08E;
	public static final int AMBER = 0xFFF0B440;
	public static final int ORANGE = 0xFFE88A3A;
	public static final int RED = 0xFFE5483B;
	public static final int RED_DIM = 0xFF6E1D18;
	public static final int CYAN = 0xFF6CCFE0;
	public static final int VIOLET = 0xFFC08AE8;
	public static final int GOLD = 0xFFFFD75E;
	public static final int BLUE = 0xFF7FB8E6;

	/** Height of a line of the terminal font with its gap. */
	public static final int LINE = 10;

	private Ui() {
	}

	public static Font font() {
		return Minecraft.getInstance().font;
	}

	// --- Text in the terminal font ----------------------------------------------------------------------------------------

	/** The text in the terminal font (its arguments and siblings inherit it). */
	public static MutableComponent t(Component text) {
		return Component.empty().append(text).withStyle(style -> style.withFont(FONT));
	}

	public static MutableComponent t(String literal) {
		return Component.literal(literal).withStyle(style -> style.withFont(FONT));
	}

	/** A translated text in the terminal font. */
	public static MutableComponent tr(String key, Object... args) {
		return Component.translatable(key, args).withStyle(style -> style.withFont(FONT));
	}

	public static int width(Component text) {
		return font().width(t(text));
	}

	public static int width(String text) {
		return font().width(t(text));
	}

	public static void text(GuiGraphicsExtractor graphics, Component text, int x, int y, int color) {
		if (faint(color)) {
			return;
		}

		graphics.text(font(), t(text), x, y, color, true);
	}

	public static void flat(GuiGraphicsExtractor graphics, Component text, int x, int y, int color) {
		if (faint(color)) {
			return;
		}

		graphics.text(font(), t(text), x, y, color, false);
	}

	public static void text(GuiGraphicsExtractor graphics, String text, int x, int y, int color) {
		if (faint(color)) {
			return;
		}

		graphics.text(font(), t(text), x, y, color, true);
	}

	public static void text(GuiGraphicsExtractor graphics, FormattedCharSequence text, int x, int y, int color) {
		if (faint(color)) {
			return;
		}

		graphics.text(font(), text, x, y, color, true);
	}

	/** A text whose right end is at {@code right}. */
	public static void right(GuiGraphicsExtractor graphics, Component text, int right, int y, int color) {
		if (faint(color)) {
			return;
		}

		MutableComponent styled = t(text);
		graphics.text(font(), styled, right - font().width(styled), y, color, true);
	}

	/** A text centred on {@code x}. */
	public static void centered(GuiGraphicsExtractor graphics, Component text, int x, int y, int color) {
		if (faint(color)) {
			return;
		}

		MutableComponent styled = t(text);
		graphics.text(font(), styled, x - font().width(styled) / 2, y, color, true);
	}

	public static void centered(GuiGraphicsExtractor graphics, FormattedCharSequence text, int x, int y, int color) {
		if (faint(color)) {
			return;
		}

		graphics.text(font(), text, x - font().width(text) / 2, y, color, true);
	}

	/** The lines of a text wrapped to a width, in the terminal font. */
	public static List<FormattedCharSequence> split(Component text, int width) {
		return font().split(t(text), Math.max(12, width));
	}

	/**
	 * A text cut to a width: what does not fit becomes «…». Panels of the HUD never grow past the place they have, a
	 * long name is cut rather than pushed into the next panel.
	 */
	public static Component fit(Component text, int width) {
		MutableComponent styled = t(text);

		if (font().width(styled) <= width) {
			return styled;
		}

		String plain = styled.getString();

		for (int end = plain.length() - 1; end > 0; end--) {
			MutableComponent cut = t(plain.substring(0, end).stripTrailing() + "…");

			if (font().width(cut) <= width) {
				return cut;
			}
		}

		return t("…");
	}

	/**
	 * A text in at most {@code maxLines} lines broken at spaces: the first line {@code first} points wide, the others
	 * {@code rest}; what does not fit into the last line ends in «…». A word longer than a line is cut. The lines keep the
	 * text, not its colours: the caller colours them.
	 */
	public static List<Component> wrap(Component text, int first, int rest, int maxLines) {
		String[] words = text.getString().split(" ");
		List<Component> lines = new ArrayList<>();
		StringBuilder line = new StringBuilder();
		int index = 0;

		while (index < words.length && lines.size() < maxLines - 1) {
			int width = lines.isEmpty() ? first : rest;
			String candidate = line.isEmpty() ? words[index] : line + " " + words[index];

			if (width(candidate) <= width) {
				line = new StringBuilder(candidate);
				index++;
			} else if (line.isEmpty()) {
				lines.add(fit(t(words[index]), width));
				index++;
			} else {
				lines.add(t(line.toString()));
				line = new StringBuilder();
			}
		}

		StringBuilder last = new StringBuilder(line);

		for (; index < words.length; index++) {
			if (!last.isEmpty()) {
				last.append(' ');
			}

			last.append(words[index]);
		}

		if (!last.isEmpty() || lines.isEmpty()) {
			lines.add(fit(t(last.toString()), lines.isEmpty() ? first : rest));
		}

		return lines;
	}

	/**
	 * Draws a text wrapped to {@code width} from {@code y} down, not below {@code limit}: what has no room ends the last
	 * line in «…». Returns the y under it.
	 */
	public static int paragraph(GuiGraphicsExtractor graphics, Component text, int x, int y, int width, int color, int limit) {
		int room = (limit - y) / LINE;

		if (room <= 0) {
			return y;
		}

		for (Component line : wrap(text, width, width, room)) {
			text(graphics, line, x, y, color);
			y += LINE;
		}

		return y;
	}

	// --- Sizes of the picture ------------------------------------------------------------------------------------------------

	/** The interface scale of the window: how many pixels of the screen one point of the interface is. */
	public static int guiScale() {
		return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
	}

	/**
	 * The largest scale up to {@code wanted} at which the font's pixels stay whole pixels of the screen (a text drawn
	 * at 0.6 on an interface of 3 smears; at 2/3 it is sharp); never below one pixel of the screen per pixel of the font.
	 */
	public static float crisp(float wanted) {
		int scale = guiScale();
		return Math.max(1, (int) Math.floor(wanted * scale + 1.0E-4F)) / (float) scale;
	}

	/** The next sharp size below the full one: small print that is still read (2/3 on an interface of 3, 1/2 on 2). */
	public static float smaller() {
		int scale = guiScale();
		return scale <= 1 ? 0.5F : (scale - 1) / (float) scale;
	}

	// --- Panels -----------------------------------------------------------------------------------------------------------------

	/**
	 * A panel of the HUD: dark glass with scan lines and grain, a thin line around it and corner marks — a small monitor
	 * of the control room.
	 */
	public static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		panel(graphics, x, y, width, height, GLASS, CORNER);
	}

	/** A panel whose corners show a state: red when it is about danger, amber for a warning. */
	public static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int glass, int corners) {
		graphics.fill(x, y, x + width, y + height, UiSettings.contrast() ? 0xF4000000 : glass);
		scanlines(graphics, x + 1, y + 1, width - 2, height - 2, 0x22);
		grain(graphics, x + 1, y + 1, width - 2, height - 2, UiSettings.grain() ? 0x16 : 0);
		graphics.outline(x, y, width, height, BEZEL);
		corners(graphics, x, y, width, height, Math.min(5, Math.max(2, Math.min(width, height) / 4)), corners);
	}

	/** A small label on a panel's top edge, like a strip of tape on a device: «ЗАДАНИЕ». */
	public static void label(GuiGraphicsExtractor graphics, Component text, int x, int y, int color) {
		MutableComponent styled = t(text);
		int width = font().width(styled);
		graphics.fill(x - 2, y - 1, x + width + 2, y + 9, 0xF0050907);
		graphics.text(font(), styled, x, y, color, false);
	}

	/** Corner marks: an L in each corner of the rectangle, {@code arm} points long. */
	public static void corners(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int arm, int color) {
		int right = x + width;
		int bottom = y + height;
		graphics.fill(x, y, x + arm, y + 1, color);
		graphics.fill(x, y, x + 1, y + arm, color);
		graphics.fill(right - arm, y, right, y + 1, color);
		graphics.fill(right - 1, y, right, y + arm, color);
		graphics.fill(x, bottom - 1, x + arm, bottom, color);
		graphics.fill(x, bottom - arm, x + 1, bottom, color);
		graphics.fill(right - arm, bottom - 1, right, bottom, color);
		graphics.fill(right - 1, bottom - arm, right, bottom, color);
	}

	/**
	 * Every other row a little darker: the lines of a picture tube. v0.6.3 (Issue #24): one picture of the lines stretched
	 * across (a piece of 512 rows at most), not a fill a row — the game's GUI state looks for the elements each new one
	 * overlaps, and a screen of 270 rows cost 270 squared tests a frame. The rows are the same: every odd one from the top.
	 */
	public static void scanlines(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int alpha) {
		if (alpha <= 0 || width <= 0 || height <= 0 || !UiSettings.scanlines()) {
			return;
		}

		int color = alpha << 24 | 0xFFFFFF;

		for (int top = 0; top < height; top += SCANLINES_HEIGHT) {
			int rows = Math.min(SCANLINES_HEIGHT, height - top);
			graphics.blit(RenderPipelines.GUI_TEXTURED, SCANLINES, x, y + top, 0.0F, 0.0F, width, rows, 1, rows, 1, SCANLINES_HEIGHT, color);
		}
	}

	/**
	 * Film grain over a rectangle: the grey noise of {@link #GRAIN}, laid at a place that jumps fifteen times a second —
	 * the grain lives. {@code alpha} is how much of it shows (0–255).
	 */
	public static void grain(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int alpha) {
		if (alpha <= 0 || width <= 0 || height <= 0) {
			return;
		}

		long frame = System.currentTimeMillis() / 66L;
		int color = alpha << 24 | 0xFFFFFF;

		for (int ty = 0; ty < height; ty += GRAIN_SIZE) {
			for (int tx = 0; tx < width; tx += GRAIN_SIZE) {
				int w = Math.min(GRAIN_SIZE, width - tx);
				int h = Math.min(GRAIN_SIZE, height - ty);
				long hash = (frame * 0x9E3779B97F4A7C15L) ^ (tx * 0xC2B2AE3D27D4EB4FL) ^ (ty * 0x165667B19E3779F9L);
				hash ^= hash >>> 29;
				int u = w >= GRAIN_SIZE ? 0 : (int) Math.floorMod(hash, (long) (GRAIN_SIZE - w + 1));
				int v = h >= GRAIN_SIZE ? 0 : (int) Math.floorMod(hash >>> 17, (long) (GRAIN_SIZE - h + 1));
				graphics.blit(RenderPipelines.GUI_TEXTURED, GRAIN, x + tx, y + ty, u, v, w, h, GRAIN_SIZE, GRAIN_SIZE, color);
			}
		}
	}

	// --- Bars, meters, icons, keys --------------------------------------------------------------------------------------------

	/**
	 * A bar of a meter as a device draws it: lit segments of two points with a gap, the rest dark. {@code fill} is 0–1.
	 */
	public static void bar(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float fill, int color) {
		graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, 0xC0000000);
		int lit = Math.round(width * Math.clamp(fill, 0.0F, 1.0F));
		int off = withAlpha(color, 0.16F);

		for (int i = 0; i < width; i += 3) {
			int end = Math.min(x + i + 2, x + width);
			graphics.fill(x + i, y, end, y + height, i < lit ? color : off);
		}
	}

	/** A row of {@code count} boxes, the first {@code lit} of them lit: charges, stages, health. */
	public static void boxes(GuiGraphicsExtractor graphics, int x, int y, int count, int lit, int size, int color) {
		for (int i = 0; i < count; i++) {
			int left = x + i * (size + 2);
			graphics.fill(left, y, left + size, y + size, i < lit ? color : withAlpha(color, 0.18F));
		}
	}

	/** An icon of the interface, 9x9, in a colour. */
	public static void icon(GuiGraphicsExtractor graphics, String name, int x, int y, int color) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Polnoch.id("ui/" + name), x, y, ICON, ICON, color);
	}

	/** An icon drawn larger (twice for the screens: the pixels stay square). */
	public static void icon(GuiGraphicsExtractor graphics, String name, int x, int y, int size, int color) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Polnoch.id("ui/" + name), x, y, size, size, color);
	}

	/** A key in a small frame: «[R]». Returns its width. */
	public static int key(GuiGraphicsExtractor graphics, Component key, int x, int y, int color) {
		MutableComponent styled = t(key);
		int width = font().width(styled) + 4;
		graphics.fill(x, y - 1, x + width, y + 9, 0xB0000000);
		graphics.outline(x, y - 1, width, 10, withAlpha(color, 0.6F));
		graphics.text(font(), styled, x + 2, y, color, false);
		return width;
	}

	public static int keyWidth(Component key) {
		return width(key) + 4;
	}

	/**
	 * A hint centred on {@code cx}: «[ПКМ] открыть» — what is in the square brackets at its start is drawn as a key in a
	 * frame, the rest as text. Returns its width.
	 */
	/**
	 * A hint in at most {@code maxLines} lines, none wider than {@code maxWidth}: the key chip leads the first line, the
	 * words go on to the next ones. Returns how many lines it took (they go down from {@code y}).
	 */
	public static int hint(GuiGraphicsExtractor graphics, Component hint, int cx, int y, int color, int maxWidth, int maxLines) {
		String plain = hint.getString();
		int close = plain.startsWith("[") ? plain.indexOf(']') : -1;
		Component key = close > 1 ? Component.literal(plain.substring(1, close)) : null;
		Component text = Component.literal(close > 1 ? plain.substring(close + 1).strip() : plain);
		int keyWidth = key == null ? 0 : keyWidth(key) + 4;
		List<Component> lines = wrap(text, maxWidth - keyWidth, maxWidth, maxLines);

		for (int i = 0; i < lines.size(); i++) {
			int lineWidth = (i == 0 ? keyWidth : 0) + width(lines.get(i));
			int left = cx - lineWidth / 2;
			int lineY = y + i * LINE;
			graphics.fill(left - 3, lineY - (i == 0 ? 2 : 1), left + lineWidth + 3, lineY + 9, 0x90000000);

			if (i == 0 && key != null) {
				key(graphics, key, left, lineY, AMBER);
				left += keyWidth;
			}

			text(graphics, lines.get(i), left, lineY, color);
		}

		return lines.size();
	}

	/** How many lines {@link #hint(GuiGraphicsExtractor, Component, int, int, int, int, int)} takes for this hint. */
	public static int hintLines(Component hint, int maxWidth, int maxLines) {
		String plain = hint.getString();
		int close = plain.startsWith("[") ? plain.indexOf(']') : -1;
		int keyWidth = close > 1 ? keyWidth(Component.literal(plain.substring(1, close))) + 4 : 0;
		return wrap(Component.literal(close > 1 ? plain.substring(close + 1).strip() : plain), maxWidth - keyWidth, maxWidth, maxLines).size();
	}

	public static int hint(GuiGraphicsExtractor graphics, Component hint, int cx, int y, int color) {
		String plain = hint.getString();
		int close = plain.startsWith("[") ? plain.indexOf(']') : -1;

		if (close <= 1) {
			Component text = t(plain);
			int width = width(text);
			graphics.fill(cx - width / 2 - 3, y - 2, cx + width / 2 + 3, y + 9, 0x90000000);
			centered(graphics, text, cx, y, color);
			return width;
		}

		Component key = Component.literal(plain.substring(1, close));
		Component text = Component.literal(plain.substring(close + 1).strip());
		int keyWidth = keyWidth(key);
		int width = keyWidth + 4 + width(text);
		int left = cx - width / 2;
		graphics.fill(left - 3, y - 2, left + width + 3, y + 9, 0x90000000);
		key(graphics, key, left, y, AMBER);
		text(graphics, text, left + keyWidth + 4, y, color);
		return width;
	}

	// --- Colours ------------------------------------------------------------------------------------------------------------

	/**
	 * A colour too transparent to draw text with: the game reads a text colour without alpha as opaque, so a text
	 * fading out is not drawn at all at the end.
	 */
	public static boolean faint(int color) {
		return (color >>> 24) < 8;
	}

	public static int withAlpha(int color, float alpha) {
		int a = Math.clamp(Math.round(((color >>> 24) & 0xFF) * Math.clamp(alpha, 0.0F, 1.0F)), 0, 255);
		return a << 24 | (color & 0xFFFFFF);
	}

	/** Between two colours (alpha too). */
	public static int mix(int from, int to, float share) {
		float t = Math.clamp(share, 0.0F, 1.0F);
		int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
		int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
		int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
		int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
		return a << 24 | r << 16 | g << 8 | b;
	}

	/** On and off a few times a second (a warning lamp); the same on every frame of one moment. */
	public static boolean blink(long periodMillis) {
		return System.currentTimeMillis() / periodMillis % 2L == 0L;
	}
}
