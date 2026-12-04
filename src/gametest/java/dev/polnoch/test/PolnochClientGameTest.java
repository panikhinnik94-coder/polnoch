package dev.polnoch.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.data.ContentManager;
import dev.polnoch.registry.PolnochItems;

/**
 * Client test: a real client creates a world and joins a dedicated server with the mod.
 * It checks the network layer end to end (protocol handshake, server → client payload), the
 * command, content reload and the registry, and takes screenshots for review.
 *
 * <p>Screenshots land in {@code <run dir>/screenshots/polnoch-<variant>-*.png}; the variant
 * ({@code -Dpolnoch.test.variant}) tells apart the plain production run and the run with
 * every mod of the .mrpack.
 */
@SuppressWarnings("UnstableApiUsage")
public class PolnochClientGameTest implements FabricClientGameTest {
	private static final int TIMEOUT_TICKS = 20 * 30;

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
				}
			}
		}

		Polnoch.LOGGER.info("Polnoch client gametest passed (variant {})", variant);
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
}
