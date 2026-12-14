package dev.polnoch.client.lobby;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.ui.CrtButton;
import dev.polnoch.client.ui.CrtScreen;
import dev.polnoch.client.ui.InterfaceSettingsScreen;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LobbyStatePayload;

/**
 * The lobby of trials (stage 6; the control room's terminal of distribution since stage 11 — the hub's comes at stage
 * 13). Outside a room: the trials to make a room for, with how many play them, and the rooms that gather players;
 * the desk of the settings, and the results of the last round when there are any. In a room: «ГРУППА» — who is in it,
 * a lamp each for ready or still choosing, the host's star, what each one takes; the difficulty under it (the host
 * switches it, everybody reads what it changes); «БРИФИНГ» — what the trial is about; and the keys — gear, ready,
 * start (the host), leave. The screen asks the server for the lobby about once a second and is rebuilt when it changes;
 * it closes by itself when the host starts the round.
 */
public final class LobbyScreen extends CrtScreen {
	private static final int ROW = 22;
	private static final int REFRESH_TICKS = 20;
	/** Rows of trials or rooms that fit on the smallest screen. */
	private static final int MAX_ROWS = 6;
	/** Room for "1–4 чел." to the right of a trial's key. */
	private static final int PLAYERS_WIDTH = 46;
	/** Sizes of the letters the briefing is tried in, the largest that fits is used. */
	private static final int PARAGRAPH_GAP = 3;

	private int sinceRefresh;

	public LobbyScreen() {
		super(Component.translatable("screen.polnoch.lobby.title"), null);
	}

	/** The server sent the lobby again: the keys are made anew. */
	void refresh() {
		rebuildWidgets();
	}

	@Override
	protected Component mark() {
		return Component.translatable("screen.polnoch.lobby.mark");
	}

	@Override
	protected Component footer() {
		return Component.translatable(ClientLobby.state().room().isPresent() ? "screen.polnoch.lobby.footer.room" : "screen.polnoch.lobby.footer.list");
	}

	@Override
	protected void init() {
		LobbyStatePayload state = ClientLobby.state();

		if (state.room().isPresent()) {
			initRoom(state.room().get());
		} else {
			initList(state);
		}
	}

	private int columnWidth() {
		return Math.min(220, (contentWidth() - 12) / 2);
	}

	private int leftColumn() {
		return this.width / 2 - 6 - columnWidth();
	}

	private int rightColumn() {
		return this.width / 2 + 6;
	}

	private int listTop() {
		return top() + 10;
	}

	private void initList(LobbyStatePayload state) {
		int columnWidth = columnWidth();

		for (int i = 0; i < Math.min(MAX_ROWS, state.trials().size()); i++) {
			LobbyStatePayload.Trial trial = state.trials().get(i);
			// The key bears the trial's name alone; how many play it is written next to it.
			CrtButton button = addRenderableWidget(CrtButton.of(Component.translatable(trial.name()),
							pressed -> ClientLobby.request(LobbyRequestPayload.Action.CREATE, trial.id()), leftColumn() + 4, listTop() + 6 + i * ROW,
							columnWidth - 8 - PLAYERS_WIDTH, 20).icon("trial").wrap());
			button.active = trial.allowed();
		}

		for (int i = 0; i < Math.min(MAX_ROWS, state.rooms().size()); i++) {
			LobbyStatePayload.Room room = state.rooms().get(i);
			CrtButton button = addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.room", room.round(),
							Component.translatable(room.trial()), room.host(), room.players(), room.maxPlayers()),
							pressed -> ClientLobby.request(LobbyRequestPayload.Action.JOIN, Integer.toString(room.round())), rightColumn() + 4,
							listTop() + 6 + i * ROW, columnWidth - 8, 18).icon("person"));
			button.active = room.players() < room.maxPlayers();
		}

		int y = bottom() - 22;
		int buttons = ResultsHud.last() != null ? 3 : 2;
		int width = Math.min(110, (contentWidth() - 8 * (buttons - 1)) / buttons);
		int x = this.width / 2 - (width * buttons + 8 * (buttons - 1)) / 2;
		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.close"), pressed -> onClose(), x, y, width, 18));
		// Stage 11: the desk of the settings (interface, accessibility, effects, sound); the effects and the sound keep
		// their own keys too (U, Y).
		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.settings"),
				pressed -> this.minecraft.gui.setScreen(new InterfaceSettingsScreen(this)), x + width + 8, y, width, 18).icon("settings"));

		if (ResultsHud.last() != null) {
			addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.last_results"), pressed -> ResultsHud.open(this),
					x + (width + 8) * 2, y, width, 18).icon("replay"));
		}
	}

	private static Component players(int min, int max) {
		return min == max ? Component.literal(Integer.toString(min)) : Component.literal(min + "–" + max);
	}

	private int roomLeft() {
		return contentLeft();
	}

	private int playersWidth() {
		return Math.min(170, contentWidth() * 2 / 5);
	}

	private void initRoom(LobbyStatePayload.Inside room) {
		int gap = 6;
		int buttonWidth = Math.min(100, (contentWidth() - gap * 3) / 4);
		int x = this.width / 2 - (buttonWidth * 4 + gap * 3) / 2;
		int y = bottom() - 20;
		boolean ready = room.members().stream().filter(LobbyStatePayload.Member::self).anyMatch(LobbyStatePayload.Member::ready);

		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.loadout"), pressed -> openLoadout(), x, y, buttonWidth, 18)
				.icon("module"));
		// Stage 7: the difficulty of the room, under the players' panel; the host switches it, the others see it.
		CrtButton difficulty = addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.difficulty",
						Component.translatable(room.difficulty())), pressed -> ClientLobby.request(LobbyRequestPayload.Action.DIFFICULTY, ""), roomLeft() + 4,
				difficultyTop(), playersWidth() - 8, 16).accent(Ui.AMBER));
		difficulty.active = room.host();
		difficultyNote(room).ifPresent(difficulty::tooltip);
		addRenderableWidget(CrtButton.of(Component.translatable(ready ? "screen.polnoch.lobby.not_ready" : "screen.polnoch.lobby.ready"),
				pressed -> ClientLobby.request(LobbyRequestPayload.Action.READY, ""), x + (buttonWidth + gap), y, buttonWidth, 18)
				.accent(Ui.GREEN).selected(() -> ready));
		CrtButton start = addRenderableWidget(CrtButton.of(Component.translatable(room.host() ? "screen.polnoch.lobby.start" : "screen.polnoch.lobby.start.wait"),
				pressed -> ClientLobby.request(LobbyRequestPayload.Action.START, ""), x + (buttonWidth + gap) * 2, y, buttonWidth, 18).accent(Ui.RED));
		start.active = room.host() && room.members().size() >= room.minPlayers();
		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.lobby.leave"), pressed -> ClientLobby.request(LobbyRequestPayload.Action.LEAVE, ""),
				x + (buttonWidth + gap) * 3, y, buttonWidth, 18));
	}

	/** The top of the panels of a room. */
	private int roomTop() {
		return top() + 8;
	}

	/** The bottom of the panels of a room: above the hint line and the keys. */
	private int roomBottom() {
		return bottom() - 36;
	}

	/**
	 * The difficulty's key at the bottom of the players' panel, and under it — on a screen tall enough — a note of what it
	 * changes.
	 */
	private int difficultyTop() {
		return roomBottom() - (noteRoom() ? 52 : 20);
	}

	private boolean noteRoom() {
		return this.height >= 300;
	}

	/** The loadout screen; it comes back here when it closes. */
	private void openLoadout() {
		if (this.minecraft.getConnection() != null) {
			this.minecraft.getConnection().sendCommand("polnoch trial loadout");
		}
	}

	@Override
	public void tick() {
		super.tick();

		if (ClientLobby.started()) {
			onClose();
			return;
		}

		if (++this.sinceRefresh >= REFRESH_TICKS) {
			this.sinceRefresh = 0;
			ClientLobby.request(LobbyRequestPayload.Action.REFRESH, "");
		}
	}

	@Override
	protected void extractPanels(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		LobbyStatePayload state = ClientLobby.state();

		if (state.room().isPresent()) {
			int left = roomLeft();
			int right = contentRight();
			int playersWidth = playersWidth();
			panel(graphics, left, roomTop(), playersWidth, roomBottom() - roomTop(), Component.translatable("screen.polnoch.lobby.group"));
			panel(graphics, left + playersWidth + 8, roomTop(), right - left - playersWidth - 8, roomBottom() - roomTop(),
					Component.translatable("screen.polnoch.lobby.briefing"));
		} else {
			int height = MAX_ROWS * ROW + 12;
			panel(graphics, leftColumn(), listTop(), columnWidth(), height, Component.translatable("screen.polnoch.lobby.trials"));
			panel(graphics, rightColumn(), listTop(), columnWidth(), height, Component.translatable("screen.polnoch.lobby.rooms"));
		}
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		LobbyStatePayload state = ClientLobby.state();

		if (state.room().isPresent()) {
			extractRoom(graphics, state.room().get());
		} else {
			extractList(graphics, state);
		}

		// One line above the keys: why the last request was refused, otherwise what to do next.
		int line = bottom() - (state.room().isPresent() ? 32 : 34);

		if (!state.message().getString().isEmpty()) {
			Ui.centered(graphics, Ui.fit(state.message(), contentWidth()), this.width / 2, line, Ui.AMBER);
		} else if (state.room().isPresent()) {
			LobbyStatePayload.Inside room = state.room().get();
			Component hint = room.host() ? Component.translatable("screen.polnoch.lobby.hint.host")
					: Component.translatable("screen.polnoch.lobby.hint.guest", hostName(room.members()));
			Ui.centered(graphics, Ui.fit(hint, contentWidth()), this.width / 2, line, Ui.DIM);
		} else {
			Ui.centered(graphics, Ui.fit(Component.translatable("screen.polnoch.lobby.subtitle"), contentWidth()), this.width / 2, line, Ui.DIM);
		}
	}

	private void extractList(GuiGraphicsExtractor graphics, LobbyStatePayload state) {
		for (int i = 0; i < Math.min(MAX_ROWS, state.trials().size()); i++) {
			LobbyStatePayload.Trial trial = state.trials().get(i);
			Ui.text(graphics, Component.translatable("screen.polnoch.lobby.trial_players", players(trial.minPlayers(), trial.maxPlayers())),
					leftColumn() + columnWidth() - PLAYERS_WIDTH + 2, listTop() + 12 + i * ROW, Ui.DIM);
		}

		int limit = listTop() + MAX_ROWS * ROW + 8;

		if (state.trials().isEmpty()) {
			Ui.paragraph(graphics, Component.translatable("screen.polnoch.lobby.no_trials"), leftColumn() + 6, listTop() + 8, columnWidth() - 12, Ui.DIM, limit);
		} else if (state.trials().stream().noneMatch(LobbyStatePayload.Trial::allowed)) {
			Ui.paragraph(graphics, Component.translatable("screen.polnoch.lobby.not_allowed"), leftColumn() + 6,
					listTop() + 8 + Math.min(MAX_ROWS, state.trials().size()) * ROW, columnWidth() - 12, Ui.DIM, limit);
		}

		if (state.rooms().isEmpty()) {
			Ui.paragraph(graphics, Component.translatable("screen.polnoch.lobby.no_rooms"), rightColumn() + 6, listTop() + 8, columnWidth() - 12, Ui.DIM,
					limit);
		}
	}

	private void extractRoom(GuiGraphicsExtractor graphics, LobbyStatePayload.Inside room) {
		int left = roomLeft();
		int right = contentRight();
		int playersWidth = playersWidth();
		int top = roomTop();
		int bottom = roomBottom();
		// The trial and the room in the panel's corner.
		Ui.right(graphics, Ui.fit(Component.translatable(room.trial()).copy().append(Component.literal(" · "))
				.append(Component.translatable("screen.polnoch.lobby.room_title", room.round())), right - left - playersWidth - 20), right - 6, top + 9,
				Ui.AMBER);
		Ui.text(graphics, Ui.fit(Component.translatable("screen.polnoch.lobby.players", room.members().size(), room.maxPlayers()), playersWidth - 12),
				left + 6, top + 9, Ui.INK);
		int y = top + 22;

		for (LobbyStatePayload.Member member : room.members()) {
			if (y + 20 > difficultyTop() - 2) {
				break;
			}

			// A lamp: green — ready, amber — still choosing.
			graphics.fill(left + 6, y + 1, left + 11, y + 6, member.ready() ? Ui.GREEN : Ui.blink(700) ? Ui.AMBER : Ui.withAlpha(Ui.AMBER, 0.4F));
			Component name = Component.literal((member.host() ? "★ " : "") + member.name());
			Component ready = Component.translatable(member.ready() ? "screen.polnoch.lobby.member.ready" : "screen.polnoch.lobby.member.choosing");
			int readyColor = member.ready() ? Ui.GREEN : Ui.DIM;
			int line = playersWidth - 22;
			Component module = member.module().isEmpty() ? Component.translatable("screen.polnoch.lobby.member.no_module")
					: member.level() > 0 ? Component.translatable("screen.polnoch.lobby.member.module_level", Component.translatable(member.module()), member.level())
					: Component.translatable("screen.polnoch.lobby.member.module", Component.translatable(member.module()));

			// The name with the state at the right; on a narrow screen the state goes under the name, before the module.
			if (Ui.width(name) + 8 + Ui.width(ready) <= line) {
				Ui.right(graphics, ready, left + playersWidth - 6, y, readyColor);
				Ui.text(graphics, name, left + 14, y, member.self() ? Ui.INK : Ui.DIM);
				Ui.text(graphics, Ui.fit(module, line), left + 14, y + 10, Ui.FAINT);
			} else {
				Ui.text(graphics, Ui.fit(name, line), left + 14, y, member.self() ? Ui.INK : Ui.DIM);
				int readyWidth = Math.min(Ui.width(ready), line);
				Ui.text(graphics, Ui.fit(ready, line), left + 14, y + 10, readyColor);

				if (readyWidth + 16 < line) {
					Ui.text(graphics, Ui.fit(Component.literal("· ").append(module), line - readyWidth - 6), left + 14 + readyWidth + 6, y + 10, Ui.FAINT);
				}
			}

			y += 24;
		}

		// What the difficulty changes, under its key, when there is room.
		if (noteRoom()) {
			difficultyNote(room).ifPresent(note -> Ui.paragraph(graphics, note, left + 6, difficultyTop() + 20, playersWidth - 12, Ui.DIM, bottom - 2));
		}

		// What the trial is about.
		int briefingX = left + playersWidth + 8 + 6;
		paragraphs(graphics, room.briefing().stream().<Component>map(Component::translatable).toList(), briefingX, top + 22, right - briefingX - 6, Ui.INK,
				bottom - 4);
	}

	/**
	 * Draws paragraphs wrapped to a width from {@code y} down to {@code limit}: in smaller letters when they would not
	 * fit (a long briefing on a small window is read whole, not cut) — at the sizes the font stays sharp at (a whole
	 * number of pixels of the screen for a pixel of the font). At the smallest, what still has no room is left out.
	 */
	private void paragraphs(GuiGraphicsExtractor graphics, List<Component> texts, int x, int y, int width, int color, int limit) {
		int guiScale = Ui.guiScale();

		for (int step = guiScale; step >= 1; step--) {
			float scale = step / (float) guiScale;
			// Smaller letters stand a pixel closer: the font's line has a spare row under the descenders.
			int line = step == guiScale ? Ui.LINE : Ui.LINE - 1;
			List<List<FormattedCharSequence>> split = new ArrayList<>();
			int height = 0;

			for (Component text : texts) {
				List<FormattedCharSequence> lines = Ui.split(text, Math.max(40, (int) (width / scale)));
				split.add(lines);
				height += lines.size() * line + PARAGRAPH_GAP;
			}

			if ((height - PARAGRAPH_GAP) * scale > limit - y && step > 1) {
				continue;
			}

			graphics.pose().pushMatrix();
			graphics.pose().translate(x, y);
			graphics.pose().scale(scale, scale);
			int at = 0;
			int room = (int) ((limit - y) / scale);

			for (List<FormattedCharSequence> lines : split) {
				for (FormattedCharSequence sequence : lines) {
					if (at + line > room) {
						break;
					}

					Ui.text(graphics, sequence, 0, at, color);
					at += line;
				}

				at += PARAGRAPH_GAP;
			}

			graphics.pose().popMatrix();
			return;
		}
	}

	/** What the room's difficulty changes («screen.polnoch.lobby.difficulty_note.<id>»), if the game says. */
	private static Optional<Component> difficultyNote(LobbyStatePayload.Inside room) {
		String key = "screen.polnoch.lobby.difficulty_note." + room.difficulty().substring(room.difficulty().lastIndexOf('.') + 1);
		return Language.getInstance().has(key) ? Optional.of(Component.translatable(key)) : Optional.empty();
	}

	private static String hostName(List<LobbyStatePayload.Member> members) {
		return members.stream().filter(LobbyStatePayload.Member::host).map(LobbyStatePayload.Member::name).findFirst().orElse("?");
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(null);
	}
}
