package dev.polnoch.client.sound;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.sound.SoundCue;

/**
 * The sound on the screen (stage 10):
 *
 * <ul>
 * <li><b>subtitles</b> of the voices ({@link ClientVoice}): «Санитар: Кто здесь?» for a voice with words, «[Громила
 *     ворчит]» for one without, in a dark plate over the hotbar's messages; the last second of a line fades;</li>
 * <li><b>the microphone</b>, while it is on in a round: a short meter in the bottom left corner with a notch at the
 *     threshold — it turns orange while the enemies are being told of the player's voice;</li>
 * <li><b>«звуковая картина»</b>, the overlay of the sound (the debug mode, or its switch in the sound settings): the
 *     mood and the tension the round sent, the layers of the music as bars, the last accent, the room and its
 *     reverberation, how the last sound of the world reached the ears. It is how the sound is checked by eye — in the
 *     playtest and in the screenshots of the client test.</li>
 * </ul>
 */
public final class SoundHud {
	public static final Identifier ID = Polnoch.id("sound_hud");

	private static final int PLATE = 0xB0080808;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int SPEAKER = 0xFFE8C547;
	private static final int BAR_BACK = 0x80303030;
	private static final int BAR = 0xFF7FD67F;
	private static final int BAR_HOT = 0xFFE08A5A;
	private static final int NOTCH = 0xFFFFFFFF;
	/** The bottom of the subtitles, from the bottom of the screen: over the messages of the hotbar and the hints. */
	private static final int SUBTITLES_BOTTOM = 96;
	private static final int SUBTITLES_WIDTH = 300;
	private static final int PANEL_WIDTH = 176;

	private static boolean overlay;

	private SoundHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, SoundHud::extract);
	}

	/** Whether the overlay of the sound is asked for by its switch (the debug mode shows it too). */
	public static boolean overlay() {
		return overlay;
	}

	public static void setOverlay(boolean on) {
		overlay = on;
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player == null) {
			return;
		}

		if (SoundSettings.subtitles()) {
			subtitles(graphics, minecraft.font);
		}

		if (!ClientTrialState.inRound()) {
			return;
		}

		if (SoundSettings.microphone()) {
			microphone(graphics, minecraft.font);
		}

		if (overlay || ClientDebugState.isEnabled()) {
			panel(graphics, minecraft);
		}
	}

	// --- Subtitles --------------------------------------------------------------------------------------

	/** The text of a subtitle: «Speaker: words», or «[what the voice does]». */
	public static Component line(ClientVoice.Subtitle subtitle) {
		if (subtitle.speaker() == null) {
			return Component.literal("[").append(subtitle.text()).append("]").withStyle(ChatFormatting.ITALIC);
		}

		// Gold for a voice of the broadcast, red for an enemy: who speaks is seen before it is read.
		MutableComponent name = subtitle.speaker().copy().withStyle(subtitle.entity() >= 0 ? ChatFormatting.RED : ChatFormatting.GOLD);
		return name.append(Component.literal(": ").withStyle(ChatFormatting.GRAY)).append(subtitle.text().copy().withStyle(ChatFormatting.WHITE));
	}

	private static void subtitles(GuiGraphicsExtractor graphics, Font font) {
		List<ClientVoice.Subtitle> subtitles = ClientVoice.subtitles();

		if (subtitles.isEmpty()) {
			return;
		}

		int width = Math.min(SUBTITLES_WIDTH, graphics.guiWidth() - 40);
		List<FormattedCharSequence> lines = new ArrayList<>();
		List<Integer> alphas = new ArrayList<>();

		for (ClientVoice.Subtitle subtitle : subtitles) {
			long left = subtitle.until() - ClientVoice.ticks();
			int alpha = (int) Math.clamp(left * 255L / 16L, 40L, 255L);

			for (FormattedCharSequence line : font.split(line(subtitle), width)) {
				lines.add(line);
				alphas.add(alpha);
			}
		}

		int step = font.lineHeight + 2;
		int widest = 0;

		for (FormattedCharSequence line : lines) {
			widest = Math.max(widest, font.width(line));
		}

		int bottom = graphics.guiHeight() - SUBTITLES_BOTTOM;
		int top = bottom - lines.size() * step;
		int middle = graphics.guiWidth() / 2;
		graphics.fill(middle - widest / 2 - 5, top - 3, middle + widest / 2 + 5, bottom + 1, PLATE);

		for (int i = 0; i < lines.size(); i++) {
			graphics.centeredText(font, lines.get(i), middle, top + i * step, alphas.get(i) << 24 | 0xFFFFFF);
		}
	}

	// --- The microphone ---------------------------------------------------------------------------------

	private static void microphone(GuiGraphicsExtractor graphics, Font font) {
		int x = 6;
		int y = graphics.guiHeight() - 14;
		int width = 54;
		boolean heard = MicInput.heard();
		Component label = Component.translatable(heard ? "hud.polnoch.sound.mic.heard" : "hud.polnoch.sound.mic");
		graphics.text(font, label, x, y - font.lineHeight - 1, heard ? BAR_HOT : MUTED, true);
		meter(graphics, x, y, width, 4, MicInput.level(), SoundSettings.threshold(), heard);
	}

	/** A meter: a bar of {@code value} with a notch at {@code threshold}, both 0–1. */
	static void meter(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float value, float threshold, boolean hot) {
		graphics.fill(x, y, x + width, y + height, BAR_BACK);
		graphics.fill(x, y, x + Math.round(width * Math.clamp(value, 0.0F, 1.0F)), y + height, hot ? BAR_HOT : BAR);
		int notch = x + Math.round(width * Math.clamp(threshold, 0.0F, 1.0F));
		graphics.fill(notch, y - 1, notch + 1, y + height + 1, NOTCH);
	}

	// --- The overlay ------------------------------------------------------------------------------------

	private static void panel(GuiGraphicsExtractor graphics, Minecraft minecraft) {
		Font font = minecraft.font;
		int step = font.lineHeight + 1;
		List<Component> lines = new ArrayList<>();
		lines.add(Component.translatable("hud.polnoch.sound.mood", Component.translatable("hud.polnoch.sound.mood." + MusicDirector.mood().id()),
				Math.round(MusicDirector.tension() * 100.0F)));
		SoundCue cue = MusicDirector.lastCue();
		lines.add(cue == null ? Component.translatable("hud.polnoch.sound.cue.none")
				: Component.translatable("hud.polnoch.sound.cue", Component.translatable("hud.polnoch.sound.cue." + cue.id()), MusicDirector.sinceCue() / 20));
		String room = ClientAcoustics.room();
		lines.add(Component.translatable("hud.polnoch.sound.room", room.isEmpty() ? Component.translatable("hud.polnoch.sound.room.none")
				: Component.literal(room), Component.translatable("hud.polnoch.sound.reverb." + ClientAcoustics.reverb())));
		lines.add(Component.translatable("hud.polnoch.sound.acoustics", Component.translatable("hud.polnoch.sound.effects."
				+ ClientAcoustics.effects().replace(' ', '_')), ClientAcoustics.started(), ClientAcoustics.bent(), ClientAcoustics.muffled()));
		ClientAcoustics.last().ifPresent(heard -> lines.add(heard.cost() < 1000.0
				? Component.translatable("hud.polnoch.sound.last", String.format("%.1f", heard.cost()), String.format("%.1f", heard.direct()),
						heard.portals(), Math.round(heard.gainHf() * 100.0F))
				: Component.translatable("hud.polnoch.sound.last.unheard", String.format("%.1f", heard.direct()))));
		List<String> said = ClientVoice.heard();
		lines.add(Component.translatable("hud.polnoch.sound.voice", said.isEmpty() ? "—" : said.getLast(), ClientVoice.lines()));

		if (SoundSettings.microphone()) {
			lines.add(Component.translatable("hud.polnoch.sound.mic.state", Component.translatable("hud.polnoch.sound.mic." + MicInput.status()),
					Math.round(MicInput.level() * 100.0F), Math.round(SoundSettings.threshold() * 100.0F)));
		}

		MusicDirector.Layer[] layers = MusicDirector.Layer.values();
		int height = 6 + (1 + layers.length + lines.size()) * step + 2;
		int x = 4;
		int y = Math.max(4, graphics.guiHeight() / 2 - height / 2);
		graphics.fill(x, y, x + PANEL_WIDTH, y + height, PLATE);
		int row = y + 4;
		graphics.text(font, Component.translatable(MusicDirector.on() ? "hud.polnoch.sound.title" : "hud.polnoch.sound.title.off"), x + 4, row, SPEAKER, true);
		row += step;

		for (MusicDirector.Layer layer : layers) {
			boolean leading = MusicDirector.on() && MusicDirector.leading() == layer && MusicDirector.gain(layer) > 0.01F;
			graphics.text(font, Component.translatable("hud.polnoch.sound.layer." + layer.id()), x + 4, row, leading ? TEXT : MUTED, true);
			meter(graphics, x + 78, row + 2, PANEL_WIDTH - 86, 4, MusicDirector.gain(layer), MusicDirector.target(layer), leading);
			row += step;
		}

		for (Component line : lines) {
			graphics.text(font, font.split(line, PANEL_WIDTH - 8).getFirst(), x + 4, row, TEXT, true);
			row += step;
		}
	}
}
