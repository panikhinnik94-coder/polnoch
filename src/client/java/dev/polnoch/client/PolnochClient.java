package dev.polnoch.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.client.hud.DebugHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.net.DebugStatePayload;
import dev.polnoch.net.TrialHudPayload;

/** Client entry point: receivers for server payloads and client-only rendering. */
public final class PolnochClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(DebugStatePayload.TYPE, (payload, context) -> ClientDebugState.set(payload.enabled()));
		ClientPlayNetworking.registerGlobalReceiver(TrialHudPayload.TYPE, (payload, context) -> ClientTrialState.set(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			ClientDebugState.set(false);
			ClientTrialState.set(TrialHudPayload.HIDDEN);
		});

		DebugHud.register();
		TrialHud.register();

		Polnoch.LOGGER.info("Polnoch client initialized");
	}
}
