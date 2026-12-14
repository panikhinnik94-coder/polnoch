package dev.polnoch.client.ui;

import java.util.function.BooleanSupplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;

import dev.polnoch.client.sound.ClientSound;
import dev.polnoch.sound.Sfx;

/**
 * A button of the control room (stage 11): a key of a desk — dark glass, a thin frame, the label in the terminal font;
 * under the pointer the frame lights up and a «▸» shows; a pressed toggle («selected») keeps an amber bar on its left.
 * It is a {@link Button}, so the client test presses it by the text of its label like any button of the game.
 * Clicking it ticks a relay ({@code ui.mic}), not the game's own click.
 */
public class CrtButton extends Button {
	private int accent = Ui.INK;
	private BooleanSupplier selected = () -> false;
	private String icon;
	private boolean wrap;
	private Component tip;

	public CrtButton(int x, int y, int width, int height, Component message, OnPress onPress) {
		super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
	}

	public static CrtButton of(Component message, OnPress onPress, int x, int y, int width, int height) {
		return new CrtButton(x, y, width, height, message, onPress);
	}

	/** The colour of the label and the frame when it lights up. */
	public CrtButton accent(int color) {
		this.accent = color;
		return this;
	}

	/** Whether the button shows as chosen (a module, a tab, a habit). */
	public CrtButton selected(BooleanSupplier supplier) {
		this.selected = supplier;
		return this;
	}

	/** An icon left of the label (a name of {@code polnoch:ui/<name>}). */
	public CrtButton icon(String name) {
		this.icon = name;
		return this;
	}

	/** A label that does not fit goes on two lines, broken at a space (a key at least 20 high: a habit's card). */
	public CrtButton wrap() {
		this.wrap = true;
		return this;
	}

	/** What the key does, shown next to the pointer by the screen ({@link CrtScreen}) in the control room's look. */
	public CrtButton tooltip(Component text) {
		this.tip = text;
		return this;
	}

	public Component tip() {
		return this.tip;
	}

	public boolean isSelected() {
		return this.selected.getAsBoolean();
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int x = getX();
		int y = getY();
		int width = getWidth();
		int height = getHeight();
		boolean lit = this.active && isHoveredOrFocused();
		boolean chosen = isSelected();
		int glass = !this.active ? 0xC0050605 : lit ? 0xE0142019 : chosen ? 0xE0101A12 : 0xD8080D0A;
		graphics.fill(x, y, x + width, y + height, glass);
		Ui.scanlines(graphics, x + 1, y + 1, width - 2, height - 2, 0x18);
		int frame = !this.active ? Ui.BEZEL : lit ? this.accent : chosen ? Ui.AMBER : Ui.mix(Ui.BEZEL, Ui.CORNER, 0.45F);
		graphics.outline(x, y, width, height, frame);

		if (chosen) {
			graphics.fill(x + 1, y + 1, x + 3, y + height - 1, Ui.AMBER);
		}

		int color = !this.active ? Ui.FAINT : chosen ? Ui.mix(this.accent, Ui.AMBER, 0.55F) : lit ? this.accent : Ui.mix(this.accent, Ui.DIM, 0.25F);
		int left = x + (chosen ? 6 : 4);
		int right = x + width - 4;

		if (lit) {
			Ui.text(graphics, "▸", left, y + (height - 8) / 2, color);
			left += 7;
		}

		if (this.icon != null && width >= 40) {
			Ui.icon(graphics, this.icon, left, y + (height - Ui.ICON) / 2, color);
			left += Ui.ICON + 3;
		}

		int room = Math.max(6, right - left);
		Component[] lines = lines(room);
		// One line in the middle; two lines 9 apart, the block of their letters (16 points with the descender) in the middle.
		int lineTop = lines.length == 1 ? y + (height - 8) / 2 : y + (height - 16) / 2;

		for (int i = 0; i < lines.length; i++) {
			int labelWidth = Ui.width(lines[i]);
			int textX = this.icon == null && !lit ? Math.max(left, x + (width - labelWidth) / 2) : left;
			Ui.text(graphics, lines[i], textX, lineTop + i * 9, color);
		}
	}

	/** The label in one line, or in two broken at a space when it is too long and the key may wrap it. */
	private Component[] lines(int room) {
		Component message = getMessage();

		if (!this.wrap || getHeight() < 20 || Ui.width(message) <= room) {
			return new Component[] {Ui.fit(message, room)};
		}

		String text = message.getString();
		int split = -1;

		for (int space = text.indexOf(' '); space > 0; space = text.indexOf(' ', space + 1)) {
			if (Ui.width(text.substring(0, space)) > room) {
				break;
			}

			split = space;
		}

		if (split < 0) {
			return new Component[] {Ui.fit(message, room)};
		}

		return new Component[] {Ui.t(text.substring(0, split)), Ui.fit(Ui.t(text.substring(split + 1)), room)};
	}

	@Override
	public void playDownSound(SoundManager soundManager) {
		ClientSound.own(Minecraft.getInstance(), Sfx.UI_MIC, SoundSource.MASTER, 0.7F, 1.0F);
	}
}
