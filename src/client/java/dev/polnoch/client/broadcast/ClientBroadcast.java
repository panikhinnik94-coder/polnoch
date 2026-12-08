package dev.polnoch.client.broadcast;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.net.BroadcastPayload;
import dev.polnoch.net.OperatorPayload;

/**
 * What the client knows of stage 7's show: the «ЭФИР» plate the threat director keeps, and the camera the player watches
 * as an operator after dropping out.
 */
public final class ClientBroadcast {
	private static BroadcastPayload broadcast = BroadcastPayload.HIDDEN;
	private static OperatorPayload operator = OperatorPayload.HIDDEN;
	/** When the rating last changed (milliseconds), for the plate's flash. */
	private static long changedAt;

	private ClientBroadcast() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(BroadcastPayload.TYPE, (payload, context) -> {
			if (payload.rating() != broadcast.rating()) {
				changedAt = System.currentTimeMillis();
			}

			broadcast = payload;
		});
		ClientPlayNetworking.registerGlobalReceiver(OperatorPayload.TYPE, (payload, context) -> operator = payload);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			broadcast = BroadcastPayload.HIDDEN;
			operator = OperatorPayload.HIDDEN;
		});
	}

	public static BroadcastPayload broadcast() {
		return broadcast;
	}

	public static OperatorPayload operator() {
		return operator;
	}

	/** Milliseconds since the rating last changed. */
	public static long sinceChange() {
		return System.currentTimeMillis() - changedAt;
	}
}
