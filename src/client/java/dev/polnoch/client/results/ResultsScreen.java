package dev.polnoch.client.results;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;

import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.client.lobby.ClientLobby;
import dev.polnoch.client.sound.ClientSound;
import dev.polnoch.client.ui.CrtButton;
import dev.polnoch.client.ui.CrtScreen;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.sound.Sfx;

/**
 * «ИТОГИ ЭФИРА» (stage 6; the screen of the control room since stage 11) — three tabs:
 *
 * <ul>
 * <li><b>«Итог»</b>: the rating stamped in, how the round went, its numbers, the reward and the best moment of the
 *     round with a key that shows it in the replay;</li>
 * <li><b>«Игроки»</b>: what every player did — the end they came to, tasks, blocks walked, time hidden, noises made,
 *     times spotted, teammates helped up, grabs broken free from;</li>
 * <li><b>«Повтор»</b>: the round in two dimensions ({@link ReplayView}) — the plan from above, everybody's paths,
 *     what happened where, the timeline to rewind.</li>
 * </ul>
 * It opens by itself when the round counts its results ({@code live}) and closes when the players are sent home; the
 * lobby opens the last results again. Space plays and pauses the replay, the arrows rewind it by five seconds.
 */
public final class ResultsScreen extends CrtScreen {
	public static final int SUMMARY = 0;
	public static final int PLAYERS = 1;
	public static final int REPLAY = 2;
	private static final String[] TABS = {"screen.polnoch.results.tab.summary", "screen.polnoch.results.tab.players", "screen.polnoch.results.tab.replay"};
	private static final int TAB_HEIGHT = 16;
	/** Milliseconds between two lines appearing. */
	private static final long STEP = 160L;
	private static final long STAMP_AT = STEP * 3;
	private static final int STAMP_BOX = 52;
	private static final float STAMP_SCALE = 5.0F;
	/** Seconds the moment's key rewinds to before the moment itself. */
	private static final float MOMENT_LEAD = 5.0F;
	/** The columns of the players' table: an icon, the lang key of its name. */
	private static final String[][] COLUMNS = {
			{"task", "screen.polnoch.results.column.tasks"},
			{"map", "screen.polnoch.results.column.distance"},
			{"hidden", "screen.polnoch.results.column.hidden"},
			{"noise", "screen.polnoch.results.column.noises"},
			{"eye", "screen.polnoch.results.column.spotted"},
			{"vigor", "screen.polnoch.results.column.revived"},
			{"hand", "screen.polnoch.results.column.freed"}
	};
	private static final int[] STATS = {ReplayPayload.Track.STAT_TASKS, ReplayPayload.Track.STAT_DISTANCE, ReplayPayload.Track.STAT_HIDDEN,
			ReplayPayload.Track.STAT_NOISES, ReplayPayload.Track.STAT_SPOTTED, ReplayPayload.Track.STAT_REVIVED, ReplayPayload.Track.STAT_FREED};
	private static final int COLUMN = 26;

	private final ResultsPayload results;
	private ReplayPayload replay;
	private ReplayView view;
	private final boolean live;
	private final long openedAt = System.currentTimeMillis();
	private boolean stamped;
	private int tab = SUMMARY;
	private boolean dragging;
	private CrtButton playButton;
	private CrtButton speedButton;
	private CrtButton floorButton;

	public ResultsScreen(ResultsPayload results, ReplayPayload replay, Screen parent, boolean live) {
		super(Component.translatable("screen.polnoch.results.title"), parent);
		this.results = results;
		this.live = live;
		useReplay(replay);
	}

	private void useReplay(ReplayPayload payload) {
		if (payload != null && this.replay == null) {
			this.replay = payload;
			this.view = new ReplayView(payload);
		}
	}

	public ResultsPayload results() {
		return this.results;
	}

	/** The replay, or null while it has not come (the client test drives it). */
	public ReplayView view() {
		return this.view;
	}

	public int tab() {
		return this.tab;
	}

	/** Shows a tab (the keys of the tabs, the moment's key, the client test). */
	public void showTab(int tab) {
		this.tab = Math.clamp(tab, SUMMARY, REPLAY);
		rebuildWidgets();
	}

	@Override
	protected Component mark() {
		return Component.translatable("screen.polnoch.results.mark");
	}

	@Override
	protected Component footer() {
		if (this.live && ClientTrialState.hud().active()) {
			return Component.translatable("screen.polnoch.results.footer.live", ClientLobby.lobbyKey().getTranslatedKeyMessage(), ClientTrialState.hud().seconds());
		}

		return Component.translatable("screen.polnoch.results.footer");
	}

	// --- The geometry --------------------------------------------------------------------------------------------------------------

	private int tabsTop() {
		return top();
	}

	private int panelTop() {
		return tabsTop() + TAB_HEIGHT + 6;
	}

	private int panelBottom() {
		return bottom() - 22;
	}

	@Override
	protected void init() {
		int tabWidth = Math.min(110, (contentWidth() - 8) / 3);
		int tabsLeft = this.width / 2 - (tabWidth * 3 + 8) / 2;

		for (int i = 0; i < TABS.length; i++) {
			int index = i;
			CrtButton tabButton = addRenderableWidget(CrtButton.of(Component.translatable(TABS[i]), pressed -> showTab(index), tabsLeft + i * (tabWidth + 4),
					tabsTop(), tabWidth, TAB_HEIGHT).accent(Ui.AMBER).selected(() -> this.tab == index));
			tabButton.active = index != REPLAY || this.view != null;
		}

		int buttonY = bottom() - 18;
		addRenderableWidget(CrtButton.of(Component.translatable(this.live ? "screen.polnoch.results.back_to_game" : "screen.polnoch.results.close"),
				pressed -> onClose(), this.width / 2 - 50, buttonY, 100, 16));

		if (this.tab == SUMMARY && this.view != null && this.replay.moment().isPresent()) {
			int width = Math.min(120, contentWidth() / 3);
			addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.results.moment.watch"), pressed -> watchMoment(), contentRight() - 6 - width,
					momentTop() + 1, width, 14).accent(Ui.GOLD).icon("replay"));
		}

		if (this.tab == REPLAY && this.view != null) {
			initReplay();
		}
	}

	// --- Summary --------------------------------------------------------------------------------------------------------------------------

	/** Where the best moment's block starts in the summary. */
	private int momentTop() {
		return panelBottom() - 34;
	}

	private void watchMoment() {
		if (this.view == null || this.replay.moment().isEmpty()) {
			return;
		}

		float lead = MOMENT_LEAD * 20.0F / Math.max(1, this.replay.step());
		this.view.seek(this.replay.moment().get().frame() - lead);
		this.view.setSpeed(0);
		this.view.play();
		showTab(REPLAY);
	}

	private Component momentText() {
		if (this.replay == null || this.replay.moment().isEmpty()) {
			return Component.translatable("screen.polnoch.results.moment.none");
		}

		ReplayPayload.Moment moment = this.replay.moment().get();
		String name = moment.track() >= 0 && moment.track() < this.replay.tracks().size() ? this.replay.tracks().get(moment.track()).name() : "?";
		Component enemy = moment.enemy().isEmpty() ? Component.empty() : Component.translatable(moment.enemy());
		return Component.translatable(moment.key(), name, enemy);
	}

	private void extractSummary(GuiGraphicsExtractor graphics, long age) {
		ResultsPayload r = this.results;
		int left = contentLeft();
		int top = panelTop();
		int right = contentRight();
		boolean wide = contentWidth() >= 300;

		// The rating: a letter five times the size of the text, stamped in.
		int boxX = left + 8;
		int boxY = top + 10;
		int color = ResultsHud.ratingColor(r.rating());
		graphics.fill(boxX, boxY, boxX + STAMP_BOX, boxY + STAMP_BOX, Ui.withAlpha(color, 0.12F));
		graphics.outline(boxX, boxY, STAMP_BOX, STAMP_BOX, Ui.withAlpha(color, 0.6F));

		if (age >= STAMP_AT) {
			if (!this.stamped) {
				this.stamped = true;
				ClientSound.own(this.minecraft, Sfx.UI_STAMP, SoundSource.MASTER, 0.9F, r.success() ? 1.0F : 0.8F);
			}

			// It comes down from twice its size in a tenth of a second.
			float landing = Math.clamp((age - STAMP_AT) / 120.0F, 0.0F, 1.0F);
			float scale = STAMP_SCALE * (2.0F - landing);
			float letterWidth = (Ui.width(r.rating()) - 1) * scale;
			float letterHeight = 8 * scale;
			graphics.pose().pushMatrix();
			graphics.pose().translate(boxX + (STAMP_BOX - letterWidth) / 2.0F, boxY + (STAMP_BOX - letterHeight) / 2.0F);
			graphics.pose().scale(scale, scale);
			Ui.text(graphics, r.rating(), 0, 0, color);
			graphics.pose().popMatrix();
		}

		// The word under the stamp, as wide as the stamp.
		Ui.centered(graphics, Ui.fit(Component.translatable("hud.polnoch.results.rating"), STAMP_BOX + 8), boxX + STAMP_BOX / 2, boxY + STAMP_BOX + 3,
				Ui.DIM);

		// How the round went, a line at a time.
		int textX = boxX + STAMP_BOX + 12;
		int textWidth = right - 8 - textX;
		Component[] head = {
				Component.translatable(r.trial()),
				Component.translatable(r.outcome()),
				Component.translatable("screen.polnoch.results.time_difficulty", r.time(), Component.translatable(r.difficulty())),
				r.onAir() >= 0 ? Component.translatable("screen.polnoch.results.on_air", r.onAir()) : Component.translatable("screen.polnoch.results.no_director")
		};
		int[] headColors = {Ui.AMBER, r.success() ? Ui.GREEN : Ui.RED, Ui.INK, Ui.DIM};
		int y = boxY + 1;

		for (int i = 0; i < head.length; i++) {
			if (age >= STEP * i) {
				Ui.text(graphics, Ui.fit(head[i], textWidth), textX, y, headColors[i]);
			}

			y += Ui.LINE + (i == 1 ? 3 : 1);
		}

		// The numbers, and the reward: two columns when there is room.
		Component[] numbers = {
				Component.translatable("hud.polnoch.results.progress", r.stagesDone(), r.stagesTotal(), r.tasksDone(), r.tasksTotal()),
				Component.translatable("hud.polnoch.results.team", r.detections(), r.revives()),
				r.trapsHung() > 0 ? Component.translatable("hud.polnoch.results.traps", r.trapsTriggered(), r.trapsDisarmed(), r.trapsHung())
						: Component.translatable("hud.polnoch.results.cooperative", r.cooperative())
		};
		Component[] reward = {
				Component.translatable("screen.polnoch.results.reward", String.format(Locale.ROOT, "%.1f", r.multiplier())),
				Component.translatable("screen.polnoch.results.reward_note")
		};
		int numbersTop = boxY + STAMP_BOX + 16;
		// The numbers get the larger part of the line, the reward the rest.
		int numbersWidth = wide ? (right - left - 24) * 58 / 100 : right - left - 16;
		int rewardWidth = wide ? right - left - 24 - numbersWidth : right - left - 16;
		y = numbersTop;

		for (int i = 0; i < numbers.length; i++) {
			if (age >= STAMP_AT + STEP * (i + 1)) {
				Ui.text(graphics, Ui.fit(numbers[i], numbersWidth), left + 8, y, Ui.INK);
			}

			y += Ui.LINE;
		}

		int rewardX = wide ? left + 16 + numbersWidth : left + 8;
		y = wide ? numbersTop : y + 2;

		if (age >= STAMP_AT + STEP * 4) {
			Ui.icon(graphics, "rating", rewardX, y, Ui.GOLD);
			Ui.text(graphics, Ui.fit(reward[0], rewardWidth - 12), rewardX + 12, y, Ui.GOLD);
			Ui.paragraph(graphics, reward[1], rewardX, y + Ui.LINE, rewardWidth, Ui.DIM, momentTop() - 4);
		}

		// The best moment.
		int momentY = momentTop();
		graphics.fill(left + 6, momentY - 3, right - 6, momentY - 2, Ui.withAlpha(Ui.CORNER, 0.35F));
		Ui.icon(graphics, "rating", left + 8, momentY + 4, Ui.GOLD);
		Ui.text(graphics, Component.translatable("screen.polnoch.results.moment"), left + 20, momentY + 4, Ui.GOLD);
		int buttonRoom = this.replay != null && this.replay.moment().isPresent() ? Math.min(120, contentWidth() / 3) + 10 : 0;
		Ui.paragraph(graphics, momentText(), left + 8, momentY + 4 + Ui.LINE + 1, right - left - 16 - buttonRoom, Ui.INK, panelBottom() - 2);

		// The seed is for a report of a bug, not for reading: in the corner.
		Ui.right(graphics, Component.translatable("hud.polnoch.results.seed", Long.toString(r.seed())), right - 6, top + 2, Ui.FAINT);
	}

	// --- Players ----------------------------------------------------------------------------------------------------------------------

	/** A row of the players' table. */
	private record Row(String name, int role, boolean self, int color, int[] stats) {
	}

	private List<Row> rows() {
		List<Row> rows = new ArrayList<>();

		for (ResultsPayload.Player player : this.results.players()) {
			int[] stats = null;
			int color = player.self() ? Ui.AMBER : Ui.INK;

			if (this.replay != null) {
				for (int i = 0; i < this.replay.tracks().size(); i++) {
					ReplayPayload.Track track = this.replay.tracks().get(i);

					if (track.kind() == ReplayPayload.PLAYER && track.name().equals(player.name())) {
						stats = new int[STATS.length];

						for (int s = 0; s < STATS.length; s++) {
							stats[s] = track.stat(STATS[s]);
						}

						color = this.view.colorOf(i);
					}
				}
			}

			if (stats == null) {
				stats = new int[STATS.length];
				stats[0] = player.tasks();

				for (int s = 1; s < stats.length; s++) {
					stats[s] = -1;
				}
			}

			rows.add(new Row(player.name(), player.role(), player.self(), color, stats));
		}

		return rows;
	}

	private void extractPlayers(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int left = contentLeft() + 8;
		int right = contentRight() - 8;
		int top = panelTop() + 10;
		int columns = COLUMNS.length;
		int column = Math.min(COLUMN + 8, Math.max(20, (right - left - 150) / columns));
		int numbersLeft = right - column * columns;
		int stateLeft = left + Math.max(60, (numbersLeft - left) * 55 / 100);
		Component hovered = null;

		// The heads of the columns: icons; the one under the pointer is named under the table.
		for (int c = 0; c < columns; c++) {
			int x = numbersLeft + c * column + column - Ui.ICON - 1;
			boolean over = mouseX >= x - 2 && mouseX < x + Ui.ICON + 2 && mouseY >= top - 2 && mouseY < top + Ui.ICON + 2;
			Ui.icon(graphics, COLUMNS[c][0], x, top, over ? Ui.AMBER : Ui.DIM);

			if (over) {
				hovered = Component.translatable(COLUMNS[c][1]);
			}
		}

		Ui.text(graphics, Component.translatable("screen.polnoch.results.column.player"), left, top + 1, Ui.DIM);
		Ui.text(graphics, Component.translatable("screen.polnoch.results.column.state"), stateLeft, top + 1, Ui.DIM);
		graphics.fill(left, top + Ui.ICON + 3, right, top + Ui.ICON + 4, Ui.withAlpha(Ui.CORNER, 0.35F));
		int y = top + Ui.ICON + 8;
		int limit = panelBottom() - 14;

		for (Row row : rows()) {
			if (y + Ui.LINE > limit) {
				break;
			}

			if (row.self()) {
				graphics.fill(left - 3, y - 2, right + 3, y + Ui.LINE - 1, Ui.withAlpha(Ui.AMBER, 0.08F));
			}

			graphics.fill(left, y + 1, left + 4, y + 5, row.color());
			Ui.text(graphics, Ui.fit(Component.literal((row.self() ? "▸ " : "") + row.name()), stateLeft - left - 12), left + 7, y, row.self() ? Ui.INK : Ui.DIM);
			PlayerRole role = PlayerRole.values()[Math.floorMod(row.role(), PlayerRole.values().length)];
			Ui.text(graphics, Ui.fit(Component.translatable(role.langKey()), numbersLeft - stateLeft - 4), stateLeft, y, TrialHud.roleColor(role));

			for (int c = 0; c < columns; c++) {
				int value = row.stats()[c];
				String text = value < 0 ? "—" : c == 2 && value >= 60 ? ReplayView.time(value) : Integer.toString(value);
				Ui.right(graphics, Component.literal(text), numbersLeft + (c + 1) * column - 1, y, value <= 0 ? Ui.FAINT : Ui.INK);
			}

			y += Ui.LINE + 2;
		}

		Component note = hovered != null ? hovered
				: this.replay == null ? Component.translatable("screen.polnoch.results.columns_wait") : Component.translatable("screen.polnoch.results.columns_hint");
		Ui.text(graphics, Ui.fit(note, right - left), left, panelBottom() - 12, hovered != null ? Ui.AMBER : Ui.FAINT);
	}

	// --- Replay -------------------------------------------------------------------------------------------------------------------------

	private int controlsTop() {
		return panelBottom() - 20;
	}

	private int timelineTop() {
		return controlsTop() - 14;
	}

	/** The plan starts under the line of its legend (on a narrow screen the plan would reach under the legend). */
	private int mapTop() {
		return panelTop() + 18;
	}

	private int mapBottom() {
		return timelineTop() - 12;
	}

	private void initReplay() {
		int y = controlsTop();
		int x = contentLeft() + 6;
		addRenderableWidget(CrtButton.of(Component.literal("⏮"), pressed -> this.view.seek(0), x, y, 18, 16));
		this.playButton = addRenderableWidget(CrtButton.of(playLabel(), pressed -> {
			this.view.toggle();
			pressed.setMessage(playLabel());
		}, x + 20, y, 18, 16).accent(Ui.GREEN));
		this.speedButton = addRenderableWidget(CrtButton.of(speedLabel(), pressed -> {
			this.view.nextSpeed();
			pressed.setMessage(speedLabel());
		}, x + 40, y, 28, 16).accent(Ui.AMBER));
		int next = x + 70;

		if (this.replay.levels().size() > 1) {
			this.floorButton = addRenderableWidget(CrtButton.of(floorLabel(), pressed -> {
				this.view.nextFloor();
				pressed.setMessage(floorLabel());
			}, next, y, 76, 16).accent(Ui.CYAN));
			next += 78;
		} else {
			this.floorButton = null;
		}

		if (this.replay.moment().isPresent() && next + 90 < contentRight() - 60) {
			addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.results.moment.jump"), pressed -> watchMoment(), next, y, 88, 16)
					.accent(Ui.GOLD).icon("rating"));
		}
	}

	private Component playLabel() {
		return Component.literal(this.view != null && this.view.playing() ? "⏸" : "▶");
	}

	private Component speedLabel() {
		float speed = ReplayView.SPEEDS[this.view == null ? 0 : this.view.speed()];
		return Component.literal("×" + (int) speed);
	}

	private Component floorLabel() {
		if (this.view == null || this.view.floorChoice() < 0) {
			return Component.translatable("screen.polnoch.results.floor.auto", this.view == null ? 1 : this.view.floor() + 1);
		}

		return Component.translatable("screen.polnoch.results.floor", this.view.floorChoice() + 1, this.replay.levels().size());
	}

	private void extractReplay(GuiGraphicsExtractor graphics) {
		int left = contentLeft() + 6;
		int right = contentRight() - 6;
		this.view.advance();
		this.view.extract(graphics, left, mapTop(), right - left, mapBottom() - mapTop());

		if (this.playButton != null) {
			this.playButton.setMessage(playLabel());
		}

		if (this.floorButton != null) {
			this.floorButton.setMessage(floorLabel());
		}

		// The legend over the plan: you, the group, the enemies.
		int legendX = left + 2;
		int legendY = panelTop() + 6;
		legendX = legend(graphics, legendX, legendY, Ui.AMBER, Component.translatable("screen.polnoch.results.legend.you"));
		legendX = legend(graphics, legendX, legendY, Ui.CYAN, Component.translatable("screen.polnoch.results.legend.group"));
		legend(graphics, legendX, legendY, Ui.RED, Component.translatable("screen.polnoch.results.legend.enemies"));

		this.view.timeline(graphics, left, timelineTop(), right - left, 8);
		Ui.right(graphics, Component.literal(this.view.clock()), right, controlsTop() + 4, Ui.INK);
	}

	private int legend(GuiGraphicsExtractor graphics, int x, int y, int color, Component text) {
		graphics.fill(x, y + 2, x + 4, y + 6, color);
		Ui.text(graphics, text, x + 6, y, Ui.DIM);
		return x + 6 + Ui.width(text) + 8;
	}

	private boolean onTimeline(double x, double y) {
		int left = contentLeft() + 6;
		int right = contentRight() - 6;
		return x >= left && x <= right && y >= timelineTop() - 4 && y <= timelineTop() + 12;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (this.tab == REPLAY && this.view != null && event.button() == 0 && onTimeline(event.x(), event.y())) {
			this.dragging = true;
			this.view.seekAt(event.x(), contentLeft() + 6, contentWidth() - 12);
			return true;
		}

		this.dragging = false;
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (this.dragging && this.view != null) {
			this.view.seekAt(event.x(), contentLeft() + 6, contentWidth() - 12);
			return true;
		}

		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		this.dragging = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (this.tab == REPLAY && this.view != null) {
			float second = 20.0F / Math.max(1, this.replay.step());

			switch (event.key()) {
				case InputConstants.KEY_SPACE -> {
					this.view.toggle();
					return true;
				}
				case InputConstants.KEY_LEFT -> {
					this.view.seek(this.view.frame() - 5 * second);
					return true;
				}
				case InputConstants.KEY_RIGHT -> {
					this.view.seek(this.view.frame() + 5 * second);
					return true;
				}
				default -> {
				}
			}
		}

		return super.keyPressed(event);
	}

	// --- The screen --------------------------------------------------------------------------------------------------------------------

	@Override
	public void tick() {
		super.tick();

		if (this.live) {
			if (ResultsHud.results() == null) {
				// The players went home: the results go with the round (the lobby has them again).
				this.minecraft.gui.setScreen(null);
				return;
			}

			if (this.replay == null && ResultsHud.replay() != null) {
				useReplay(ResultsHud.replay());
				rebuildWidgets();
			}
		}
	}

	@Override
	protected void extractPanels(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		Component label = Component.translatable(TABS[this.tab]);
		panel(graphics, contentLeft(), panelTop(), contentWidth(), panelBottom() - panelTop(), label);
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		long age = System.currentTimeMillis() - this.openedAt;

		switch (this.tab) {
			case PLAYERS -> extractPlayers(graphics, mouseX, mouseY);
			case REPLAY -> {
				if (this.view != null) {
					extractReplay(graphics);
				} else {
					Ui.centered(graphics, Component.translatable("screen.polnoch.results.replay_wait"), this.width / 2, (panelTop() + panelBottom()) / 2, Ui.DIM);
				}
			}
			default -> extractSummary(graphics, age);
		}
	}

	@Override
	public void removed() {
		super.removed();

		if (this.view != null) {
			this.view.release();
		}
	}

	/** The players who played, by name (for a check of the client test). */
	public List<String> players() {
		return this.results.players().stream().map(ResultsPayload.Player::name).toList();
	}

	/** The best moment as it reads, if there was one. */
	public Optional<String> moment() {
		return this.replay == null || this.replay.moment().isEmpty() ? Optional.empty() : Optional.of(momentText().getString());
	}
}
