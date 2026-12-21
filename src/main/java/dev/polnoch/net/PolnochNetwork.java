package dev.polnoch.net;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import net.fabricmc.fabric.api.modprotocol.v1.ModProtocolRegistry;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

import dev.polnoch.Polnoch;

/**
 * Network layer: protocol version and payload registration.
 *
 * <p>The protocol version is checked by Fabric's Mod Protocol API while a player connects: a client
 * without the mod or with another protocol version is refused with a screen that names the
 * mismatch, and the server list shows the problem before connecting.
 *
 * <p>Bump {@link #PROTOCOL_VERSION} whenever a payload is added, removed or changes its wire format.
 */
public final class PolnochNetwork {
	public static final int PROTOCOL_VERSION = 27;
	public static final Identifier PROTOCOL_ID = Polnoch.id("network");
	public static final String PROTOCOL_NAME = "Протокол «Полночь»";

	private PolnochNetwork() {
	}

	public static void init() {
		ModProtocolRegistry.register(PROTOCOL_ID, PROTOCOL_NAME, versionString(), requirement());

		// Server → client
		PayloadTypeRegistry.clientboundPlay().register(DebugStatePayload.TYPE, DebugStatePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(TrialHudPayload.TYPE, TrialHudPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(InteractionHudPayload.TYPE, InteractionHudPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(BodyRulesPayload.TYPE, BodyRulesPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MoveRejectedPayload.TYPE, MoveRejectedPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(PingPayload.TYPE, PingPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(StealthDebugPayload.TYPE, StealthDebugPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(EnemyDebugPayload.TYPE, EnemyDebugPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(GearRulesPayload.TYPE, GearRulesPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(LockpickPayload.TYPE, LockpickPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(EchoPayload.TYPE, EchoPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(LoadoutScreenPayload.TYPE, LoadoutScreenPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(LobbyStatePayload.TYPE, LobbyStatePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ResultsPayload.TYPE, ResultsPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MapMarkupPayload.TYPE, MapMarkupPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(OperatorPayload.TYPE, OperatorPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(BroadcastPayload.TYPE, BroadcastPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(AtmospherePayload.TYPE, AtmospherePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(LightSourcesPayload.TYPE, LightSourcesPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ObjectiveMarksPayload.TYPE, ObjectiveMarksPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MoodPayload.TYPE, MoodPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(SoundCuePayload.TYPE, SoundCuePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(VoiceLinePayload.TYPE, VoiceLinePayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(AcousticsPayload.TYPE, AcousticsPayload.STREAM_CODEC);
		// Stage 11: «глаза» (who is noticing the player) and the round in two dimensions for the replay of the results.
		PayloadTypeRegistry.clientboundPlay().register(WatchersPayload.TYPE, WatchersPayload.STREAM_CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ReplayPayload.TYPE, ReplayPayload.STREAM_CODEC);
		// Stage 17: the scale of silence of the archive.
		PayloadTypeRegistry.clientboundPlay().register(SilencePayload.TYPE, SilencePayload.STREAM_CODEC);

		// Client → server
		PayloadTypeRegistry.serverboundPlay().register(MovePayload.TYPE, MovePayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(UseReleasedPayload.TYPE, UseReleasedPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(PingRequestPayload.TYPE, PingRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(HoldBreathPayload.TYPE, HoldBreathPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(StrugglePayload.TYPE, StrugglePayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(GearKeyPayload.TYPE, GearKeyPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(LockpickInputPayload.TYPE, LockpickInputPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(LoadoutPayload.TYPE, LoadoutPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(LobbyRequestPayload.TYPE, LobbyRequestPayload.STREAM_CODEC);
		PayloadTypeRegistry.serverboundPlay().register(MicLevelPayload.TYPE, MicLevelPayload.STREAM_CODEC);
		// v0.5.1: the hands key (E in a round).
		PayloadTypeRegistry.serverboundPlay().register(HandsPayload.TYPE, HandsPayload.STREAM_CODEC);
	}

	public static String versionString() {
		return Integer.toString(PROTOCOL_VERSION);
	}

	/** Version predicate the other side has to satisfy: exactly our protocol version. */
	public static String requirement() {
		return "=" + PROTOCOL_VERSION;
	}

	/** Whether a remote side speaking {@code remoteVersion} can talk to us. Same check as the handshake. */
	public static boolean isCompatible(String remoteVersion) {
		try {
			return VersionPredicate.parse(requirement()).test(Version.parse(remoteVersion));
		} catch (VersionParsingException e) {
			return false;
		}
	}

	/** Sends a payload if the player's client can receive it. */
	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		if (ServerPlayNetworking.canSend(player, payload.type())) {
			ServerPlayNetworking.send(player, payload);
		}
	}

	public static void broadcast(MinecraftServer server, CustomPacketPayload payload) {
		for (ServerPlayer player : PlayerLookup.all(server)) {
			send(player, payload);
		}
	}
}
