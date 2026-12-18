package dev.polnoch.client.ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.hud.HudLayout;
import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.client.hud.VanillaHud;
import dev.polnoch.client.sound.SoundSettings;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.RoundState;

/**
 * The notices of the control room (stage 11). In a round everything the game would put on the action bar, as a title
 * or nowhere at all comes here:
 *
 * <ul>
 * <li><b>cards</b> under the compass — a task done, a new task, a new stage, a teammate down, helped up, out or gone
 *     through the exit (the client sees these in the trial panel the server sends and compares it with the last one), and
 *     the tutorial hints ({@link Hints}); three at most, the newest on top, each for a few seconds;</li>
 * <li><b>the line above the kit</b>: the action bar of the round («Заперто с той стороны», «Найдено: бинт ×1») —
 *     captured from the game's own action bar while the player is in a round; since v0.6.2 what a poster, a note or a plan
 *     says too (up to six lines, for as long as it takes to read);</li>
 * <li><b>the title card</b> at the top of the middle, over the cards: the titles of the round (the briefing, the
 *     finale), captured the same way, as large as the middle has room for.</li>
 * </ul>
 * Everything here stands in the middle column of the HUD and takes the width it has at its height
 * ({@code HudLayout.centerRoom}). Outside a round the game shows its action bar and titles as always.
 */
public final class Notices {
	public static final Identifier ID = Polnoch.id("notices");
	public static final int MAX_CARDS = 3;
	private static final long CARD_MILLIS = 5000L;
	private static final long HINT_MILLIS = 9000L;
	private static final long ACTION_MILLIS = 2600L;
	private static final long ACTION_LONGEST = 14000L;
	private static final long TITLE_MILLIS = 4500L;
	/** Lines of a card's text, and of a hint's; of the line above the kit. */
	private static final int CARD_LINES = 3;
	private static final int HINT_LINES = 6;
	private static final int ACTION_LINES = 6;

	/** A card: an icon in a colour, a title, a text, since when and for how long. */
	public record Card(String icon, int color, Component title, Component text, long shownAt, long millis) {
	}

	private static final Deque<Card> CARDS = new ArrayDeque<>();
	private static Component action = Component.empty();
	private static long actionAt;
	private static long actionMillis = ACTION_MILLIS;
	private static Component title;
	private static Component subtitle;
	private static Component pendingSubtitle;
	private static long titleAt;
	private static TrialHudPayload last = TrialHudPayload.HIDDEN;
	private static final List<String> SHOWN = new ArrayList<>();

	private Notices() {
	}

	public static void init() {
		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
			if (overlay && capturing()) {
				actionBar(message);
				return false;
			}

			// v0.6.2 (Issue #22): what the middle of the screen already says is not written into the chat of the corner a
			// second time in play — the broadcast's lines are in the subtitles (with the subtitles off, they come to the chat
			// as before), a mate who got out is a card.
			if (!overlay && capturing() && VanillaHud.inPlay() && shownElsewhere(message)) {
				return false;
			}

			return true;
		});
		ClientReceiveMessageEvents.ALLOW_TITLE.register(text -> {
			if (capturing()) {
				showTitle(text, pendingSubtitle);
				pendingSubtitle = null;
				return false;
			}

			return true;
		});
		ClientReceiveMessageEvents.ALLOW_SUBTITLE.register(text -> {
			if (capturing()) {
				pendingSubtitle = text;
				return false;
			}

			return true;
		});
		ClientReceiveMessageEvents.CLEAR_TITLES.register(resetTimes -> title = null);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> clear());
		ClientTickEvents.END_CLIENT_TICK.register(client -> compare(ClientTrialState.hud()));
	}

	/** The cards, the line and the title on the screen: after the panels of the edges, which say where they end. */
	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(Notices::extract));
	}

	/**
	 * Whether a message of the chat says what the HUD shows in play anyway: a line said aloud — «Ведущий: …»
	 * ({@code RoundSound.chat}) — while the subtitles are on, or a mate who got out (the card «ТОВАРИЩ ВЫБРАЛСЯ»).
	 */
	static boolean shownElsewhere(Component message) {
		if (!(message.getContents() instanceof TranslatableContents contents)) {
			return false;
		}

		return switch (contents.getKey()) {
			case "message.polnoch.said" -> SoundSettings.subtitles();
			case "message.polnoch.trial.escaped" -> true;
			default -> false;
		};
	}

	/** In a round, the action bar and the titles are the control room's. */
	private static boolean capturing() {
		return ClientTrialState.inRound();
	}

	private static void clear() {
		CARDS.clear();
		action = Component.empty();
		title = null;
		pendingSubtitle = null;
		last = TrialHudPayload.HIDDEN;
		SHOWN.clear();
	}

	// --- What comes in -----------------------------------------------------------------------------------------------

	/** A card under the compass. */
	public static void card(String icon, int color, Component cardTitle, Component text) {
		push(new Card(icon, color, cardTitle, text, System.currentTimeMillis(), CARD_MILLIS));
	}

	/** A tutorial hint (a longer card in the hint's colour). */
	public static void hint(Component text) {
		push(new Card("hint", Ui.CYAN, Component.translatable("hud.polnoch.notice.hint"), text, System.currentTimeMillis(), HINT_MILLIS));
	}

	private static void push(Card card) {
		synchronized (CARDS) {
			CARDS.addFirst(card);

			while (CARDS.size() > MAX_CARDS) {
				CARDS.removeLast();
			}
		}

		SHOWN.add(card.title().getString() + ": " + card.text().getString());

		if (SHOWN.size() > 32) {
			SHOWN.removeFirst();
		}
	}

	/** Takes the cards, the line above the kit and the title card off the screen (the client test, before a frame). */
	public static void dismiss() {
		synchronized (CARDS) {
			CARDS.clear();
		}

		action = Component.empty();
		title = null;
	}

	/** The line above the kit (an action bar message of the round). */
	public static void actionBar(Component message) {
		action = message;
		actionAt = System.currentTimeMillis();
		actionMillis = actionMillis(message.getString().length());
	}

	/**
	 * v0.6.2: how long a line of the action bar stays: 2.6 s for a short one («Заперто с той стороны»), as long as it takes
	 * to read for a long one — what a poster, a note or a plan says comes here since v0.6.2, not into the chat: 1.2 s and
	 * a second for every 17 letters, at most 14 s (the pace of the broadcast's lines).
	 */
	static long actionMillis(int letters) {
		return Math.clamp(1200L + 1000L * letters / 17L, ACTION_MILLIS, ACTION_LONGEST);
	}

	private static void showTitle(Component text, Component under) {
		title = text;
		subtitle = under;
		titleAt = System.currentTimeMillis();
	}

	/** The cards shown in this session, «title: text», the newest last (the client test reads them). */
	public static List<String> shown() {
		return List.copyOf(SHOWN);
	}

	public static List<Card> cards() {
		synchronized (CARDS) {
			return List.copyOf(CARDS);
		}
	}

	/** The line above the kit now, or empty (the client test reads it). */
	public static Component action() {
		return System.currentTimeMillis() - actionAt < ACTION_MILLIS ? action : Component.empty();
	}

	/** The title card now, or null. */
	public static Component title() {
		return title != null && System.currentTimeMillis() - titleAt < TITLE_MILLIS ? title : null;
	}

	/**
	 * Compares the trial panel with the last one: a new stage, a task done or opened, a teammate down, helped up, out or
	 * gone through the exit each make a card.
	 */
	static void compare(TrialHudPayload now) {
		TrialHudPayload before = last;
		last = now;

		if (!now.active() || !before.active() || now.round() != before.round() || now.state() != RoundState.PLAYING.ordinal()) {
			return;
		}

		if (!now.stage().isEmpty() && (now.stageIndex() != before.stageIndex() || !now.stage().equals(before.stage()))) {
			card("flag", Ui.AMBER, Component.translatable("hud.polnoch.notice.stage", now.stageIndex(), now.stageCount()),
					Component.translatable(now.stage()));
		} else if (now.stage().equals(before.stage())) {
			Map<String, TrialHudPayload.Line> old = new HashMap<>();

			for (TrialHudPayload.Line line : before.lines()) {
				old.put(line.title(), line);
			}

			for (TrialHudPayload.Line line : now.lines()) {
				TrialHudPayload.Line was = old.get(line.title());

				if (was == null) {
					continue;
				}

				if (line.has(TrialHudPayload.Line.DONE) && !was.has(TrialHudPayload.Line.DONE)) {
					card("task_done", Ui.GREEN, Component.translatable("hud.polnoch.notice.task_done"), Component.translatable(line.title()));
				} else if (!line.has(TrialHudPayload.Line.LOCKED) && was.has(TrialHudPayload.Line.LOCKED)) {
					card("task", Ui.INK, Component.translatable("hud.polnoch.notice.task_open"), Component.translatable(line.title()));
				}
			}
		}

		Map<String, Integer> roles = new HashMap<>();

		for (TrialHudPayload.Mate mate : before.team()) {
			roles.put(mate.name(), mate.role());
		}

		for (TrialHudPayload.Mate mate : now.team()) {
			Integer was = roles.get(mate.name());

			if (was == null || was == mate.role() || mate.self()) {
				continue;
			}

			PlayerRole role = PlayerRole.values()[Math.floorMod(mate.role(), PlayerRole.values().length)];
			PlayerRole previous = PlayerRole.values()[Math.floorMod(was, PlayerRole.values().length)];
			Component name = Component.literal(mate.name());

			if (role == PlayerRole.DOWNED) {
				card("cross", Ui.RED, Component.translatable("hud.polnoch.notice.mate_down"), name);
			} else if (previous == PlayerRole.DOWNED && role.inPlay()) {
				card("vigor", Ui.GREEN, Component.translatable("hud.polnoch.notice.mate_up"), name);
			} else if (role == PlayerRole.OUT) {
				card("out", Ui.DIM, Component.translatable("hud.polnoch.notice.mate_out"), name);
			} else if (role == PlayerRole.ESCAPED) {
				card("escaped", Ui.BLUE, Component.translatable("hud.polnoch.notice.mate_escaped"), name);
			}
		}
	}

	// --- On the screen ----------------------------------------------------------------------------------------------

	/** How wide the cards are on a screen this wide: the middle between the top columns (the subtitles keep clear of it). */
	public static int width(int guiWidth) {
		int top = HudLayout.centerTop();
		return Math.clamp(HudLayout.centerRoom(guiWidth, top, top + 40), 100, 220);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player == null || ResultsHud.results() != null) {
			return;
		}

		long now = System.currentTimeMillis();

		// v0.6.2: while the overview of the round is up (Tab), the cards and the title wait under it — only the line over
		// the kit stays.
		if (!TrialHud.overviewOpen(minecraft)) {
			int y = titleCard(graphics, now, HudLayout.centerTop());
			cards(graphics, now, y);
		}

		actionLine(graphics, now);
	}

	private static void cards(GuiGraphicsExtractor graphics, long now, int top) {
		List<Card> shown;

		synchronized (CARDS) {
			CARDS.removeIf(card -> now - card.shownAt() > card.millis());
			shown = List.copyOf(CARDS);
		}

		int y = top;
		// The cards stop short of the eyes around the crosshair.
		int limit = graphics.guiHeight() / 2 - 16;

		for (Card card : shown) {
			int width = Math.clamp(HudLayout.centerRoom(graphics.guiWidth(), y, y + 40), 100, 220);
			int x = (graphics.guiWidth() - width) / 2;
			long age = now - card.shownAt();
			float in = Math.clamp(age / 150.0F, 0.0F, 1.0F);
			float out = Math.clamp((card.millis() - age) / 400.0F, 0.0F, 1.0F);
			float alpha = Math.min(in, out);
			int textX = x + 6 + Ui.ICON + 4;
			int room = width - (textX - x) - 5;
			// A card is read whole: its text wraps (a hint gets more lines than a notice).
			List<Component> lines = Ui.wrap(card.text(), room, room, card.millis() >= HINT_MILLIS ? HINT_LINES : CARD_LINES);
			int height = 15 + lines.size() * Ui.LINE;

			if (y + height > limit && y > top) {
				break;
			}

			int cardTop = y - Math.round((1.0F - in) * 8.0F);
			Ui.panel(graphics, x, cardTop, width, height, Ui.withAlpha(Ui.GLASS, alpha), Ui.withAlpha(card.color(), alpha));
			graphics.fill(x + 1, cardTop + 1, x + 3, cardTop + height - 1, Ui.withAlpha(card.color(), alpha));
			Ui.icon(graphics, card.icon(), x + 6, cardTop + (height - Ui.ICON) / 2, Ui.withAlpha(card.color(), alpha));
			Ui.text(graphics, Ui.fit(card.title(), room), textX, cardTop + 4, Ui.withAlpha(card.color(), alpha));

			for (int i = 0; i < lines.size(); i++) {
				Ui.text(graphics, lines.get(i), textX, cardTop + 14 + i * Ui.LINE, Ui.withAlpha(Ui.INK, alpha));
			}

			y += height + 3;
		}
	}

	private static void actionLine(GuiGraphicsExtractor graphics, long now) {
		long age = now - actionAt;
		HudLayout.setActionTop(Integer.MAX_VALUE);

		if (age >= actionMillis || action.getString().isEmpty()) {
			return;
		}

		float alpha = Math.clamp((actionMillis - age) / 500.0F, 0.0F, 1.0F);
		// Over the line of the body and the gear (v0.6.2), in up to six lines when it is long (what a poster says); the
		// last line stays where one line would be. The subtitles go over it.
		int bottom = HudLayout.stackBottom(graphics.guiHeight());
		int width = Math.min(320, Math.max(100, HudLayout.centerRoom(graphics.guiWidth(), bottom - ACTION_LINES * Ui.LINE, bottom)));
		int lines = Ui.hintLines(action, width, ACTION_LINES);
		int y = bottom - 9 - (lines - 1) * Ui.LINE;
		Ui.hint(graphics, action, graphics.guiWidth() / 2, y, Ui.withAlpha(Ui.INK, alpha), width, ACTION_LINES);
		HudLayout.setActionTop(y - 3);
	}

	/**
	 * A title of the round at the top of the middle: up to twice the size of the text, as large as the middle has room
	 * for at a size the font stays sharp at, on a strip of glass, with its subtitle under it. Returns the y under it.
	 */
	private static int titleCard(GuiGraphicsExtractor graphics, long now, int top) {
		Component shown = title();

		if (shown == null) {
			return top;
		}

		long age = now - titleAt;
		float alpha = Math.min(Math.clamp(age / 400.0F, 0.0F, 1.0F), Math.clamp((TITLE_MILLIS - age) / 800.0F, 0.0F, 1.0F));
		int cx = graphics.guiWidth() / 2;
		int y = top + 4;
		int room = Math.max(120, HudLayout.centerRoom(graphics.guiWidth(), y, y + 40));
		float scale = Math.max(1.0F, Ui.crisp(Math.min(2.0F, (room - 24) / (float) Math.max(1, Ui.width(shown)))));
		Component titleText = scale > 1.0F ? Ui.t(shown) : Ui.fit(shown, room - 24);
		int titleWidth = Math.round(Ui.width(titleText) * scale);
		int titleHeight = Math.round(8 * scale);
		List<Component> under = subtitle == null ? List.of() : Ui.wrap(subtitle, room - 12, room - 12, 2);
		int underWidth = 0;

		for (Component line : under) {
			underWidth = Math.max(underWidth, Ui.width(line));
		}

		int width = Math.min(room, Math.max(titleWidth, underWidth) + 24);
		int height = 12 + titleHeight + (under.isEmpty() ? 0 : 4 + under.size() * Ui.LINE);
		Ui.panel(graphics, cx - width / 2, y, width, height, Ui.withAlpha(Ui.GLASS, alpha), Ui.withAlpha(Ui.AMBER, alpha));
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(cx - titleWidth / 2.0F, y + 6);
		pose.scale(scale, scale);
		Ui.text(graphics, titleText, 0, 0, Ui.withAlpha(Ui.AMBER, alpha));
		pose.popMatrix();

		for (int i = 0; i < under.size(); i++) {
			Ui.centered(graphics, under.get(i), cx, y + 10 + titleHeight + i * Ui.LINE, Ui.withAlpha(Ui.INK, alpha));
		}

		return y + height + 6;
	}
}
