package dev.polnoch.client.ui;

import java.time.LocalTime;
import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/**
 * A screen of the control room (stage 11): the picture of a monitor — the world dim behind dark glass with scan lines
 * and grain, darker corners, a header strip (the Institute's mark on the left, the title in the middle, the clock on
 * the right) and a footer strip for the keys. It switches on like a picture tube: a bright line opens into the picture
 * in a fifth of a second.
 *
 * <p>Subclasses lay out their buttons in {@code init} inside {@link #contentLeft()}/{@link #contentWidth()} between
 * {@link #top()} and {@link #bottom()}; draw their panels under the buttons in {@link #extractPanels} and their texts over
 * them in {@link #extractForeground}. The screens never pause the game: in a round the world goes on.
 */
public abstract class CrtScreen extends Screen {
	/** The header and footer strips. */
	public static final int HEADER = 20;
	public static final int FOOTER = 16;
	/** The widest the content gets on a large screen: the eye reads a column, not a corridor. */
	public static final int MAX_CONTENT = 480;
	public static final int MARGIN = 8;
	/** The picture tube switches on in this many milliseconds. */
	private static final long POWER_ON = 200L;

	protected final Screen parent;
	private long openedAt = System.currentTimeMillis();

	protected CrtScreen(Component title, Screen parent) {
		super(Ui.t(title));
		this.parent = parent;
	}

	@Override
	public void added() {
		super.added();
		this.openedAt = System.currentTimeMillis();
	}

	protected int contentWidth() {
		return Math.min(MAX_CONTENT, this.width - MARGIN * 2);
	}

	protected int contentLeft() {
		return (this.width - contentWidth()) / 2;
	}

	protected int contentRight() {
		return contentLeft() + contentWidth();
	}

	/** Under the header. */
	protected int top() {
		return HEADER + 6;
	}

	/** Above the footer. */
	protected int bottom() {
		return this.height - FOOTER - 4;
	}

	/** The line in the footer: what the keys do here (empty for none). */
	protected Component footer() {
		return Component.translatable("screen.polnoch.crt.footer");
	}

	/** The small mark left in the header. */
	protected Component mark() {
		return Component.translatable("screen.polnoch.crt.mark");
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int w = this.width;
		int h = this.height;
		// The world shows dimly through the glass (the HUD under the screen hardly at all).
		graphics.fill(0, 0, w, h, UiSettings.contrast() ? 0xF6000000 : 0xEC030604);
		Ui.scanlines(graphics, 0, 0, w, h, 0x26);
		Ui.grain(graphics, 0, 0, w, h, UiSettings.grain() ? 0x12 : 0);
		// The corners of the tube are darker.
		int band = Math.max(12, h / 8);
		graphics.fillGradient(0, 0, w, band, 0x90000000, 0x00000000);
		graphics.fillGradient(0, h - band, w, h, 0x00000000, 0x90000000);

		for (int i = 0; i < 6; i++) {
			int alpha = 0x60 * (6 - i) / 6;
			int strip = Math.max(2, w / 80);
			graphics.fill(i * strip, 0, (i + 1) * strip, h, alpha << 24);
			graphics.fill(w - (i + 1) * strip, 0, w - i * strip, h, alpha << 24);
		}

		header(graphics);
		footerStrip(graphics);
		extractPanels(graphics, mouseX, mouseY, partialTick);
	}

	private void header(GuiGraphicsExtractor graphics) {
		graphics.fill(0, 0, this.width, HEADER, 0xE8050907);
		graphics.fill(0, HEADER - 1, this.width, HEADER, Ui.BEZEL);
		graphics.fill(0, HEADER - 2, this.width, HEADER - 1, Ui.withAlpha(Ui.AMBER, 0.25F));
		int y = (HEADER - 8) / 2;
		LocalTime now = LocalTime.now();
		// The clock of the control room: the Institute keeps the hours of midnight.
		Component clock = Component.literal(String.format("%02d:%02d", now.getHour(), now.getMinute()));
		int clockLeft = this.width - 8 - Ui.width(clock);
		Ui.icon(graphics, "trial", 6, y, Ui.RED);
		Ui.right(graphics, clock, this.width - 8, y + 1, Ui.DIM);
		// The title in the middle; the mark left of it only where it fits, and a long title moves left, never over the clock.
		int titleWidth = Ui.width(this.title);
		int titleLeft = this.width / 2 - titleWidth / 2;

		if (titleLeft < 18 || titleLeft + titleWidth > clockLeft - 8) {
			Ui.text(graphics, Ui.fit(this.title, clockLeft - 8 - 18), 18, y + 1, Ui.AMBER);
			return;
		}

		Ui.text(graphics, this.title, titleLeft, y + 1, Ui.AMBER);
		int markRoom = titleLeft - 10 - 18;

		if (markRoom >= Math.min(60, Ui.width(mark()))) {
			Ui.text(graphics, Ui.fit(mark(), markRoom), 18, y + 1, Ui.DIM);
		}
	}

	private void footerStrip(GuiGraphicsExtractor graphics) {
		int top = this.height - FOOTER;
		graphics.fill(0, top, this.width, this.height, 0xE8050907);
		graphics.fill(0, top, this.width, top + 1, Ui.BEZEL);
		Component line = footer();

		if (!line.getString().isEmpty()) {
			Ui.centered(graphics, Ui.fit(line, this.width - 16), this.width / 2, top + (FOOTER - 8) / 2 + 1, Ui.FAINT);
		}
	}

	/** Panels of the screen, under its buttons. */
	protected void extractPanels(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
	}

	/** Texts and marks of the screen, over its buttons. */
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
	}

	@Override
	public final void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		extractForeground(graphics, mouseX, mouseY, partialTick);
		tooltip(graphics, mouseX, mouseY);
		powerOn(graphics);
	}

	/**
	 * What the key under the pointer does: a small panel of the control room next to the pointer (not the game's purple
	 * tooltip), over everything else on the screen.
	 */
	private void tooltip(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		for (GuiEventListener child : children()) {
			if (!(child instanceof CrtButton button) || !button.isHovered() || button.tip() == null) {
				continue;
			}

			int maxWidth = Math.min(200, this.width - 16);
			List<FormattedCharSequence> lines = Ui.split(button.tip(), maxWidth - 10);
			int width = 10;

			for (FormattedCharSequence line : lines) {
				width = Math.max(width, Ui.font().width(line) + 10);
			}

			int height = lines.size() * Ui.LINE + 6;
			int x = Math.min(mouseX + 10, this.width - width - 4);
			int y = mouseY + 12 + height > this.height - 4 ? mouseY - height - 4 : mouseY + 12;
			graphics.nextStratum();
			Ui.panel(graphics, x, y, width, height, 0xF0050907, Ui.AMBER);

			for (int i = 0; i < lines.size(); i++) {
				Ui.text(graphics, lines.get(i), x + 5, y + 4 + i * Ui.LINE, Ui.INK);
			}

			return;
		}
	}

	/** The picture tube switches on: a bright line in the middle opens up into the picture. */
	private void powerOn(GuiGraphicsExtractor graphics) {
		long age = System.currentTimeMillis() - this.openedAt;

		if (age >= POWER_ON || age < 0) {
			return;
		}

		float open = age / (float) POWER_ON;
		int middle = this.height / 2;
		int half = Math.round(this.height / 2.0F * open);
		graphics.fill(0, 0, this.width, middle - half, 0xFF000000);
		graphics.fill(0, middle + half, this.width, this.height, 0xFF000000);
		int glow = Ui.withAlpha(0xFFE8FFE8, 1.0F - open);
		graphics.fill(0, middle - half - 1, this.width, middle - half + 1, glow);
		graphics.fill(0, middle + half - 1, this.width, middle + half + 1, glow);
	}

	/** A panel of a screen with its label on the top edge. */
	protected static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, Component label) {
		Ui.panel(graphics, x, y, width, height, Ui.GLASS_SCREEN, Ui.CORNER);

		if (label != null) {
			Ui.label(graphics, label, x + 6, y - 4, Ui.DIM);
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
