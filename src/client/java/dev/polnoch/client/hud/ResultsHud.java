package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.lobby.ClientLobby;
import dev.polnoch.client.results.ResultsScreen;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.trial.RoundState;

/**
 * The results of a round on the client (stage 6; the screen of the control room since stage 11). The server sends the
 * results ({@link ResultsPayload}) and the round in two dimensions ({@link ReplayPayload}) when the round counts them;
 * while the round is in its results state the results screen ({@link ResultsScreen}) opens by itself — the rating, how
 * the round went, the rewards, the best moment, what every player did and the 2D replay — and it closes when the
 * players are sent home. A player who had another screen open (the chat) gets a line at the bottom instead and the
 * lobby key opens the results. The last results stay for the session: the lobby offers them again.
 */
public final class ResultsHud {
	public static final Identifier ID = Polnoch.id("results_hud");

	private static volatile ResultsPayload results;
	private static volatile ReplayPayload replay;
	private static volatile ResultsPayload last;
	private static volatile ReplayPayload lastReplay;
	/** The round whose results opened the screen by themselves (it opens once a round). */
	private static int openedFor = -1;

	private ResultsHud() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(ResultsPayload.TYPE, (payload, context) -> show(payload));
		ClientPlayNetworking.registerGlobalReceiver(ReplayPayload.TYPE, (payload, context) -> {
			replay = payload;
			lastReplay = payload;
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			results = null;
			replay = null;
		});
		ClientTickEvents.END_CLIENT_TICK.register(ResultsHud::tick);
		HudElementRegistry.addLast(ID, HudLayout.shown(ResultsHud::extract));
	}

	private static void show(ResultsPayload payload) {
		results = payload;
		last = payload;
		replay = null;
	}

	/** The results the screen shows now, or null (the client test looks at it). */
	public static ResultsPayload results() {
		return visible() ? results : null;
	}

	/** The round in two dimensions of the results shown now, or null while it has not come. */
	public static ReplayPayload replay() {
		return visible() ? replay : null;
	}

	/** The results of the last round of this session, or null. */
	public static ResultsPayload last() {
		return last;
	}

	public static ReplayPayload lastReplay() {
		return lastReplay;
	}

	private static boolean visible() {
		TrialHudPayload hud = ClientTrialState.hud();
		return results != null && hud.active() && hud.state() == RoundState.RESULTS.ordinal();
	}

	/** Opens the results shown now again (the lobby key while they are up). */
	public static void reopen() {
		if (visible()) {
			Minecraft.getInstance().gui.setScreen(new ResultsScreen(results, replay, null, true));
		}
	}

	/** Opens the results of the last round (the lobby's key «Итоги эфира»). */
	public static void open(Screen parent) {
		if (last != null) {
			Minecraft.getInstance().gui.setScreen(new ResultsScreen(last, lastReplay, parent, false));
		}
	}

	/** The colour of a rating letter. */
	public static int ratingColor(String rating) {
		return switch (rating) {
			case "S" -> Ui.GOLD;
			case "A" -> Ui.GREEN;
			case "B" -> Ui.BLUE;
			case "C" -> Ui.AMBER;
			default -> Ui.RED;
		};
	}

	private static void tick(Minecraft minecraft) {
		TrialHudPayload hud = ClientTrialState.hud();

		if (results != null && (!hud.active() || hud.state() < RoundState.FINALE.ordinal())) {
			// Home again, or already in the next round.
			results = null;
			replay = null;
		}

		if (visible() && openedFor != hud.round() && minecraft.gui.screen() == null && minecraft.player != null) {
			openedFor = hud.round();
			minecraft.gui.setScreen(new ResultsScreen(results, replay, null, true));
		}
	}

	/** While the results are up and their screen is not (another screen was open): a line at the bottom. */
	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!visible() || minecraft.gui.screen() instanceof ResultsScreen) {
			return;
		}

		ResultsPayload r = results;
		Component line = Component.translatable("hud.polnoch.results.line", ClientLobby.lobbyKey().getTranslatedKeyMessage(), Component.literal(r.rating()),
				Component.translatable(r.outcome()));
		Ui.hint(graphics, line, graphics.guiWidth() / 2, graphics.guiHeight() - 60, ratingColor(r.rating()));
	}
}
