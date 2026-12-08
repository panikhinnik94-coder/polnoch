package dev.polnoch.client;

import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.atmosphere.ClientAtmosphere;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.editor.ClientMapEditor;
import dev.polnoch.client.enemy.ClientEnemies;
import dev.polnoch.client.broadcast.ClientBroadcast;
import dev.polnoch.client.enemy.CrawlerRenderer;
import dev.polnoch.client.enemy.OrderlyRenderer;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.hud.BodyHud;
import dev.polnoch.client.hud.BroadcastHud;
import dev.polnoch.client.hud.DebugHud;
import dev.polnoch.client.hud.EnemyDebugHud;
import dev.polnoch.client.hud.GearHud;
import dev.polnoch.client.hud.InteractionHud;
import dev.polnoch.client.hud.MapEditorHud;
import dev.polnoch.client.hud.PingHud;
import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.hud.StealthDebugHud;
import dev.polnoch.client.hud.StealthHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.client.interaction.ClientInteraction;
import dev.polnoch.client.lobby.ClientLobby;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.net.DebugStatePayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.registry.PolnochEntities;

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
		ClientStealth.init();
		ClientEnemies.init();
		ClientGear.init();
		ClientLobby.init();
		ClientAtmosphere.init();
		ClientMapEditor.init();
		ClientBroadcast.init();
		EntityRendererRegistry.register(PolnochEntities.THROWN_ITEM, ThrownItemRenderer::new);
		EntityRendererRegistry.register(PolnochEntities.GADGET, ThrownItemRenderer::new);
		EntityRendererRegistry.register(PolnochEntities.ORDERLY, OrderlyRenderer::new);
		EntityRendererRegistry.register(PolnochEntities.SHELEST, OrderlyRenderer::shelest);
		EntityRendererRegistry.register(PolnochEntities.BRUTE, OrderlyRenderer::brute);
		EntityRendererRegistry.register(PolnochEntities.LISTENER, OrderlyRenderer::listener);
		EntityRendererRegistry.register(PolnochEntities.CRAWLER, CrawlerRenderer::new);
		EntityRendererRegistry.register(PolnochEntities.WHISPERER, OrderlyRenderer::whisperer);
		EntityRendererRegistry.register(PolnochEntities.CAMERA_EYE, NoopRenderer::new);

		DebugHud.register();
		TrialHud.register();
		PingHud.register();
		BodyHud.register();
		StealthHud.register();
		GearHud.register();
		InteractionHud.register();
		StealthDebugHud.register();
		EnemyDebugHud.register();
		MapEditorHud.register();
		ResultsHud.register();
		BroadcastHud.register();

		Polnoch.LOGGER.info("Polnoch client initialized");
	}
}
