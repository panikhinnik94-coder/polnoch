package dev.polnoch.client.lobby;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import dev.polnoch.client.fx.FxSettingsScreen;
import dev.polnoch.client.sound.SoundSettingsScreen;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LobbyStatePayload;

/**
 * The lobby of trials (stage 6, simple; the hub's terminal comes at stage 13). Outside a room: the trials to make a room
 * for and the rooms that gather players. In a room: who is in it, what they take and whether they are ready, the
 * briefing, and the buttons — gear, ready, start (the host), leave. The screen asks the server for the lobby about
 * once a second and is rebuilt when it changes; it closes by itself when the host starts the round.
 */
public final class LobbyScreen extends Screen {
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int ACCENT = 0xFFFF5A4E;
	private static final int READY = 0xFF7FD67F;
	private static final int WARN = 0xFFF2C94C;
	private static final int PANEL = 0xA0101010;
	private static final int PANEL_EDGE = 0xFFB3261E;
	private static final int TOP = 40;
	private static final int ROW = 22;
	private static final int REFRESH_TICKS = 20;
	/** Rows of trials or rooms that fit on the smallest screen. */
	private static final int MAX_ROWS = 6;
	/** Room for "1–4 чел." to the right of a trial's button. */
	private static final int PLAYERS_WIDTH = 52;
	/** Sizes of the letters the briefing is tried in, the largest that fits is used. */
	private static final float[] SCALES = {1.0F, 0.9F, 0.8F, 0.7F, 0.6F};
	private static final int PARAGRAPH_GAP = 3;

	private int sinceRefresh;

	public LobbyScreen() {
		super(Component.translatable("screen.polnoch.lobby.title"));
	}

	/** The server sent the lobby again: the buttons are made anew. */
	void refresh() {
		rebuildWidgets();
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
		return Math.min(200, this.width / 2 - 12);
	}

	private int leftColumn() {
		return this.width / 2 - 4 - columnWidth();
	}

	private int rightColumn() {
		return this.width / 2 + 4;
	}

	private void initList(LobbyStatePayload state) {
		int columnWidth = columnWidth();

		for (int i = 0; i < Math.min(MAX_ROWS, state.trials().size()); i++) {
			LobbyStatePayload.Trial trial = state.trials().get(i);
			// The button bears the trial's name alone; how many play it is written next to it.
			Button button = addRenderableWidget(Button.builder(Component.translatable(trial.name()),
							pressed -> ClientLobby.request(LobbyRequestPayload.Action.CREATE, trial.id()))
					.bounds(leftColumn(), TOP + i * ROW, columnWidth - PLAYERS_WIDTH, 20)
					.build());
			button.active = trial.allowed();
		}

		for (int i = 0; i < Math.min(MAX_ROWS, state.rooms().size()); i++) {
			LobbyStatePayload.Room room = state.rooms().get(i);
			Button button = addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.room", room.round(),
							Component.translatable(room.trial()), room.host(), room.players(), room.maxPlayers()),
							pressed -> ClientLobby.request(LobbyRequestPayload.Action.JOIN, Integer.toString(room.round())))
					.bounds(rightColumn(), TOP + i * ROW, columnWidth, 20)
					.build());
			button.active = room.players() < room.maxPlayers();
		}

		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.close"), pressed -> onClose())
				.bounds(this.width / 2 - 156, this.height - 28, 100, 20)
				.build());
		// Stage 9: the settings of the effects (also by their own key, U).
		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.effects"), pressed -> this.minecraft.gui.setScreen(new FxSettingsScreen(this)))
				.bounds(this.width / 2 - 50, this.height - 28, 100, 20)
				.build());
		// Stage 10: the settings of the sound (also by their own key, Y).
		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.sound"), pressed -> this.minecraft.gui.setScreen(new SoundSettingsScreen(this)))
				.bounds(this.width / 2 + 56, this.height - 28, 100, 20)
				.build());
	}

	private static Component players(int min, int max) {
		return min == max ? Component.literal(Integer.toString(min)) : Component.literal(min + "–" + max);
	}

	private void initRoom(LobbyStatePayload.Inside room) {
		int gap = 4;
		int buttonWidth = Math.min(100, (this.width - 16 - gap * 3) / 4);
		int x = this.width / 2 - (buttonWidth * 4 + gap * 3) / 2;
		int y = this.height - 28;
		boolean ready = room.members().stream().filter(LobbyStatePayload.Member::self).anyMatch(LobbyStatePayload.Member::ready);

		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.loadout"), pressed -> openLoadout())
				.bounds(x, y, buttonWidth, 20)
				.build());
		// Stage 7: the difficulty of the room, under the players' panel; the host switches it, the others see it.
		int left = Math.max(8, this.width / 2 - 210);
		int playersWidth = Math.min(160, (this.width - left * 2) * 2 / 5);
		Button difficulty = addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.difficulty", Component.translatable(room.difficulty())),
						pressed -> ClientLobby.request(LobbyRequestPayload.Action.DIFFICULTY, ""))
				.bounds(left, this.height - 46 - 20, playersWidth, 20)
				.build());
		difficulty.active = room.host();
		addRenderableWidget(Button.builder(Component.translatable(ready ? "screen.polnoch.lobby.not_ready" : "screen.polnoch.lobby.ready"),
						pressed -> ClientLobby.request(LobbyRequestPayload.Action.READY, ""))
				.bounds(x + (buttonWidth + gap), y, buttonWidth, 20)
				.build());
		Button start = addRenderableWidget(Button.builder(Component.translatable(room.host() ? "screen.polnoch.lobby.start" : "screen.polnoch.lobby.start.wait"),
						pressed -> ClientLobby.request(LobbyRequestPayload.Action.START, ""))
				.bounds(x + (buttonWidth + gap) * 2, y, buttonWidth, 20)
				.build());
		start.active = room.host() && room.members().size() >= room.minPlayers();
		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.lobby.leave"), pressed -> ClientLobby.request(LobbyRequestPayload.Action.LEAVE, ""))
				.bounds(x + (buttonWidth + gap) * 3, y, buttonWidth, 20)
				.build());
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
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		LobbyStatePayload state = ClientLobby.state();

		if (state.room().isPresent()) {
			extractRoom(graphics, state.room().get());
		} else {
			extractList(graphics, state);
		}

		// One line above the buttons: why the last request was refused, otherwise what to do next.
		if (!state.message().getString().isEmpty()) {
			graphics.centeredText(this.font, state.message(), this.width / 2, this.height - 40, WARN);
		} else if (state.room().isPresent()) {
			LobbyStatePayload.Inside room = state.room().get();
			Component hint = room.host() ? Component.translatable("screen.polnoch.lobby.hint.host")
					: Component.translatable("screen.polnoch.lobby.hint.guest", hostName(room.members()));
			graphics.centeredText(this.font, hint, this.width / 2, this.height - 40, MUTED);
		}
	}

	private void extractList(GuiGraphicsExtractor graphics, LobbyStatePayload state) {
		graphics.centeredText(this.font, this.title, this.width / 2, 6, ACCENT);
		graphics.centeredText(this.font, Component.translatable("screen.polnoch.lobby.subtitle"), this.width / 2, 17, MUTED);
		graphics.text(this.font, Component.translatable("screen.polnoch.lobby.trials"), leftColumn(), TOP - 11, TEXT, true);
		graphics.text(this.font, Component.translatable("screen.polnoch.lobby.rooms"), rightColumn(), TOP - 11, TEXT, true);

		for (int i = 0; i < Math.min(MAX_ROWS, state.trials().size()); i++) {
			LobbyStatePayload.Trial trial = state.trials().get(i);
			graphics.text(this.font, Component.translatable("screen.polnoch.lobby.trial_players", players(trial.minPlayers(), trial.maxPlayers())),
					leftColumn() + columnWidth() - PLAYERS_WIDTH + 5, TOP + i * ROW + 6, MUTED, true);
		}

		if (state.trials().isEmpty()) {
			wrapped(graphics, Component.translatable("screen.polnoch.lobby.no_trials"), leftColumn(), TOP + 4, columnWidth(), MUTED, this.height - 44);
		} else if (state.trials().stream().noneMatch(LobbyStatePayload.Trial::allowed)) {
			wrapped(graphics, Component.translatable("screen.polnoch.lobby.not_allowed"), leftColumn(), TOP + Math.min(MAX_ROWS, state.trials().size()) * ROW + 4,
					columnWidth(), MUTED, this.height - 44);
		}

		if (state.rooms().isEmpty()) {
			wrapped(graphics, Component.translatable("screen.polnoch.lobby.no_rooms"), rightColumn(), TOP + 4, columnWidth(), MUTED, this.height - 44);
		}
	}

	private void extractRoom(GuiGraphicsExtractor graphics, LobbyStatePayload.Inside room) {
		// One line of heading: the briefing below needs the room.
		Component trialName = Component.translatable(room.trial());
		Component roomNumber = Component.literal("  ·  ").append(Component.translatable("screen.polnoch.lobby.room_title", room.round()));
		int headingX = this.width / 2 - (this.font.width(trialName) + this.font.width(roomNumber)) / 2;
		graphics.text(this.font, trialName, headingX, 7, ACCENT, true);
		graphics.text(this.font, roomNumber, headingX + this.font.width(trialName), 7, MUTED, true);

		int top = 20;
		int bottom = this.height - 46;
		int left = Math.max(8, this.width / 2 - 210);
		int right = this.width - left;
		int playersWidth = Math.min(160, (right - left) * 2 / 5);
		int briefingX = left + playersWidth + 8;

		// Who is in the room; under the panel, the button of the difficulty (stage 7).
		panel(graphics, left, top, left + playersWidth, bottom - 24);
		graphics.text(this.font, Component.translatable("screen.polnoch.lobby.players", room.members().size(), room.maxPlayers()), left + 6, top + 5, TEXT, true);
		int y = top + 20;

		for (LobbyStatePayload.Member member : room.members()) {
			if (y + 20 > bottom - 26) {
				break;
			}

			MutableComponent name = Component.literal((member.host() ? "★ " : "• ") + member.name());
			graphics.text(this.font, name, left + 6, y, member.self() ? TEXT : MUTED, true);
			Component ready = Component.translatable(member.ready() ? "screen.polnoch.lobby.member.ready" : "screen.polnoch.lobby.member.choosing");
			graphics.text(this.font, ready, left + playersWidth - 6 - this.font.width(ready), y, member.ready() ? READY : MUTED, true);
			Component module = member.module().isEmpty() ? Component.translatable("screen.polnoch.lobby.member.no_module")
					: member.level() > 0 ? Component.translatable("screen.polnoch.lobby.member.module_level", Component.translatable(member.module()), member.level())
					: Component.translatable("screen.polnoch.lobby.member.module", Component.translatable(member.module()));
			graphics.text(this.font, module, left + 14, y + 10, MUTED, true);
			y += 24;
		}

		// What the trial is about.
		panel(graphics, briefingX, top, right, bottom);
		graphics.text(this.font, Component.translatable("screen.polnoch.lobby.briefing"), briefingX + 6, top + 5, TEXT, true);
		paragraphs(graphics, room.briefing().stream().<Component>map(line -> Component.translatable(line)).toList(), briefingX + 6, top + 20, right - briefingX - 12, MUTED,
				bottom - 3);
	}

	/**
	 * Draws paragraphs wrapped to a width from {@code y} down to {@code limit}: in smaller letters when they would not
	 * fit (a long briefing on a small window is read whole, not cut).
	 */
	private void paragraphs(GuiGraphicsExtractor graphics, List<Component> texts, int x, int y, int width, int color, int limit) {
		int line = this.font.lineHeight + 1;

		for (float scale : SCALES) {
			List<List<FormattedCharSequence>> split = new ArrayList<>();
			int height = 0;

			for (Component text : texts) {
				List<FormattedCharSequence> lines = this.font.split(text, Math.max(40, (int) (width / scale)));
				split.add(lines);
				height += lines.size() * line + PARAGRAPH_GAP;
			}

			if ((height - PARAGRAPH_GAP) * scale > limit - y && scale != SCALES[SCALES.length - 1]) {
				continue;
			}

			graphics.pose().pushMatrix();
			graphics.pose().translate(x, y);
			graphics.pose().scale(scale, scale);
			int at = 0;

			for (List<FormattedCharSequence> lines : split) {
				for (FormattedCharSequence sequence : lines) {
					graphics.text(this.font, sequence, 0, at, color, true);
					at += line;
				}

				at += PARAGRAPH_GAP;
			}

			graphics.pose().popMatrix();
			return;
		}
	}

	private static String hostName(List<LobbyStatePayload.Member> members) {
		return members.stream().filter(LobbyStatePayload.Member::host).map(LobbyStatePayload.Member::name).findFirst().orElse("?");
	}

	private static void panel(GuiGraphicsExtractor graphics, int left, int top, int right, int bottom) {
		graphics.fill(left, top, right, bottom, PANEL);
		graphics.fill(left, top, left + 2, bottom, PANEL_EDGE);
	}

	/** Draws a text wrapped to a width, not below {@code limit}. Returns the y under its last line. */
	private int wrapped(GuiGraphicsExtractor graphics, Component text, int x, int y, int width, int color, int limit) {
		for (FormattedCharSequence line : this.font.split(text, Math.max(40, width))) {
			if (y + this.font.lineHeight > limit) {
				break;
			}

			graphics.text(this.font, line, x, y, color, true);
			y += this.font.lineHeight + 1;
		}

		return y;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
