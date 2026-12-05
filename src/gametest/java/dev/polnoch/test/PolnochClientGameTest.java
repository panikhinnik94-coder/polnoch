package dev.polnoch.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.data.ContentManager;
import dev.polnoch.objective.TaskRuntime;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.instance.InstancePool;

/**
 * Client test: a real client creates a world, plays a trial round and joins a dedicated server with the mod.
 * It checks the network layer end to end (protocol handshake, server → client payloads), the commands,
 * content reload, the registry, a trial from start to return (with a real right click on an objective),
 * and leaving and rejoining a dedicated server mid-round; screenshots are taken for review.
 *
 * <p>Screenshots land in {@code <run dir>/screenshots/polnoch-<variant>-*.png}; the variant
 * ({@code -Dpolnoch.test.variant}) tells apart the plain production run and the run with
 * every mod of the .mrpack.
 */
@SuppressWarnings("UnstableApiUsage")
public class PolnochClientGameTest implements FabricClientGameTest {
	private static final int TIMEOUT_TICKS = 20 * 30;
	private static final String TRIAL = "polnoch:polygon_0";

	@Override
	public void runTest(ClientGameTestContext context) {
		String variant = System.getProperty("polnoch.test.variant", "dev");

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			waitForWorld(context, world.getConnection(), variant);

			world.getServer().runCommand("polnoch debug on");
			context.waitFor(client -> ClientDebugState.isEnabled(), TIMEOUT_TICKS);

			world.getServer().runCommand("give @a polnoch:debug_marker");
			context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(PolnochItems.DEBUG_MARKER), TIMEOUT_TICKS);
			context.waitTicks(10);
			context.takeScreenshot("polnoch-" + variant + "-world");

			int reloads = ContentManager.reloadCount();
			world.getServer().runCommand("polnoch reload");
			context.waitFor(client -> ContentManager.reloadCount() > reloads, TIMEOUT_TICKS);

			if (!ContentManager.lastReport().problems().isEmpty()) {
				throw new AssertionError("content errors after /polnoch reload: " + ContentManager.lastReport().problems());
			}

			world.getServer().runCommand("polnoch debug off");
			context.waitFor(client -> !ClientDebugState.isEnabled(), TIMEOUT_TICKS);

			playTrial(context, world.getServer(), world.getConnection(), variant);
		}

		// The pack run turns this off: the test's dedicated server runs inside the client JVM with every client mod
		// loaded, and e4mc 6.2.3 crashes a dedicated 26.x server on player join (see docs/ARCHITECTURE.md).
		if (Boolean.parseBoolean(System.getProperty("polnoch.test.dedicatedServer", "true"))) {
			acceptEulaIfAllowed();

			try (TestDedicatedServerContext server = context.worldBuilder().createServer()) {
				try (TestDedicatedServerConnection connection = server.connect()) {
					// Being in the world means the server accepted our network protocol version.
					waitForWorld(context, connection, variant);

					server.runCommand("polnoch debug on");
					context.waitFor(client -> ClientDebugState.isEnabled(), TIMEOUT_TICKS);
					context.waitTicks(10);
					context.takeScreenshot("polnoch-" + variant + "-dedicated-server");
					server.runCommand("polnoch debug off");
					context.waitFor(client -> !ClientDebugState.isEnabled(), TIMEOUT_TICKS);

					server.runCommand("give @a minecraft:emerald 3");
					context.waitFor(client -> count(client, Items.EMERALD) == 3, TIMEOUT_TICKS);
					server.runCommand("polnoch trial start " + TRIAL + " @a 7");
					context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
					enterInstance(context, server);
					waitForWorld(context, connection, variant);
				}

				// Disconnected mid-round: the round goes on and waits for the player.
				server.waitFor(TrialClientChecks::roundMissesAPlayer, TIMEOUT_TICKS);

				try (TestDedicatedServerConnection connection = server.connect()) {
					context.waitFor(client -> inInstance(client) && ClientTrialState.inRound(), TIMEOUT_TICKS);
					waitForWorld(context, connection, variant);
					context.waitTicks(20);
					context.takeScreenshot("polnoch-" + variant + "-trial-rejoined");

					server.runCommand("polnoch trial finish");
					returnHome(context, server);
					context.waitFor(client -> count(client, Items.EMERALD) == 3, TIMEOUT_TICKS);
				}
			}
		}

		Polnoch.LOGGER.info("Polnoch client gametest passed (variant {})", variant);
	}

	/**
	 * A round of Полигон-0 in singleplayer: start, a real right click on a fuse, the results, the way back
	 * with the things the player had.
	 */
	private static void playTrial(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		server.runCommand("clear @a");
		server.runCommand("give @a minecraft:diamond 5");
		context.waitFor(client -> count(client, Items.DIAMOND) == 5, TIMEOUT_TICKS);

		// The command from the roadmap: the short id means polnoch:polygon_0.
		server.runCommand("polnoch trial start polygon_0 @a 20261205");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitTicks(60);
		context.takeScreenshot("polnoch-" + variant + "-trial-start");

		// Walk up to the first fuse, look at it and right-click it, as a player does.
		TrialClientChecks.Spot spot = server.computeOnServer(TrialClientChecks::fuseSpot);
		server.runCommand("execute in " + spot.dimension() + " run tp @a " + (spot.feet().getX() + 0.5) + " " + spot.feet().getY() + " "
				+ (spot.feet().getZ() + 0.5) + " 0 0");
		context.waitTicks(10);
		context.getInput().lookAt(spot.target());
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> TrialClientChecks.progress(s, "fuses") >= 1, TIMEOUT_TICKS);
		context.waitFor(client -> count(client, PolnochItems.FUSE) == 1, TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-trial-pickup");

		server.runCommand("polnoch trial finish");
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.RESULTS.ordinal(), TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-trial-results");

		returnHome(context, server);
		waitForWorld(context, connection, variant);

		if (context.computeOnClient(client -> count(client, Items.DIAMOND)) != 5) {
			throw new AssertionError("the diamonds did not come back after the trial");
		}

		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-trial-returned");
	}

	/** Shortens waiting and briefing until the player is in the instance. */
	private static void enterInstance(ClientGameTestContext context, TestServerContext server) {
		for (int attempt = 0; attempt < 40 && !context.computeOnClient(PolnochClientGameTest::inInstance); attempt++) {
			server.runCommand("polnoch trial skip");
			context.waitTicks(5);
		}

		context.waitFor(PolnochClientGameTest::inInstance, TIMEOUT_TICKS);
	}

	/** Shortens the finale and the results until the player is back home. */
	private static void returnHome(ClientGameTestContext context, TestServerContext server) {
		for (int attempt = 0; attempt < 40 && context.computeOnClient(client -> ClientTrialState.inRound() || inInstance(client)); attempt++) {
			server.runCommand("polnoch trial skip");
			context.waitTicks(5);
		}

		context.waitFor(client -> !ClientTrialState.inRound() && client.level != null && client.level.dimension() == Level.OVERWORLD, TIMEOUT_TICKS);
	}

	private static boolean inInstance(Minecraft client) {
		return client.level != null && client.player != null && InstancePool.isInstance(client.level.dimension());
	}

	private static int count(Minecraft client, Item item) {
		if (client.player == null) {
			return -1;
		}

		int total = 0;

		for (int slot = 0; slot < client.player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = client.player.getInventory().getItem(slot);

			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}

	/**
	 * The dedicated server reads eula.txt from the working directory. The build accepts the EULA for test runs
	 * with -Dpolnoch.test.acceptEula=true (see build.gradle); the file is written here, right before the server
	 * starts, because Gradle may clean the run directory before the task runs.
	 */
	private static void acceptEulaIfAllowed() {
		if (!Boolean.getBoolean("polnoch.test.acceptEula")) {
			return;
		}

		try {
			Files.writeString(Path.of("eula.txt"), "# Accepted by the polnoch build for automated tests (https://aka.ms/MinecraftEULA)\neula=true\n");
		} catch (IOException e) {
			throw new UncheckedIOException("cannot write eula.txt", e);
		}
	}

	private static void waitForWorld(ClientGameTestContext context, TestServerConnection connection, String variant) {
		if ("pack".equals(variant)) {
			// Renderer mods of the pack (Sodium) track chunk rendering themselves: wait for the chunks to
			// arrive and give the renderer a few seconds instead of asking the vanilla renderer.
			connection.waitForChunksDownload();
			context.waitTicks(100);
		} else {
			connection.waitForChunksRender();
		}
	}

	/** Server-side checks of the client test (run on the server thread through computeOnServer). */
	static final class TrialClientChecks {
		private TrialClientChecks() {
		}

		record Spot(String dimension, BlockPos feet, BlockPos target) {
		}

		static Optional<Round> round(MinecraftServer server) {
			return TrialManager.get(server).flatMap(manager -> manager.rounds().stream().findFirst());
		}

		/** Where to stand to reach the first fuse of the round, and the fuse itself. */
		static Spot fuseSpot(MinecraftServer server) {
			Round round = round(server).orElseThrow(() -> new AssertionError("no round is running"));
			BlockPos target = round.objectives().pickupPositions("fuses").getFirst();
			ServerLevel level = round.level();
			int[][] offsets = {{0, 2}, {0, -2}, {2, 0}, {-2, 0}, {1, 2}, {-1, 2}, {1, -2}, {-1, -2}};

			for (int[] offset : offsets) {
				BlockPos feet = target.offset(offset[0], -1, offset[1]);

				if (level.getBlockState(feet).isAir() && level.getBlockState(feet.above()).isAir() && !level.getBlockState(feet.below()).isAir()) {
					return new Spot(level.dimension().identifier().toString(), feet, target);
				}
			}

			throw new AssertionError("no place to stand next to the fuse at " + target);
		}

		static int progress(MinecraftServer server, String task) {
			return round(server).flatMap(round -> round.objectives().task(task)).map(TaskRuntime::progress).orElse(0);
		}

		static boolean roundMissesAPlayer(MinecraftServer server) {
			return round(server).map(round -> round.state() == RoundState.PLAYING
					&& round.participants().stream().anyMatch(participant -> !participant.connected())).orElse(false);
		}
	}
}
