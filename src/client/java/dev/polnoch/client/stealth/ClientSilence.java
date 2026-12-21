package dev.polnoch.client.stealth;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.net.SilencePayload;

/**
 * The scale of silence on the client (stage 17): how full it is, as the server last sent it ({@link SilencePayload}),
 * eased so the bar does not jump, and how long ago it called the Librarian — it flashes then. Empty outside the archive.
 */
public final class ClientSilence {
	/** The bar goes this share of the way to where it should be in a second, on a log scale: quick up, slower down. */
	private static final double RISE = 14.0;
	private static final double DROP = 6.0;

	private static volatile SilencePayload state = SilencePayload.NONE;
	private static float shown;
	private static long easedAt;
	private static long calledAt;
	private static int updates;

	private ClientSilence() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(SilencePayload.TYPE, (payload, context) -> set(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> set(SilencePayload.NONE));
	}

	private static void set(SilencePayload payload) {
		if (payload.shown() && state.shown() && payload.calls() > state.calls()) {
			calledAt = System.currentTimeMillis();
		}

		if (!payload.shown()) {
			shown = 0.0F;
			calledAt = 0L;
		}

		state = payload;
		updates++;
	}

	/** The scale as the server last sent it. */
	public static SilencePayload state() {
		return state;
	}

	/** How full the bar is drawn now, 0–1. */
	public static float shown() {
		long now = System.currentTimeMillis();
		double seconds = Math.clamp((now - easedAt) / 1000.0, 0.0, 0.25);
		easedAt = now;
		float target = Math.clamp(state.percent(), 0, 100) / 100.0F;
		double rate = target > shown ? RISE : DROP;
		shown += (float) ((target - shown) * (1.0 - Math.exp(-rate * seconds)));
		return shown;
	}

	/** Milliseconds since the scale called her; a very long time when it has not. */
	public static long sinceCall() {
		return calledAt == 0L ? Long.MAX_VALUE : System.currentTimeMillis() - calledAt;
	}

	/** How many states have come (the client test waits for one). */
	public static int updates() {
		return updates;
	}
}
