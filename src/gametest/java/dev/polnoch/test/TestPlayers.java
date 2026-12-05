package dev.polnoch.test;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;

/**
 * Fake players for GameTests that log in and out like real ones: they go through the player list, so
 * join and leave events fire and their data (attachments included) is saved and loaded again. The UUID
 * comes from the name, so joining again with the same name is the same player coming back.
 *
 * <p>There is no client behind them, so the few things a client answers are done here: the "world loaded"
 * packet after login and the acknowledgement of a teleport into another dimension. Until a client does
 * those, the server keeps the player invulnerable.
 */
final class TestPlayers {
	private TestPlayers() {
	}

	static UUID uuid(String name) {
		return UUID.nameUUIDFromBytes(("polnoch-test:" + name).getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Logs a player in the way the 26.x login does it ({@code PrepareSpawnTask}): saved data first, the player is
	 * created in the saved dimension at the saved position, then placed in the world. A new player appears at
	 * (0, 0, 0) of the overworld; the real login would search for a spawn point, which tests do not need.
	 */
	static ServerPlayer join(MinecraftServer server, String name) {
		GameProfile profile = new GameProfile(uuid(name), name);
		PlayerList players = server.getPlayerList();
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		ServerPlayer player;

		try (ProblemReporter.ScopedCollector problems = new ProblemReporter.ScopedCollector(Polnoch.LOGGER)) {
			Optional<ValueInput> saved = players.loadPlayerData(new NameAndId(profile))
					.map(tag -> TagValueInput.create(problems, server.registryAccess(), tag));
			ServerPlayer.SavedPosition position = saved.flatMap(input -> input.read(ServerPlayer.SavedPosition.MAP_CODEC))
					.orElse(ServerPlayer.SavedPosition.EMPTY);
			ServerLevel level = position.dimension().map(server::getLevel).orElseGet(server::overworld);

			player = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
			saved.ifPresent(player::load);
			position.position().ifPresent(pos -> player.snapTo(pos,
					position.rotation().map(rotation -> rotation.x).orElse(0.0F),
					position.rotation().map(rotation -> rotation.y).orElse(0.0F)));
			players.placeNewPlayer(connection, player, CommonListenerCookie.createInitial(profile, false));
		}

		player.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
		return player;
	}

	/** Logs a player out (their data is saved). */
	static void leave(MinecraftServer server, ServerPlayer player) {
		if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
			server.getPlayerList().remove(player);
		}
	}

	/**
	 * Does what a client does after the server moved the player into another dimension: confirms the move. A real
	 * client does it within a tick or two; until then the server ignores damage to the player.
	 */
	static void acceptTeleport(ServerPlayer player) {
		if (player.isChangingDimension()) {
			player.hasChangedDimension();
		}
	}

	static void teleport(ServerPlayer player, ServerLevel level, Vec3 pos) {
		player.teleport(new TeleportTransition(level, pos, Vec3.ZERO, 0.0F, 0.0F, TeleportTransition.DO_NOTHING));
	}
}
