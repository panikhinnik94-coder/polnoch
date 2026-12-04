package dev.polnoch.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.client.hud.DebugHud;
import dev.polnoch.net.DebugStatePayload;

/** Client entry point: receivers for server payloads and client-only rendering. */
public final class PolnochClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(DebugStatePayload.TYPE, (payload, context) -> ClientDebugState.set(payload.enabled()));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> ClientDebugState.set(false));

		DebugHud.register();

		Polnoch.LOGGER.info("Polnoch client initialized");
	}
}
