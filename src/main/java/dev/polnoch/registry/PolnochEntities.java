package dev.polnoch.registry;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

import dev.polnoch.Polnoch;
import dev.polnoch.entity.ThrownDistraction;

/** Entity types of the mod. */
public final class PolnochEntities {
	/** A thrown bottle or brick (stage 3): the client draws it as its item, like a snowball. */
	public static final EntityType<ThrownDistraction> THROWN_ITEM = register("thrown_item",
			EntityType.Builder.<ThrownDistraction>of(ThrownDistraction::new, MobCategory.MISC)
					.sized(0.25F, 0.25F)
					.clientTrackingRange(4)
					.updateInterval(10)
					.noLootTable());

	private PolnochEntities() {
	}

	private static <T extends net.minecraft.world.entity.Entity> EntityType<T> register(String name, EntityType.Builder<T> builder) {
		ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Polnoch.id(name));
		return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
	}

	/** Loads the class (which registers the entity types) and returns how many were registered. */
	static int init() {
		return 1;
	}
}
