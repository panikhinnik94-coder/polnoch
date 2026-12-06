package dev.polnoch.gear;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

import dev.polnoch.data.ContentManager;
import dev.polnoch.net.GearRulesPayload;

/**
 * Numbers of the gear both sides need while a player applies a consumable. The server reads them from its data
 * ({@code consumable} content); a client connected to a server has no data of its own, so the server sends them when
 * the player enters a round ({@link GearRulesPayload}) and the client keeps them here.
 */
public final class GearRules {
	private static volatile Map<Identifier, Integer> client = Map.of();

	private GearRules() {
	}

	/** What the server sends: the use ticks of every consumable that is applied by holding. */
	public static GearRulesPayload payload() {
		Map<Identifier, Integer> ticks = new LinkedHashMap<>();
		ContentManager.CONSUMABLE.entries().forEach((id, definition) -> {
			if (definition.useTicks() > 0) {
				ticks.put(id, definition.useTicks());
			}
		});
		return new GearRulesPayload(ticks);
	}

	/** The client got the numbers from its server. */
	public static void setClient(Map<Identifier, Integer> useTicks) {
		client = Map.copyOf(useTicks);
	}

	/** Ticks applying the item takes on this side (0 — not applied by holding). */
	public static int useTicks(Item item, boolean clientSide) {
		Identifier id = BuiltInRegistries.ITEM.getKey(item);

		if (clientSide) {
			Integer ticks = client.get(id);

			if (ticks != null) {
				return ticks;
			}
		}

		// The server, or a client in its own world before the numbers arrived: the data is right here.
		return ContentManager.CONSUMABLE.get(id).map(ConsumableDefinition::useTicks).orElse(0);
	}
}
