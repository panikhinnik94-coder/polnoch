package dev.polnoch.client.stealth;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.net.WatchersPayload;

/**
 * «Глаза» on the client (stage 11): the enemies that are noticing the player, as the server last sent them
 * ({@link WatchersPayload}), and how long ago each began to — a mark that has just appeared flashes. Empty outside a
 * round.
 */
public final class ClientWatchers {
	private static volatile WatchersPayload watchers = WatchersPayload.NONE;
	private static final Map<Integer, Long> SINCE = new HashMap<>();
	private static int updates;

	private ClientWatchers() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(WatchersPayload.TYPE, (payload, context) -> set(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> set(WatchersPayload.NONE));
	}

	private static void set(WatchersPayload payload) {
		long now = System.currentTimeMillis();
		Map<Integer, Long> since = new HashMap<>();

		for (WatchersPayload.Watcher watcher : payload.watchers()) {
			since.put(watcher.entity(), SINCE.getOrDefault(watcher.entity(), now));
		}

		synchronized (SINCE) {
			SINCE.clear();
			SINCE.putAll(since);
		}

		watchers = payload;
		updates++;
	}

	public static List<WatchersPayload.Watcher> list() {
		return watchers.watchers();
	}

	/** Milliseconds since an enemy began to notice the player. */
	public static long since(int entity) {
		synchronized (SINCE) {
			return System.currentTimeMillis() - SINCE.getOrDefault(entity, System.currentTimeMillis());
		}
	}

	/** How many lists have come (the client test waits for one). */
	public static int updates() {
		return updates;
	}
}
