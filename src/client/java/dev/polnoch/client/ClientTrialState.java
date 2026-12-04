package dev.polnoch.client;

import dev.polnoch.net.TrialHudPayload;

/** The trial panel as last sent by the server ({@link TrialHudPayload}); hidden when not in a round. */
public final class ClientTrialState {
	private static volatile TrialHudPayload hud = TrialHudPayload.HIDDEN;

	private ClientTrialState() {
	}

	public static TrialHudPayload hud() {
		return hud;
	}

	public static boolean inRound() {
		return hud.active();
	}

	static void set(TrialHudPayload payload) {
		hud = payload;
	}
}
