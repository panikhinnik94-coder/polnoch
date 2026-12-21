package dev.polnoch.client;

import net.minecraft.client.renderer.entity.NoopRenderer;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.minecraft.resources.Identifier;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.foundry.ConveyorClient;
import dev.polnoch.client.atmosphere.ClientAtmosphere;
import dev.polnoch.client.atmosphere.ClientZone;
import dev.polnoch.client.atmosphere.LampFlicker;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.editor.ClientMapEditor;
import dev.polnoch.client.enemy.ClientEnemies;
import dev.polnoch.client.fx.Clouding;
import dev.polnoch.client.fx.FallbackHud;
import dev.polnoch.client.fx.ScreenEffects;
import dev.polnoch.client.broadcast.ClientBroadcast;
import dev.polnoch.client.enemy.EnemyAnimations;
import dev.polnoch.client.enemy.EnemyRenderer;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.hud.BodyHud;
import dev.polnoch.client.hud.BroadcastHud;
import dev.polnoch.client.hud.CompassHud;
import dev.polnoch.client.hud.DebugHud;
import dev.polnoch.client.hud.EnemyDebugHud;
import dev.polnoch.client.hud.GearHud;
import dev.polnoch.client.hud.InteractionHud;
import dev.polnoch.client.hud.MapEditorHud;
import dev.polnoch.client.hud.ObjectiveGlowHud;
import dev.polnoch.client.hud.PingHud;
import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.hud.StatusHud;
import dev.polnoch.client.hud.StealthDebugHud;
import dev.polnoch.client.hud.StealthHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.client.hud.VanillaHud;
import dev.polnoch.client.interaction.ClientInteraction;
import dev.polnoch.client.light.ClientLights;
import dev.polnoch.client.lobby.ClientLobby;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.sound.ClientSound;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.client.stealth.ClientSilence;
import dev.polnoch.client.stealth.ClientWatchers;
import dev.polnoch.client.ui.Hints;
import dev.polnoch.client.ui.Notices;
import dev.polnoch.client.ui.UiSettings;
import dev.polnoch.enemy.EnemyDefinition;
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

		// Stage 11: the settings of the interface first — the HUD reads them from the first frame.
		UiSettings.load();
		ClientBody.init();
		ClientInteraction.init();
		ClientPings.init();
		ClientStealth.init();
		ClientEnemies.init();
		ClientGear.init();
		ClientLobby.init();
		ClientAtmosphere.init();
		// Stage 9: the zone's look, the dynamic light, faulty lamps, the clouding, the post effects.
		ClientZone.init();
		ClientLights.init();
		// v0.5.1: the soft glow round the things the tasks want.
		ObjectiveGlowHud.init();
		LampFlicker.init();
		Clouding.init();
		ScreenEffects.init();
		// Stage 10: the music that follows the round, the voices and their subtitles, the acoustics, the microphone.
		ClientSound.init();
		ClientMapEditor.init();
		ClientBroadcast.init();
		// Stage 16: a running belt of the foundry carries the player along.
		ConveyorClient.init();
		// Stage 11: who sees the player (the «eyes» around the crosshair), the notices of the round, the hints.
		ClientWatchers.init();
		ClientSilence.init();
		Notices.init();
		Hints.init();
		EntityRendererRegistry.register(PolnochEntities.THROWN_ITEM, ThrownItemRenderer::new);
		EntityRendererRegistry.register(PolnochEntities.GADGET, ThrownItemRenderer::new);
		// Stage 8: every enemy body wears its own model, animations and textures (assets/polnoch/bodies/<body>.json).
		EnemyAnimations.init();

		for (Identifier body : EnemyDefinition.BODIES) {
			EntityRendererRegistry.register(PolnochEntities.enemyBody(body), context -> EnemyRenderer.of(context, body));
		}

		EntityRendererRegistry.register(PolnochEntities.CAMERA_EYE, NoopRenderer::new);

		// Stage 11: the vanilla bars, the effects and the hotbar give way to the control room's panels and the kit.
		VanillaHud.register();
		DebugHud.register();
		TrialHud.register();
		CompassHud.register();
		Notices.register();
		PingHud.register();
		ObjectiveGlowHud.register();
		BodyHud.register();
		StealthHud.register();
		StatusHud.register();
		GearHud.register();
		FallbackHud.register();
		InteractionHud.register();
		StealthDebugHud.register();
		EnemyDebugHud.register();
		MapEditorHud.register();
		ResultsHud.register();
		BroadcastHud.register();
		// v0.6.2: the overview of the round (held Tab) over everything else.
		TrialHud.registerOverview();

		Polnoch.LOGGER.info("Polnoch client initialized");
	}
}
