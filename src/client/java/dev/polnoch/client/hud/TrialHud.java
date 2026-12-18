package dev.polnoch.client.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.broadcast.ClientBroadcast;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.BroadcastPayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.RoundState;

/**
 * The way and the round (stage 11; v0.6.2, Issue #22: «нужно только необходимое и чтобы оно было более центрично, а не
 * бегать глазами по углам экрана в тонне текста»).
 *
 * <ul>
 * <li><b>the task</b>, one line under the compass: the first task of the stage still to do — its box, its words, its
 *     count, «+2» when two more are open beside it; the stage, when all of them are done; before the play, the state of
 *     the round and its status. A task done or opened, a new stage come as cards ({@code Notices}) under it;</li>
 * <li><b>the room</b> the player is in, under the task, dim («Б · Палата № 2»);</li>
 * <li><b>the clock</b> right of the compass's strip (red and blinking in its last minute);</li>
 * <li><b>the overview</b> — while the key of the player list is held (Tab), in the middle of the screen: the trial and
 *     its clock, the stage and every task of it, the team — each teammate's state and room —, the rating of the broadcast
 *     and the keys of the round. The corners of the screen hold nothing in play: the panels «ЗАДАНИЕ» and «ГРУППА» of
 *     stage 11 are gone.</li>
 * </ul>
 * All texts are lang keys sent by the server and translated here.
 */
public final class TrialHud {
	public static final Identifier ID = Polnoch.id("trial_hud");
	public static final Identifier OVERVIEW_ID = Polnoch.id("trial_overview");
	private static final int PAD = 6;
	/** The widest the line of the task gets: wider, a line is no longer read at a glance. */
	private static final int TASK_WIDTH = 300;
	/** The overview: its widest, and the most lines a task's text takes in it. */
	private static final int OVERVIEW_WIDTH = 300;
	private static final int OVERVIEW_TASK_LINES = 2;
	/** The clock stands this far right of the compass's strip: past the arrow of a mark behind it (2 + 6 + a gap). */
	private static final int CLOCK_GAP = 11;

	private TrialHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(TrialHud::extract));
	}

	/** The overview is drawn over the rest of the HUD: {@code PolnochClient} registers it after everything else. */
	public static void registerOverview() {
		HudElementRegistry.addLast(OVERVIEW_ID, HudLayout.shown(TrialHud::overview));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		TrialHudPayload hud = ClientTrialState.hud();
		Minecraft minecraft = Minecraft.getInstance();
		int top = HudLayout.wayTop(graphics.guiWidth());
		// Outside a round (the lobby) the cards come at the top of the screen; in one, under the compass and the way.
		HudLayout.setCenterTop(hud.active() ? top : 8);

		if (!hud.active() || ResultsHud.results() != null || minecraft.player == null || overviewOpen(minecraft)) {
			return;
		}

		clock(graphics, hud);
		int y = task(graphics, hud, top);
		y = room(graphics, hud, y);
		HudLayout.setCenterTop(y + 2);
	}

	// --- The line of the task -------------------------------------------------------------------------------------

	/** The first task of the stage still to do, and how many more are open beside it. */
	record Current(TrialHudPayload.Line line, int more) {
	}

	/**
	 * Which task the line under the compass names: the first open, not done task that is not optional; failing one, the
	 * first open optional one; none when every open task is done (the stage is the line then).
	 */
	static Optional<Current> current(List<TrialHudPayload.Line> lines) {
		List<TrialHudPayload.Line> open = lines.stream().filter(line -> !line.has(TrialHudPayload.Line.DONE) && !line.has(TrialHudPayload.Line.LOCKED))
				.toList();
		Optional<TrialHudPayload.Line> first = open.stream().filter(line -> !line.has(TrialHudPayload.Line.OPTIONAL)).findFirst()
				.or(() -> open.stream().findFirst());
		return first.map(line -> new Current(line, open.size() - 1));
	}

	/** The line under the compass; returns where the next line goes. */
	private static int task(GuiGraphicsExtractor graphics, TrialHudPayload hud, int y) {
		RoundState state = RoundState.values()[Math.floorMod(hud.state(), RoundState.values().length)];
		String icon = null;
		Component text;
		Component right = Component.empty();
		int color = Ui.INK;

		if (hud.stage().isEmpty()) {
			text = hud.status().isEmpty() ? Component.translatable("hud.polnoch.objective.state", Component.translatable(state.langKey()))
					: Component.translatable(hud.status(), hud.statusArg());
			color = Ui.AMBER;
		} else {
			Optional<Current> current = current(hud.lines());

			if (current.isPresent()) {
				TrialHudPayload.Line line = current.get().line();
				boolean optional = line.has(TrialHudPayload.Line.OPTIONAL);
				icon = optional ? "optional" : "task";
				text = Component.translatable(line.title());
				color = optional ? Ui.DIM : Ui.INK;
				String count = line.target() > 1 ? line.progress() + "/" + line.target() : "";
				String more = current.get().more() > 0 ? "+" + current.get().more() : "";
				right = Component.literal((count + (count.isEmpty() || more.isEmpty() ? "" : " ") + more).trim());
			} else {
				text = Component.translatable("hud.polnoch.objective.stage", hud.stageIndex(), hud.stageCount(), Component.translatable(hud.stage()));
				color = Ui.AMBER;
			}
		}

		return line(graphics, y, icon, text, right, color, Ui.withAlpha(Ui.GLASS, 0.8F));
	}

	/** The room the player is in, dim, under the task. */
	private static int room(GuiGraphicsExtractor graphics, TrialHudPayload hud, int y) {
		String place = VanillaHud.inPlay() ? hud.team().stream().filter(TrialHudPayload.Mate::self).map(TrialHudPayload.Mate::place).findFirst().orElse("")
				: "";

		if (place.isEmpty()) {
			return y;
		}

		return line(graphics, y, null, Component.translatable(place), Component.empty(), Ui.DIM, 0);
	}

	/** One centred line with an icon and a right part, on a dark backing when asked; returns where the next goes. */
	private static int line(GuiGraphicsExtractor graphics, int y, String icon, Component text, Component right, int color, int backing) {
		int room = Math.min(TASK_WIDTH, HudLayout.centerRoom(graphics.guiWidth(), y - 2, y + Ui.LINE));
		int iconWidth = icon == null ? 0 : Ui.ICON + 3;
		int rightWidth = Ui.width(right) > 0 ? Ui.width(right) + 5 : 0;
		Component fitted = Ui.fit(text, Math.max(20, room - iconWidth - rightWidth));
		int width = iconWidth + Ui.width(fitted) + rightWidth;
		int x = graphics.guiWidth() / 2 - width / 2;

		if (backing != 0) {
			graphics.fill(x - 4, y - 2, x + width + 4, y + Ui.LINE - 1, backing);
		}

		if (icon != null) {
			Ui.icon(graphics, icon, x, y - 1, color);
		}

		Ui.text(graphics, fitted, x + iconWidth, y, color);

		if (rightWidth > 0) {
			Ui.text(graphics, right, x + iconWidth + Ui.width(fitted) + 5, y, Ui.DIM);
		}

		return y + Ui.LINE + 1;
	}

	/** The clock of the round right of the compass's strip, or at the top of the middle when the compass is off. */
	private static void clock(GuiGraphicsExtractor graphics, TrialHudPayload hud) {
		RoundState state = RoundState.values()[Math.floorMod(hud.state(), RoundState.values().length)];
		int seconds = hud.seconds();

		if (seconds <= 0 && state != RoundState.PLAYING) {
			return;
		}

		Component timer = Component.literal(String.format("%d:%02d", seconds / 60, seconds % 60));
		boolean last = state == RoundState.PLAYING && seconds <= 60;
		int color = last ? (Ui.blink(500) ? Ui.RED : Ui.ORANGE) : Ui.DIM;
		int compass = HudLayout.compassWidth(graphics.guiWidth());

		if (compass > 0) {
			// Past the arrow the compass puts at its right edge for a mark behind the strip (CompassHud.mark).
			Ui.text(graphics, timer, (graphics.guiWidth() + compass) / 2 + CLOCK_GAP, HudLayout.COMPASS_TOP + 3, color);
		} else {
			Ui.centered(graphics, timer, graphics.guiWidth() / 2, HudLayout.COMPASS_TOP, color);
		}
	}

	// --- The overview (Tab) ---------------------------------------------------------------------------------------

	/** Whether the player holds the key of the player list in a round: the overview is up. */
	public static boolean overviewOpen(Minecraft minecraft) {
		return minecraft.player != null && ClientTrialState.hud().active() && ResultsHud.results() == null && minecraft.options.keyPlayerList.isDown();
	}

	private record Row(String icon, Component text, Component right, int color, int iconColor) {
	}

	private static void overview(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!overviewOpen(minecraft)) {
			return;
		}

		TrialHudPayload hud = ClientTrialState.hud();
		RoundState state = RoundState.values()[Math.floorMod(hud.state(), RoundState.values().length)];
		int width = Math.min(OVERVIEW_WIDTH, graphics.guiWidth() - 2 * HudLayout.EDGE);
		int inner = width - PAD * 2;
		List<List<Row>> sections = new ArrayList<>();

		// The stage and its tasks.
		List<Row> tasks = new ArrayList<>();

		if (!hud.stage().isEmpty()) {
			tasks.add(new Row(null, Component.translatable("hud.polnoch.objective.stage", hud.stageIndex(), hud.stageCount(),
					Component.translatable(hud.stage())), Component.empty(), Ui.AMBER, 0));

			for (TrialHudPayload.Line line : hud.lines()) {
				boolean done = line.has(TrialHudPayload.Line.DONE);
				boolean locked = line.has(TrialHudPayload.Line.LOCKED);
				boolean optional = line.has(TrialHudPayload.Line.OPTIONAL);
				String icon = done ? "task_done" : locked ? "lock" : optional ? "optional" : "task";
				int color = done ? Ui.GREEN : locked ? Ui.FAINT : optional ? Ui.DIM : Ui.INK;
				Component count = line.target() > 1 ? Component.literal(line.progress() + "/" + line.target()) : Component.empty();
				tasks.add(new Row(icon, Component.translatable(line.title()), count, color, color));
			}
		} else {
			tasks.add(new Row(null, Component.translatable("hud.polnoch.objective.state", Component.translatable(state.langKey())), Component.empty(),
					Ui.AMBER, 0));
		}

		if (!hud.status().isEmpty()) {
			tasks.add(new Row(null, Component.translatable(hud.status(), hud.statusArg()), Component.empty(), Ui.GOLD, 0));
		}

		sections.add(tasks);

		// The team.
		List<Row> team = new ArrayList<>();

		for (TrialHudPayload.Mate mate : hud.team()) {
			PlayerRole role = PlayerRole.values()[Math.floorMod(mate.role(), PlayerRole.values().length)];
			int color = roleColor(role);
			Component name = Component.literal(mate.name());
			Component where = mate.place().isEmpty() ? Component.empty() : Component.translatable(mate.place());
			team.add(new Row(roleIcon(role), mate.self() ? name.copy().append(Component.translatable("hud.polnoch.overview.you")) : name, state(mate),
					Ui.INK, color));

			if (!mate.place().isEmpty()) {
				team.add(new Row(null, where, Component.empty(), Ui.FAINT, 0));
			}
		}

		if (team.isEmpty()) {
			PlayerRole role = PlayerRole.values()[Math.floorMod(hud.role(), PlayerRole.values().length)];
			team.add(new Row(null, Component.translatable("hud.polnoch.trial.role", Component.translatable(role.langKey())), Component.empty(), Ui.DIM, 0));
		}

		sections.add(team);

		// The broadcast.
		BroadcastPayload broadcast = ClientBroadcast.broadcast();

		if (broadcast.active()) {
			sections.add(List.of(new Row(null, Component.translatable("hud.polnoch.overview.broadcast", BroadcastHud.rating(broadcast), BroadcastHud.multiplier(broadcast)),
					Component.empty(), Ui.DIM, 0)));
		}

		// The keys of the round.
		sections.add(List.of(new Row(null, keys(minecraft), Component.empty(), Ui.FAINT, 0)));

		// Measure: each row wraps in its room (a task in two lines at most).
		Component title = Component.translatable(hud.trial());
		int seconds = hud.seconds();
		Component timer = Component.literal(String.format("%d:%02d", seconds / 60, seconds % 60));
		List<List<List<Component>>> wrapped = new ArrayList<>();
		int lines = 1;

		for (List<Row> section : sections) {
			List<List<Component>> rows = new ArrayList<>();

			for (Row row : section) {
				int left = row.icon() == null ? 0 : Ui.ICON + 3;
				int rightWidth = Ui.width(row.right()) > 0 ? Ui.width(row.right()) + 6 : 0;
				List<Component> text = Ui.wrap(row.text(), inner - left - rightWidth, inner - left, OVERVIEW_TASK_LINES);
				rows.add(text);
				lines += text.size();
			}

			wrapped.add(rows);
		}

		int height = PAD * 2 + lines * Ui.LINE + (sections.size()) * 5;
		int x = graphics.guiWidth() / 2 - width / 2;
		int y = Math.max(HudLayout.wayTop(graphics.guiWidth()), graphics.guiHeight() / 2 - height / 2);
		Ui.panel(graphics, x, y, width, height);
		int textY = y + PAD + 1;
		boolean last = state == RoundState.PLAYING && seconds <= 60;
		Ui.text(graphics, Ui.fit(title, inner - Ui.width(timer) - 8), x + PAD, textY, Ui.DIM);
		Ui.right(graphics, timer, x + width - PAD, textY, last ? (Ui.blink(500) ? Ui.RED : Ui.ORANGE) : Ui.INK);
		textY += Ui.LINE + 2;
		boolean blink = Ui.blink(400);

		for (int s = 0; s < sections.size(); s++) {
			graphics.fill(x + PAD, textY - 2, x + width - PAD, textY - 1, Ui.withAlpha(Ui.BEZEL, 0.9F));
			textY += 3;
			List<Row> section = sections.get(s);

			for (int r = 0; r < section.size(); r++) {
				Row row = section.get(r);
				int left = x + PAD;

				if (row.icon() != null) {
					boolean downed = "cross".equals(row.icon());
					Ui.icon(graphics, row.icon(), left, textY - 1, downed && !blink ? Ui.RED_DIM : row.iconColor());
					left += Ui.ICON + 3;
				}

				if (Ui.width(row.right()) > 0) {
					Ui.right(graphics, row.right(), x + width - PAD, textY, row.iconColor() != 0 ? row.iconColor() : row.color());
				}

				for (Component text : wrapped.get(s).get(r)) {
					Ui.text(graphics, text, left, textY, row.color());
					textY += Ui.LINE;
				}
			}

			textY += 2;
		}
	}

	/** «[N] ПНВ · [R] модуль · [V] метка · [B] дыхание» — the keys of the round, as the player has them. */
	private static Component keys(Minecraft minecraft) {
		Component separator = Component.literal(" · ");
		return Component.empty().append(key(ClientGear.nightVisionKey(), "hud.polnoch.overview.key.night_vision")).append(separator)
				.append(key(ClientGear.moduleKey(), "hud.polnoch.overview.key.module")).append(separator)
				.append(key(ClientPings.key(), "hud.polnoch.overview.key.ping")).append(separator)
				.append(key(ClientStealth.breathKey(), "hud.polnoch.overview.key.breath"));
	}

	private static Component key(KeyMapping key, String what) {
		return Component.literal("[").append(key.getTranslatedKeyMessage()).append("] ").append(Component.translatable(what));
	}

	private static String roleIcon(PlayerRole role) {
		return switch (role) {
			case DOWNED -> "cross";
			case OUT, SPECTATOR -> "out";
			case ESCAPED -> "escaped";
			default -> "person";
		};
	}

	private static Component state(TrialHudPayload.Mate mate) {
		PlayerRole role = PlayerRole.values()[Math.floorMod(mate.role(), PlayerRole.values().length)];
		return role == PlayerRole.DOWNED ? Component.translatable("hud.polnoch.team.downed.short", mate.seconds()) : Component.translatable(role.langKey());
	}

	/** The colour of a player's state in the overview and on the results screen. */
	public static int roleColor(PlayerRole role) {
		return switch (role) {
			case INTACT -> Ui.GREEN;
			case WOUNDED -> Ui.AMBER;
			case BADLY_WOUNDED -> Ui.ORANGE;
			case DOWNED -> Ui.RED;
			case ESCAPED -> Ui.BLUE;
			case OUT, SPECTATOR -> Ui.FAINT;
		};
	}
}
