package dev.polnoch.client.enemy;

import java.util.Optional;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.net.EnemyDebugPayload;
import dev.polnoch.net.StrugglePayload;

/**
 * The client side of enemies (stage 4): the AI debug overlay's data as the server last sent it, and the struggle of a
 * grabbed player (each press of the jump key goes to the server; {@code ClientBody} catches the presses).
 */
public final class ClientEnemies {
	private static EnemyDebugPayload debug = EnemyDebugPayload.EMPTY;
	private static long debugAt = -1000;
	private static long ticks;
	private static int presses;

	private ClientEnemies() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(EnemyDebugPayload.TYPE, (payload, context) -> {
			debug = payload;
			debugAt = ticks;
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			debug = EnemyDebugPayload.EMPTY;
			debugAt = -1000;
		});
		ClientTickEvents.END_CLIENT_TICK.register(client -> ticks++);
	}

	/** The overlay's data, if it is fresh. */
	public static Optional<EnemyDebugPayload> debug() {
		return ticks - debugAt <= 40 && !debug.enemies().isEmpty() ? Optional.of(debug) : Optional.empty();
	}

	/** The grabbed local player pressed jump: one press towards breaking free. */
	public static void struggle() {
		if (ClientPlayNetworking.canSend(StrugglePayload.TYPE)) {
			ClientPlayNetworking.send(StrugglePayload.INSTANCE);
			presses++;
		}
	}

	/** Struggle presses sent so far (the client test checks them). */
	public static int presses() {
		return presses;
	}
}
