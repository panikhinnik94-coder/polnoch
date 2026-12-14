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
 * The objective and the team (stage 11, in place of the text panel of stage 1): the top left of the screen.
 *
 * <ul>
 * <li><b>«ЗАДАНИЕ»</b>: the trial and the clock of the round (red in its last minute), the stage — its number and name —
 *     and its tasks: a box for a task, a ticked box for a done one, a padlock for one that is not open yet, a diamond for
 *     an optional one, with the count where a task needs several; before the play — the state of the round and its
 *     status (gathering, the pavilion loading).</li>
 * <li><b>«ГРУППА»</b> under it while the round plays: every player — their state as a mark and a word (the unconscious
 *     blink with the seconds left), the room they are in under the name; the player themselves is marked «▸».</li>
 * </ul>
 * The panels stop short of the compass and cut what does not fit ({@link HudLayout}). All texts are lang keys sent by the
 * server and translated here.
 */
public final class TrialHud {
	public static final Identifier ID = Polnoch.id("trial_hud");
	private static final int PAD = 5;

	private TrialHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, TrialHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		TrialHudPayload hud = ClientTrialState.hud();
		Minecraft minecraft = Minecraft.getInstance();
		HudLayout.setLeftBottom(HudLayout.leftTop());

		if (!hud.active() || ResultsHud.results() != null || minecraft.player == null) {
			return;
		}

		int width = HudLayout.leftWidth(graphics.guiWidth());
		int x = HudLayout.EDGE;
		int y = HudLayout.leftTop();
		int bottom = objective(graphics, hud, x, y, width);

		if (!hud.team().isEmpty()) {
			bottom = team(graphics, hud, x, bottom + 9, width);
		}

		HudLayout.setLeftBottom(bottom);
	}

	private record Row(String icon, Component text, Component right, int color) {
	}

	/** The panel «ЗАДАНИЕ»; returns its bottom. */
	private static int objective(GuiGraphicsExtractor graphics, TrialHudPayload hud, int x, int y, int maxWidth) {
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

		Component title = Component.translatable(hud.trial());
		int seconds = hud.seconds();
		Component timer = Component.literal(String.format("%d:%02d", seconds / 60, seconds % 60));
		int timerWidth = Ui.width(timer);
		int needed = Ui.width(title) + timerWidth + 6;

		for (Row row : rows) {
			needed = Math.max(needed, (row.icon() == null ? 0 : Ui.ICON + 3) + Ui.width(row.text()) + (Ui.width(row.right()) > 0 ? Ui.width(row.right()) + 6 : 0));
		}

		int width = Math.min(maxWidth, needed + PAD * 2);
		int inner = width - PAD * 2;
		// A line that does not fit goes on a second line rather than being cut: a task must be read whole.
		List<Component> titleLines = Ui.wrap(title, inner - timerWidth - 6, inner, 2);
		List<List<Component>> rowLines = new ArrayList<>();
		int lines = titleLines.size();

		for (Row row : rows) {
			int left = row.icon() == null ? 0 : Ui.ICON + 3;
			int rightWidth = Ui.width(row.right());
			List<Component> wrapped = Ui.wrap(row.text(), inner - left - (rightWidth > 0 ? rightWidth + 6 : 0), inner - left, 2);
			rowLines.add(wrapped);
			lines += wrapped.size();
		}

		int height = PAD * 2 + Ui.LINE * lines + 2;
		Ui.panel(graphics, x, y, width, height);
		Ui.label(graphics, Component.translatable("hud.polnoch.objective.label"), x + 6, y - 4, Ui.DIM);
		int textY = y + PAD + 1;
		int timerColor = playing && seconds <= 60 ? (Ui.blink(500) ? Ui.RED : Ui.ORANGE) : Ui.INK;
		Ui.right(graphics, timer, x + width - PAD, textY, timerColor);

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

		return y + height;
	}

	/** The panel «ГРУППА»; returns its bottom. */
	private static int team(GuiGraphicsExtractor graphics, TrialHudPayload hud, int x, int y, int maxWidth) {
		int width = maxWidth;
		int room = width - PAD * 2 - Ui.ICON - 3;
		boolean blink = Ui.blink(400);
		int lines = 0;

		// The name first: its state stays next to it when both fit, otherwise it goes under the name, with the room.
		for (TrialHudPayload.Mate mate : hud.team()) {
			lines += together(mate, room) ? (mate.place().isEmpty() ? 1 : 2) : 2;
		}

		int height = PAD * 2 + lines * Ui.LINE;
		Ui.panel(graphics, x, y, width, height);
		Ui.label(graphics, Component.translatable("hud.polnoch.team.label"), x + 6, y - 4, Ui.DIM);
		int textY = y + PAD + 1;
		int left = x + PAD + Ui.ICON + 3;

		for (TrialHudPayload.Mate mate : hud.team()) {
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

			if (together(mate, room)) {
				Ui.right(graphics, state, x + width - PAD, textY, stateColor);
				Ui.text(graphics, name, left, textY, mate.self() ? Ui.INK : Ui.DIM);
				textY += Ui.LINE;

				if (!mate.place().isEmpty()) {
					Ui.text(graphics, Ui.fit(Component.translatable(mate.place()), room), left, textY, Ui.FAINT);
					textY += Ui.LINE;
				}
			} else {
				Ui.text(graphics, Ui.fit(name, room), left, textY, mate.self() ? Ui.INK : Ui.DIM);
				textY += Ui.LINE;
				int stateWidth = Math.min(Ui.width(state), room);
				Ui.text(graphics, Ui.fit(state, room), left, textY, stateColor);

				if (!mate.place().isEmpty() && stateWidth + 12 < room) {
					Ui.text(graphics, Ui.fit(Component.literal("· ").append(Component.translatable(mate.place())), room - stateWidth - 4), left + stateWidth + 4,
							textY, Ui.FAINT);
				}

				textY += Ui.LINE;
			}
		}

		return y + height;
	}

	private static Component name(TrialHudPayload.Mate mate) {
		return Component.literal((mate.self() ? "▸" : "") + mate.name());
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
