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
		int width = Ui.width(title) + Ui.width(timer) + 14;

		for (Row row : rows) {
			width = Math.max(width, (row.icon() == null ? 0 : Ui.ICON + 3) + Ui.width(row.text()) + (Ui.width(row.right()) > 0 ? Ui.width(row.right()) + 6 : 0));
		}

		width = Math.min(maxWidth, width + PAD * 2);
		int height = PAD * 2 + Ui.LINE * (rows.size() + 1) + 2;
		Ui.panel(graphics, x, y, width, height);
		Ui.label(graphics, Component.translatable("hud.polnoch.objective.label"), x + 6, y - 4, Ui.DIM);
		int inner = width - PAD * 2;
		int textY = y + PAD + 1;
		int timerColor = playing && seconds <= 60 ? (Ui.blink(500) ? Ui.RED : Ui.ORANGE) : Ui.INK;
		Ui.right(graphics, timer, x + width - PAD, textY, timerColor);
		Ui.text(graphics, Ui.fit(title, inner - Ui.width(timer) - 6), x + PAD, textY, Ui.DIM);
		textY += Ui.LINE + 2;
		graphics.fill(x + PAD, textY - 2, x + width - PAD, textY - 1, Ui.withAlpha(Ui.BEZEL, 0.9F));

		for (Row row : rows) {
			int left = x + PAD;

			if (row.icon() != null) {
				Ui.icon(graphics, row.icon(), left, textY - 1, row.color());
				left += Ui.ICON + 3;
			}

			int rightWidth = Ui.width(row.right());

			if (rightWidth > 0) {
				Ui.right(graphics, row.right(), x + width - PAD, textY, row.color());
			}

			Ui.text(graphics, Ui.fit(row.text(), x + width - PAD - left - (rightWidth > 0 ? rightWidth + 6 : 0)), left, textY, row.color());
			textY += Ui.LINE;
		}

		return y + height;
	}

	/** The panel «ГРУППА»; returns its bottom. */
	private static int team(GuiGraphicsExtractor graphics, TrialHudPayload hud, int x, int y, int maxWidth) {
		int rows = 0;

		for (TrialHudPayload.Mate mate : hud.team()) {
			rows += mate.place().isEmpty() ? 1 : 2;
		}

		int width = maxWidth;
		int height = PAD * 2 + rows * Ui.LINE;
		Ui.panel(graphics, x, y, width, height);
		Ui.label(graphics, Component.translatable("hud.polnoch.team.label"), x + 6, y - 4, Ui.DIM);
		int textY = y + PAD + 1;
		boolean blink = Ui.blink(400);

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
			Ui.icon(graphics, icon, x + PAD, textY - 1, downed && !blink ? Ui.RED_DIM : color);
			Component state = downed ? Component.translatable("hud.polnoch.team.downed.short", mate.seconds()) : Component.translatable(role.langKey());
			int stateWidth = Ui.width(state);
			Ui.right(graphics, state, x + width - PAD, textY, downed && blink ? Ui.INK : color);
			Component name = Component.literal((mate.self() ? "▸" : "") + mate.name());
			Ui.text(graphics, Ui.fit(name, width - PAD * 2 - Ui.ICON - 3 - stateWidth - 6), x + PAD + Ui.ICON + 3, textY, mate.self() ? Ui.INK : Ui.DIM);
			textY += Ui.LINE;

			if (!mate.place().isEmpty()) {
				Ui.text(graphics, Ui.fit(Component.translatable(mate.place()), width - PAD * 2 - Ui.ICON - 3), x + PAD + Ui.ICON + 3, textY, Ui.FAINT);
				textY += Ui.LINE;
			}
		}

		return y + height;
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
