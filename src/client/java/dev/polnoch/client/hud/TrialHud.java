package dev.polnoch.client.hud;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.RoundState;

/**
 * The objective and the team (stage 11, in place of the text panel of stage 1).
 *
 * <ul>
 * <li><b>«ЗАДАНИЕ»</b> at the top left: the trial, its clock on the panel's edge (red in its last minute), the stage — its
 *     number and name — and its tasks: a box for a task, a ticked box for a done one, a padlock for one that is not open
 *     yet, a diamond for an optional one, with the count where a task needs several; before the play — the state of
 *     the round and its status (gathering, the pavilion loading). A task is read whole: its text goes on in up to
 *     three lines, in fewer when the panel would reach «СОСТОЯНИЕ».</li>
 * <li><b>«ГРУППА»</b> at the top right while the round plays, under «ЭФИР»: every teammate — their state as a mark and a
 *     word (the unconscious blink with the seconds left), the room they are in under the name (left out when the column
 *     has no room down to «ЗАМЕТНОСТЬ»). The player's own state is «СОСТОЯНИЕ», their room is under the compass.</li>
 * </ul>
 * The panels stop short of the compass and say where they ended ({@link HudLayout}). All texts are lang keys sent by
 * the server and translated here.
 */
public final class TrialHud {
	public static final Identifier ID = Polnoch.id("trial_hud");
	private static final int PAD = 5;
	/** The most lines the text of a task takes. */
	private static final int TASK_LINES = 3;

	private TrialHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(TrialHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		TrialHudPayload hud = ClientTrialState.hud();
		Minecraft minecraft = Minecraft.getInstance();
		HudLayout.clearColumns(graphics.guiWidth());

		if (!hud.active() || ResultsHud.results() != null || minecraft.player == null) {
			return;
		}

		int width = HudLayout.columnWidth(graphics.guiWidth());
		objective(graphics, hud, HudLayout.EDGE, HudLayout.leftTop(), width, HudLayout.cornerTop() - 2);
		List<TrialHudPayload.Mate> mates = hud.team().stream().filter(mate -> !mate.self()).toList();

		if (!mates.isEmpty()) {
			team(graphics, mates, HudLayout.rightTop(), width, HudLayout.rightCornerTop() - 2);
		}
	}

	private record Row(String icon, Component text, Component right, int color) {
	}

	/** The panel «ЗАДАНИЕ», down to {@code limit} at most. */
	private static void objective(GuiGraphicsExtractor graphics, TrialHudPayload hud, int x, int y, int maxWidth, int limit) {
		RoundState state = RoundState.values()[Math.floorMod(hud.state(), RoundState.values().length)];
		List<Row> rows = new ArrayList<>();
		boolean playing = state == RoundState.PLAYING;

		if (!hud.stage().isEmpty()) {
			rows.add(new Row(null, Component.translatable("hud.polnoch.objective.stage", hud.stageIndex(), hud.stageCount(),
					Component.translatable(hud.stage())), Component.empty(), Ui.AMBER));

			for (TrialHudPayload.Line line : hud.lines()) {
				boolean done = line.has(TrialHudPayload.Line.DONE);
				boolean locked = line.has(TrialHudPayload.Line.LOCKED);
				boolean optional = line.has(TrialHudPayload.Line.OPTIONAL);
				String icon = done ? "task_done" : locked ? "lock" : optional ? "optional" : "task";
				Component count = line.target() > 1 ? Component.literal(line.progress() + "/" + line.target()) : Component.empty();
				int color = done ? Ui.GREEN : locked ? Ui.FAINT : optional ? Ui.DIM : Ui.INK;
				rows.add(new Row(icon, Component.translatable(line.title()), count, color));
			}
		} else {
			rows.add(new Row(null, Component.translatable("hud.polnoch.objective.state", Component.translatable(state.langKey())), Component.empty(),
					Ui.AMBER));
		}

		if (!hud.status().isEmpty()) {
			rows.add(new Row(null, Component.translatable(hud.status(), hud.statusArg()), Component.empty(), Ui.GOLD));
		}

		if (hud.team().isEmpty()) {
			PlayerRole role = PlayerRole.values()[Math.floorMod(hud.role(), PlayerRole.values().length)];
			rows.add(new Row(null, Component.translatable("hud.polnoch.trial.role", Component.translatable(role.langKey())), Component.empty(), Ui.DIM));
		}

		Component label = Component.translatable("hud.polnoch.objective.label");
		Component title = Component.translatable(hud.trial());
		int seconds = hud.seconds();
		Component timer = Component.literal(String.format("%d:%02d", seconds / 60, seconds % 60));
		// The clock is on the panel's top edge, right of its label: the trial's name has the whole line.
		int needed = Math.max(Ui.width(title), Ui.width(label) + Ui.width(timer) + 16);

		for (Row row : rows) {
			needed = Math.max(needed, (row.icon() == null ? 0 : Ui.ICON + 3) + Ui.width(row.text()) + (Ui.width(row.right()) > 0 ? Ui.width(row.right()) + 6 : 0));
		}

		int width = Math.min(maxWidth, needed + PAD * 2);
		int inner = width - PAD * 2;
		List<Component> titleLines = List.of();
		List<List<Component>> rowLines = new ArrayList<>();
		int height = 0;

		for (int most = TASK_LINES; most >= 1; most--) {
			titleLines = Ui.wrap(title, inner, inner, Math.min(2, most));
			rowLines = new ArrayList<>();
			int lines = titleLines.size();

			for (Row row : rows) {
				int left = row.icon() == null ? 0 : Ui.ICON + 3;
				int rightWidth = Ui.width(row.right());
				List<Component> wrapped = Ui.wrap(row.text(), inner - left - (rightWidth > 0 ? rightWidth + 6 : 0), inner - left, most);
				rowLines.add(wrapped);
				lines += wrapped.size();
			}

			height = PAD * 2 + Ui.LINE * lines + 2;

			if (y + height <= limit) {
				break;
			}
		}

		Ui.panel(graphics, x, y, width, height);
		Ui.label(graphics, label, x + 6, y - 4, Ui.DIM);
		int timerColor = playing && seconds <= 60 ? (Ui.blink(500) ? Ui.RED : Ui.ORANGE) : Ui.INK;
		Ui.label(graphics, timer, x + width - 6 - Ui.width(timer), y - 4, timerColor);
		int textY = y + PAD + 1;

		for (Component line : titleLines) {
			Ui.text(graphics, line, x + PAD, textY, Ui.DIM);
			textY += Ui.LINE;
		}

		textY += 2;
		graphics.fill(x + PAD, textY - 2, x + width - PAD, textY - 1, Ui.withAlpha(Ui.BEZEL, 0.9F));

		for (int i = 0; i < rows.size(); i++) {
			Row row = rows.get(i);
			int left = x + PAD;

			if (row.icon() != null) {
				Ui.icon(graphics, row.icon(), left, textY - 1, row.color());
				left += Ui.ICON + 3;
			}

			if (Ui.width(row.right()) > 0) {
				Ui.right(graphics, row.right(), x + width - PAD, textY, row.color());
			}

			for (Component line : rowLines.get(i)) {
				Ui.text(graphics, line, left, textY, row.color());
				textY += Ui.LINE;
			}
		}

		HudLayout.setLeft(y + height, x + width);
	}

	/** The panel «ГРУППА» at the top right: the teammates, down to {@code limit} at most. */
	private static void team(GuiGraphicsExtractor graphics, List<TrialHudPayload.Mate> mates, int y, int maxWidth, int limit) {
		Component label = Component.translatable("hud.polnoch.team.label");
		int needed = Ui.width(label) + 12 - Ui.ICON - 3;

		for (TrialHudPayload.Mate mate : mates) {
			needed = Math.max(needed, Ui.width(name(mate)) + 6 + Ui.width(state(mate)));

			if (!mate.place().isEmpty()) {
				needed = Math.max(needed, Ui.width(Component.translatable(mate.place())));
			}
		}

		int width = Math.min(maxWidth, needed + PAD * 2 + Ui.ICON + 3);
		int room = width - PAD * 2 - Ui.ICON - 3;
		// The rooms of the teammates under their names, while the column has room for them.
		boolean places = y + PAD * 2 + lines(mates, room, true) * Ui.LINE <= limit;
		int height = PAD * 2 + lines(mates, room, places) * Ui.LINE;
		int x = graphics.guiWidth() - HudLayout.EDGE - width;
		Ui.panel(graphics, x, y, width, height);
		Ui.label(graphics, label, x + 6, y - 4, Ui.DIM);
		int textY = y + PAD + 1;
		int left = x + PAD + Ui.ICON + 3;
		boolean blink = Ui.blink(400);

		// The name first: its state stays next to it when both fit, otherwise it goes under the name, with the room.
		for (TrialHudPayload.Mate mate : mates) {
			PlayerRole role = PlayerRole.values()[Math.floorMod(mate.role(), PlayerRole.values().length)];
			int color = roleColor(role);
			String icon = switch (role) {
				case DOWNED -> "cross";
				case OUT, SPECTATOR -> "out";
				case ESCAPED -> "escaped";
				default -> "person";
			};
			boolean downed = role == PlayerRole.DOWNED;
			int stateColor = downed && blink ? Ui.INK : color;
			Ui.icon(graphics, icon, x + PAD, textY - 1, downed && !blink ? Ui.RED_DIM : color);
			Component state = state(mate);
			Component name = name(mate);
			boolean place = places && !mate.place().isEmpty();

			if (together(mate, room)) {
				Ui.right(graphics, state, x + width - PAD, textY, stateColor);
				Ui.text(graphics, name, left, textY, Ui.INK);
				textY += Ui.LINE;

				if (place) {
					Ui.text(graphics, Ui.fit(Component.translatable(mate.place()), room), left, textY, Ui.FAINT);
					textY += Ui.LINE;
				}
			} else {
				Ui.text(graphics, Ui.fit(name, room), left, textY, Ui.INK);
				textY += Ui.LINE;
				int stateWidth = Math.min(Ui.width(state), room);
				Ui.text(graphics, Ui.fit(state, room), left, textY, stateColor);

				if (place && stateWidth + 12 < room) {
					Ui.text(graphics, Ui.fit(Component.literal("· ").append(Component.translatable(mate.place())), room - stateWidth - 4), left + stateWidth + 4,
							textY, Ui.FAINT);
				}

				textY += Ui.LINE;
			}
		}

		HudLayout.setRight(y + height, x);
	}

	/** How many lines the team takes: a line for a name with its state, one more for the room or a state under the name. */
	private static int lines(List<TrialHudPayload.Mate> mates, int room, boolean places) {
		int lines = 0;

		for (TrialHudPayload.Mate mate : mates) {
			lines += together(mate, room) ? (places && !mate.place().isEmpty() ? 2 : 1) : 2;
		}

		return lines;
	}

	private static Component name(TrialHudPayload.Mate mate) {
		return Component.literal(mate.name());
	}

	private static Component state(TrialHudPayload.Mate mate) {
		PlayerRole role = PlayerRole.values()[Math.floorMod(mate.role(), PlayerRole.values().length)];
		return role == PlayerRole.DOWNED ? Component.translatable("hud.polnoch.team.downed.short", mate.seconds()) : Component.translatable(role.langKey());
	}

	/** Whether the name and the state of a teammate fit in one line. */
	private static boolean together(TrialHudPayload.Mate mate, int room) {
		return Ui.width(name(mate)) + 6 + Ui.width(state(mate)) <= room;
	}

	/** The colour of a player's state in the team panel and on the results screen. */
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
