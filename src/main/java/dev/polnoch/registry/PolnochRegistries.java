package dev.polnoch.registry;

import dev.polnoch.Polnoch;

/**
 * Single bootstrap for everything the mod puts into Minecraft registries.
 * Each group (items, later blocks, entities, sounds) lives in its own class and is
 * registered from {@link #init()} so the order stays explicit.
 */
public final class PolnochRegistries {
	private PolnochRegistries() {
	}

	public static void init() {
		int blocks = PolnochBlocks.init();
		int items = PolnochItems.init();
		int entities = PolnochEntities.init();
		Polnoch.LOGGER.debug("Registered {} blocks, {} items and {} entity types", blocks, items, entities);
	}
}
