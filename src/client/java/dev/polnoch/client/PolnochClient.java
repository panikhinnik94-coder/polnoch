package dev.polnoch.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.hud.BodyHud;
import dev.polnoch.client.hud.DebugHud;
import dev.polnoch.client.hud.InteractionHud;
import dev.polnoch.client.hud.PingHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.client.interaction.ClientInteraction;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.net.DebugStatePayload;
import dev.polnoch.net.TrialHudPayload;

/** Client entry point: receivers for server payloads, the body's moves, keys and client-only rendering. */
public final class PolnochClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(DebugStatePayload.TYPE, (payload, context) -> ClientDebugState.set(payload.enabled()));
		ClientPlayNetworking.registerGlobalReceiver(TrialHudPayload.TYPE, (payload, context) -> ClientTrialState.set(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			ClientDebugState.set(false);
			ClientTrialState.set(TrialHudPayload.HIDDEN);
		});

		ClientBody.init();
		ClientInteraction.init();
		ClientPings.init();

		DebugHud.register();
		TrialHud.register();
		PingHud.register();
		BodyHud.register();
		InteractionHud.register();

		Polnoch.LOGGER.info("Polnoch client initialized");
	}
}
