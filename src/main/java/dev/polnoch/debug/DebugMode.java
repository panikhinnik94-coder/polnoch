package dev.polnoch.debug;

import net.minecraft.server.MinecraftServer;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.config.ConfigManager;
import dev.polnoch.net.DebugStatePayload;
import dev.polnoch.net.PolnochNetwork;

/**
 * Server-wide debug mode, toggled by {@code /polnoch debug on|off}. Clients show a debug HUD while it
 * is on; later stages hang AI overlays and extra logging on it.
 */
public final class DebugMode {
	private static volatile boolean enabled;

	private DebugMode() {
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> enabled = ConfigManager.get().debugOnStart());
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> enabled = false);
		ServerPlayConnectionEvents.JOIN.register((listener, sender, server) -> {
			if (ServerPlayNetworking.canSend(listener, DebugStatePayload.TYPE)) {
				sender.sendPacket(new DebugStatePayload(enabled));
			}
		});
	}

	public static boolean isEnabled() {
		return enabled;
	}

	public static void set(MinecraftServer server, boolean value) {
		enabled = value;
		PolnochNetwork.broadcast(server, new DebugStatePayload(value));
		Polnoch.LOGGER.info("Debug mode {}", value ? "enabled" : "disabled");
	}
}
