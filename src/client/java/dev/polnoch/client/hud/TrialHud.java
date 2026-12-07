package dev.polnoch.client.hud;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.RoundState;

/**
 * Temporary trial panel (top left): trial and state, the timer, the current stage and its tasks, the
 * player's role and, while the round plays, the team — the state of every player and the room they are in (stage 6).
 * The full HUD in the «аппаратная» style comes at stage 11.
 */
public final class TrialHud {
	public static final Identifier ID = Polnoch.id("trial_hud");

	private static final int BACKGROUND = 0xB0000000;
	private static final int ACCENT = 0xFFB3261E;
	private static final int TITLE = 0xFFFF5A4E;
	private static final int TEXT = 0xFFD8D8D8;
	private static final int DONE = 0xFF7FD67F;
	private static final int LOCKED = 0xFF7A7A7A;
	private static final int STATUS = 0xFFF2C94C;
	private static final int PADDING = 5;

	private TrialHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, TrialHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		TrialHudPayload hud = ClientTrialState.hud();
		Minecraft minecraft = Minecraft.getInstance();

		if (!hud.active() || ResultsHud.results() != null) {
			// Nothing to show, or the results screen says it all.
			return;
		}

		Font font = minecraft.font;
		List<Row> rows = new ArrayList<>();
		RoundState state = RoundState.values()[Math.floorMod(hud.state(), RoundState.values().length)];
		Component title = Component.translatable("hud.polnoch.trial.title", Component.translatable(hud.trial()), Component.translatable(state.langKey()));
		Component timer = Component.literal(String.format("%d:%02d", hud.seconds() / 60, hud.seconds() % 60));

		if (!hud.stage().isEmpty()) {
			rows.add(new Row(Component.translatable("hud.polnoch.trial.stage", hud.stageIndex(), hud.stageCount(), Component.translatable(hud.stage())), TEXT));

			for (TrialHudPayload.Line line : hud.lines()) {
				String mark = line.has(TrialHudPayload.Line.DONE) ? "✔ " : line.has(TrialHudPayload.Line.LOCKED) ? "○ "
						: line.has(TrialHudPayload.Line.OPTIONAL) ? "◇ " : "• ";
				Component text = line.target() > 1
						? Component.translatable("hud.polnoch.trial.task.counted", mark, Component.translatable(line.title()), line.progress(), line.target())
						: Component.translatable("hud.polnoch.trial.task", mark, Component.translatable(line.title()));
				int color = line.has(TrialHudPayload.Line.DONE) ? DONE : line.has(TrialHudPayload.Line.LOCKED) ? LOCKED : TEXT;
				rows.add(new Row(text, color));
			}
		}

		if (!hud.status().isEmpty()) {
			rows.add(new Row(Component.translatable(hud.status(), hud.statusArg()), STATUS));
		}

		if (hud.team().isEmpty()) {
			PlayerRole role = PlayerRole.values()[Math.floorMod(hud.role(), PlayerRole.values().length)];
			rows.add(new Row(Component.translatable("hud.polnoch.trial.role", Component.translatable(role.langKey())), LOCKED));
		} else {
			// The team while the round plays (stage 6): who is hurt, down or out, and the room each one is in.
			boolean blink = System.currentTimeMillis() / 400L % 2L == 0L;

			for (TrialHudPayload.Mate mate : hud.team()) {
				PlayerRole role = PlayerRole.values()[Math.floorMod(mate.role(), PlayerRole.values().length)];
				Component condition = role == PlayerRole.DOWNED ? Component.translatable("hud.polnoch.team.downed", mate.seconds())
						: Component.translatable(role.langKey());
				String mark = mate.self() ? "▸ " : "  ";
				Component text = mate.place().isEmpty() ? Component.translatable("hud.polnoch.team.mate", mark, mate.name(), condition)
						: Component.translatable("hud.polnoch.team.mate.place", mark, mate.name(), condition, Component.translatable(mate.place()));
				rows.add(new Row(text, role == PlayerRole.DOWNED && blink ? TEXT : roleColor(role)));
			}
		}

		int width = font.width(title) + font.width(timer) + 12;

		for (Row row : rows) {
			width = Math.max(width, font.width(row.text()));
		}

		width += PADDING * 2 + 2;
		int lineHeight = font.lineHeight + 2;
		int height = PADDING * 2 + lineHeight * (rows.size() + 1);
		int x = 4;
		int y = ClientDebugState.isEnabled() ? 4 + font.lineHeight * 2 + 12 : 4;

		graphics.fill(x, y, x + width, y + height, BACKGROUND);
		graphics.fill(x, y, x + 2, y + height, ACCENT);
		int textX = x + PADDING + 2;
		int textY = y + PADDING;
		graphics.text(font, title, textX, textY, TITLE, true);
		graphics.text(font, timer, x + width - PADDING - font.width(timer), textY, TEXT, true);

		for (Row row : rows) {
			textY += lineHeight;
			graphics.text(font, row.text(), textX, textY, row.color(), true);
		}
	}

	/** The colour of a player's state in the team rows and on the results screen. */
	public static int roleColor(PlayerRole role) {
		return switch (role) {
			case INTACT -> DONE;
			case WOUNDED -> STATUS;
			case BADLY_WOUNDED -> 0xFFE8A547;
			case DOWNED -> 0xFFE0533D;
			case ESCAPED -> 0xFF7FB8E6;
			case OUT, SPECTATOR -> LOCKED;
		};
	}

	private record Row(Component text, int color) {
	}
}
