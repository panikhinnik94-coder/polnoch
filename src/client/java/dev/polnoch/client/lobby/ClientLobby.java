package dev.polnoch.client.lobby;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.ui.Notices;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LobbyStatePayload;
import dev.polnoch.trial.RoundState;

/**
 * The lobby of trials on the client (stage 6): the key of the lobby screen ({@value #LOBBY_KEY}, J), the lobby as the
 * server last sent it, and the requests the screen makes.
 */
public final class ClientLobby {
	public static final String LOBBY_KEY = "key.polnoch.lobby";

	private static KeyMapping lobbyKey;
	private static volatile LobbyStatePayload state = LobbyStatePayload.EMPTY;
	private static volatile int received;

	private ClientLobby() {
	}

	public static void init() {
		lobbyKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(LOBBY_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_J, ClientPings.category()));
		ClientPlayNetworking.registerGlobalReceiver(LobbyStatePayload.TYPE, (payload, context) -> receive(context.client(), payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> state = LobbyStatePayload.EMPTY);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (lobbyKey.consumeClick()) {
				if (client.player != null && client.gui.screen() == null) {
					if (ResultsHud.results() != null) {
						// Stage 11: while the results are up the key opens their screen again.
						ResultsHud.reopen();
					} else {
						request(LobbyRequestPayload.Action.OPEN, "");
					}
				}
			}
		});
	}

	public static KeyMapping lobbyKey() {
		return lobbyKey;
	}

	/** The lobby as the server last sent it. */
	public static LobbyStatePayload state() {
		return state;
	}

	/** How many times the server has sent the lobby (the client test waits for it). */
	public static int received() {
		return received;
	}

	/** Whether the player's room has become a round: the briefing has begun or the round plays. */
	public static boolean started() {
		return state.room().map(room -> room.state() != RoundState.WAITING.ordinal()).orElse(false);
	}

	public static void request(LobbyRequestPayload.Action action, String argument) {
		if (ClientPlayNetworking.canSend(LobbyRequestPayload.TYPE)) {
			ClientPlayNetworking.send(new LobbyRequestPayload(action, argument));
		}
	}

	private static void receive(Minecraft client, LobbyStatePayload payload) {
		state = payload;
		received++;
		Screen current = client.gui.screen();

		if (current instanceof LobbyScreen screen) {
			if (started()) {
				client.gui.setScreen(null);
			} else {
				screen.refresh();
			}
		} else if (payload.open() && current == null) {
			if (started()) {
				Notices.actionBar(Component.translatable("message.polnoch.lobby.playing"));
			} else {
				client.gui.setScreen(new LobbyScreen());
			}
		}
	}
}
