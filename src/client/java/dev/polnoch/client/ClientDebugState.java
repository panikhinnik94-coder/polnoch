package dev.polnoch.client;

/** Debug mode as last reported by the server (see {@code DebugStatePayload}). */
public final class ClientDebugState {
	private static volatile boolean enabled;

	private ClientDebugState() {
	}

	public static boolean isEnabled() {
		return enabled;
	}

	static void set(boolean value) {
		enabled = value;
	}
}
