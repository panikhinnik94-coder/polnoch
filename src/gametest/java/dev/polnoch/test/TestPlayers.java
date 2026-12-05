package dev.polnoch.test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Fake players for GameTests that log in and out like real ones: they go through the player list, so
 * join and leave events fire and their data (attachments included) is saved and loaded again. The UUID
 * comes from the name, so joining again with the same name is the same player coming back.
 */
final class TestPlayers {
	private TestPlayers() {
	}

	static UUID uuid(String name) {
		return UUID.nameUUIDFromBytes(("polnoch-test:" + name).getBytes(StandardCharsets.UTF_8));
	}

	/** Logs a player in (loading their saved data, if any). */
	static ServerPlayer join(MinecraftServer server, String name) {
		GameProfile profile = new GameProfile(uuid(name), name);
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
		ServerPlayer player = new ServerPlayer(server, server.overworld(), profile, ClientInformation.createDefault());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		server.getPlayerList().placeNewPlayer(connection, player, cookie);
		return player;
	}

	/** Logs a player out (their data is saved). */
	static void leave(MinecraftServer server, ServerPlayer player) {
		if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
			server.getPlayerList().remove(player);
		}
	}

	static void teleport(ServerPlayer player, ServerLevel level, Vec3 pos) {
		player.teleport(new TeleportTransition(level, pos, Vec3.ZERO, 0.0F, 0.0F, TeleportTransition.DO_NOTHING));
	}
}
