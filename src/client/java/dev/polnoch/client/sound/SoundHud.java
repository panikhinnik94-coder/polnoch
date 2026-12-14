package dev.polnoch.client.sound;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix3x2fStack;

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
import dev.polnoch.client.hud.HudLayout;
import dev.polnoch.client.ui.Notices;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.sound.Mood;
import dev.polnoch.sound.SoundCue;

/**
 * The sound on the screen (stage 10):
 *
 * <ul>
 * <li><b>subtitles</b> of the voices ({@link ClientVoice}): «Санитар: Кто здесь?» for a voice with words, «[Громила
 *     ворчит]» for one without — a dark plate in the top right corner, under the plate «ЭФИР»: the transcript of the
 *     broadcast. Nothing of the HUD is there, so the hints under the crosshair and over the hotbar stay readable, and
 *     the game's own subtitles keep their corner at the bottom; the last second of a line fades;</li>
 * <li><b>the microphone</b>, while it is on in a round: a short meter right of the hotbar with a notch at the threshold
 *     — it turns orange while the enemies are being told of the player's voice;</li>
 * <li><b>«звуковая картина»</b>, the overlay of the sound (the debug mode, or its switch in the sound settings), in
 *     small print at the left edge: the mood and the tension the round sent, the layers of the music as bars, the last
 *     accent, the room and its reverberation, how the last sound of the world reached the ears, the last line, the
 *     microphone. It is how the sound is checked by eye — in the playtest and in the screenshots of the client
 *     test.</li>
 * </ul>
 */
public final class SoundHud {
	public static final Identifier ID = Polnoch.id("sound_hud");

	private static final int PLATE = 0xB0080808;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int SPEAKER = Ui.AMBER;
	private static final int BAR_BACK = 0x80303030;
	private static final int BAR = 0xFF7FD67F;
	private static final int BAR_HOT = 0xFFE08A5A;
	private static final int NOTCH = 0xFFFFFFFF;
	/** The top of the subtitles: under the plate «ЭФИР» of the top right corner. */
	private static final int SUBTITLES_TOP = 8;
	/** The lines of the subtitles are no narrower and no wider than this. */
	private static final int SUBTITLES_MIN = 100;
	private static final int SUBTITLES_MAX = 200;
	/** The overlay is drawn in small print. */
	private static final float PANEL_SCALE = 0.5F;
	/** The bottom of the overlay, from the bottom of the screen: over the lines of the gear. */
	private static final int PANEL_BOTTOM = 52;
	/** A layer of the music in the overlay: its name and its bar. */
	private static final int LAYER_LABEL = 66;
	private static final int LAYER_BAR = 40;

	private static boolean overlay;

	private SoundHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(SoundHud::extract));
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
			subtitles(graphics, minecraft);
		}

		if (!ClientTrialState.inRound()) {
			return;
		}

		// Stage 11: the microphone's meter is on the panel «ЗАМЕТНОСТЬ» in play (StealthHud); a player who watches has none.
		if (overlay || ClientDebugState.isEnabled()) {
			panel(graphics, minecraft.font);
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

	/** How wide a line of the subtitles may be on a screen this wide: the right half, clear of the crosshair's column. */
	public static int subtitlesWidth(int guiWidth) {
		// Stage 11: clear of the notices under the compass too (dev.polnoch.client.ui.Notices).
		return Math.clamp(guiWidth / 2 - Notices.width(guiWidth) / 2 - 22, SUBTITLES_MIN, SUBTITLES_MAX);
	}

	private static void subtitles(GuiGraphicsExtractor graphics, Minecraft minecraft) {
		List<ClientVoice.Subtitle> subtitles = ClientVoice.subtitles();

		if (subtitles.isEmpty()) {
			return;
		}

		int width = subtitlesWidth(graphics.guiWidth());
		List<FormattedCharSequence> lines = new ArrayList<>();
		List<Integer> alphas = new ArrayList<>();
		List<Boolean> firsts = new ArrayList<>();

		for (ClientVoice.Subtitle subtitle : subtitles) {
			long left = subtitle.until() - ClientVoice.ticks();
			int alpha = (int) Math.clamp(left * 255L / 16L, 40L, 255L);
			boolean first = true;

			for (FormattedCharSequence line : Ui.split(line(subtitle), width)) {
				lines.add(line);
				alphas.add(alpha);
				firsts.add(first);
				first = false;
			}
		}

		int step = Ui.LINE + 1;
		int widest = 0;

		for (FormattedCharSequence line : lines) {
			widest = Math.max(widest, minecraft.font.width(line));
		}

		// Stage 11: at the right edge under the top right column («ЭФИР», the team).
		int top = Math.max(SUBTITLES_TOP, HudLayout.rightBottom() + 6);
		int right = graphics.guiWidth() - 6;
		int left = right - widest - 12;
		Ui.panel(graphics, left, top, right - left, lines.size() * step + 6, Ui.GLASS, Ui.CORNER);

		for (int i = 0; i < lines.size(); i++) {
			int y = top + 4 + i * step;

			if (firsts.get(i)) {
				// A mark at the first line of each voice: two lines of one speaker are not two speakers.
				graphics.fill(left + 2, y - 1, left + 4, y + 8, SPEAKER);
			}

			Ui.text(graphics, lines.get(i), left + 7, y, alphas.get(i) << 24 | 0xFFFFFF);
		}
	}

	// --- The microphone ---------------------------------------------------------------------------------

	/** A meter: a bar of {@code value} with a notch at {@code threshold}, both 0–1. */
	public static void meter(GuiGraphicsExtractor graphics, int x, int y, int width, int height, float value, float threshold, boolean hot) {
		graphics.fill(x, y, x + width, y + height, BAR_BACK);
		graphics.fill(x, y, x + Math.round(width * Math.clamp(value, 0.0F, 1.0F)), y + height, hot ? BAR_HOT : BAR);
		int notch = x + Math.round(width * Math.clamp(threshold, 0.0F, 1.0F));
		graphics.fill(notch, y - 1, notch + 1, y + height + 1, NOTCH);
	}

	// --- The overlay ------------------------------------------------------------------------------------

	/** The colour of a mood in the overlay: the calmer, the greener. */
	private static int moodColor(Mood mood) {
		return switch (mood) {
			case CALM -> 0xFF7FD67F;
			case TENSION -> 0xFFE8C547;
			case SEARCH -> 0xFFE8A547;
			case CHASE, GRABBED -> 0xFFE0533D;
			case DOWNED -> 0xFFA0A0A0;
		};
	}

	/** The lines of the overlay under the bars of the music, each with its colour. */
	static List<Component> report() {
		List<Component> lines = new ArrayList<>();
		SoundCue cue = MusicDirector.lastCue();
		lines.add(cue == null ? Component.translatable("hud.polnoch.sound.cue.none")
				: Component.translatable("hud.polnoch.sound.cue", Component.translatable("hud.polnoch.sound.cue." + cue.id()), MusicDirector.sinceCue() / 20));
		String room = ClientAcoustics.room();
		lines.add(Component.translatable("hud.polnoch.sound.room", Component.translatable("hud.polnoch.sound.reverb." + ClientAcoustics.reverb()),
				room.isEmpty() ? Component.translatable("hud.polnoch.sound.room.none") : Component.literal(room.startsWith("room_") ? room.substring(5) : room)));
		lines.add(Component.translatable("hud.polnoch.sound.acoustics", Component.translatable("hud.polnoch.sound.effects."
				+ ClientAcoustics.effects().replace(' ', '_')), ClientAcoustics.started()));
		lines.add(Component.translatable("hud.polnoch.sound.through", ClientAcoustics.bent(), ClientAcoustics.muffled()));
		// The last sound of the world in this round, always in two lines: the panel does not jump when the first one comes.
		ClientAcoustics.last().ifPresentOrElse(heard -> {
			// Which sound it was: the mod's by its name in the catalog, the game's own by its full name.
			String name = heard.sound().getNamespace().equals(Polnoch.MOD_ID) ? heard.sound().getPath() : heard.sound().toString();

			if (heard.cost() < 1000.0) {
				lines.add(Component.translatable("hud.polnoch.sound.last", name, String.format(Locale.ROOT, "%.1f", heard.cost()),
						String.format(Locale.ROOT, "%.1f", heard.direct())));
				lines.add(Component.translatable("hud.polnoch.sound.last.detail", heard.portals(), Math.round(heard.gainHf() * 100.0F)));
			} else {
				lines.add(Component.translatable("hud.polnoch.sound.last.name", name));
				lines.add(Component.translatable("hud.polnoch.sound.last.unheard", String.format(Locale.ROOT, "%.1f", heard.direct())));
			}
		}, () -> {
			lines.add(Component.translatable("hud.polnoch.sound.last.name", "—"));
			lines.add(Component.translatable("hud.polnoch.sound.last.none"));
		});
		List<String> said = ClientVoice.heard();
		lines.add(Component.translatable("hud.polnoch.sound.voice", said.isEmpty() ? "—" : said.getLast()));

		if (SoundSettings.microphone()) {
			lines.add(Component.translatable("hud.polnoch.sound.mic.state", Component.translatable("hud.polnoch.sound.mic." + MicInput.status()),
					Math.round(MicInput.level() * 100.0F), Math.round(SoundSettings.threshold() * 100.0F)));
		}

		return lines;
	}

	private static void panel(GuiGraphicsExtractor graphics, Font font) {
		int step = font.lineHeight + 1;
		Mood mood = MusicDirector.mood();
		Component title = Component.translatable(MusicDirector.on() ? "hud.polnoch.sound.title" : "hud.polnoch.sound.title.off");
		Component state = Component.translatable("hud.polnoch.sound.mood", Component.translatable("hud.polnoch.sound.mood." + mood.id()),
				Math.round(MusicDirector.tension() * 100.0F));
		List<Component> lines = report();
		MusicDirector.Layer[] layers = MusicDirector.Layer.values();
		int layerRows = (layers.length + 1) / 2;
		int column = LAYER_LABEL + LAYER_BAR + 8;
		int width = Math.max(column * 2, Math.max(font.width(title), font.width(state)));

		for (Component line : lines) {
			width = Math.max(width, font.width(line));
		}

		width += 10;
		int height = 6 + (2 + layerRows + lines.size()) * step + 2;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		// Stage 11: under the left column of the HUD; on a screen too low for it there, in the right column.
		float shown = height * PANEL_SCALE;
		float top = HudLayout.leftBottom() + 6;
		float limit = graphics.guiHeight() - PANEL_BOTTOM - 26;
		float panelX = 6;

		if (top + shown > limit) {
			top = Math.max(40.0F, limit - shown);
			panelX = graphics.guiWidth() - 6 - width * PANEL_SCALE;
		}

		pose.translate(panelX, top);
		pose.scale(PANEL_SCALE, PANEL_SCALE);
		graphics.fill(0, 0, width, height, PLATE);
		graphics.fill(0, 0, 2, height, moodColor(mood));
		int row = 4;
		graphics.text(font, title, 6, row, SPEAKER, true);
		row += step;
		graphics.text(font, state, 6, row, moodColor(mood), true);
		row += step;

		// The layers of the music, two in a row: how loud each is now, and a notch where it is going.
		for (int i = 0; i < layers.length; i++) {
			MusicDirector.Layer layer = layers[i];
			int x = 6 + (i % 2) * column;
			int y = row + (i / 2) * step;
			boolean leading = MusicDirector.on() && MusicDirector.leading() == layer && MusicDirector.gain(layer) > 0.01F;
			graphics.text(font, Component.translatable("hud.polnoch.sound.layer." + layer.id()), x, y, leading ? TEXT : MUTED, true);
			meter(graphics, x + LAYER_LABEL, y + 2, LAYER_BAR, 4, MusicDirector.gain(layer), MusicDirector.target(layer), leading);
		}

		row += layerRows * step;

		for (Component line : lines) {
			graphics.text(font, line, 6, row, TEXT, true);
			row += step;
		}

		pose.popMatrix();
	}
}
