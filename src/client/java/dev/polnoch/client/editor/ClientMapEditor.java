package dev.polnoch.client.editor;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.net.MapMarkupPayload;

/** The markup of the map this client edits (stage 12), as the server last sent it; drawn by {@code MapEditorHud}. */
public final class ClientMapEditor {
	private static volatile MapMarkupPayload markup = MapMarkupPayload.HIDDEN;

	private ClientMapEditor() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(MapMarkupPayload.TYPE, (payload, context) -> markup = payload);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> markup = MapMarkupPayload.HIDDEN);
	}

	public static MapMarkupPayload markup() {
		return markup;
	}

	public static boolean editing() {
		return markup.active();
	}
}
