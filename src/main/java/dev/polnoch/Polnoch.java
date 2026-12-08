package dev.polnoch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.resources.Identifier;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.command.PolnochCommand;
import dev.polnoch.config.ConfigManager;
import dev.polnoch.data.ContentManager;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.door.DoorInteractions;
import dev.polnoch.editor.MapEditor;
import dev.polnoch.gear.GearInteractions;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochRegistries;
import dev.polnoch.trial.TrialManager;

/**
 * Common entry point of the mod. Runs on both the client and the dedicated server.
 *
 * <p>Initialization order matters: config first (other systems read it), then registries and
 * attachments, content loading, networking, server state, interactions, trials (whose interactions come
 * first), gear (loot, lock picks, the shocker), doors and commands.
 */
public final class Polnoch implements ModInitializer {
	public static final String MOD_ID = "polnoch";
	public static final Logger LOGGER = LoggerFactory.getLogger("Polnoch");

	private static volatile boolean initialized;

	@Override
	public void onInitialize() {
		ConfigManager.load();
		PolnochRegistries.init();
		PolnochAttachments.init();
		ContentManager.init();
		PolnochNetwork.init();
		DebugMode.init();
		InteractionManager.init();
		TrialManager.init();
		InteractionManager.register(new GearInteractions());
		InteractionManager.register(new DoorInteractions());
		MapEditor.init();
		PolnochCommand.init();

		initialized = true;
		LOGGER.info("Polnoch {} initialized (network protocol {}, Minecraft {}, Fabric Loader {})",
				modVersion(), PolnochNetwork.PROTOCOL_VERSION, minecraftVersion(), loaderVersion());
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	public static boolean isInitialized() {
		return initialized;
	}

	public static String modVersion() {
		return versionOf(MOD_ID);
	}

	public static String minecraftVersion() {
		return versionOf("minecraft");
	}

	public static String loaderVersion() {
		return versionOf("fabricloader");
	}

	private static String versionOf(String modId) {
		return FabricLoader.getInstance().getModContainer(modId)
				.map(container -> container.getMetadata().getVersion().getFriendlyString())
				.orElse("?");
	}
}
