package dev.polnoch.registry;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.entity.CameraEye;
import dev.polnoch.entity.ThrownDistraction;
import dev.polnoch.entity.ThrownGadget;

/** Entity types of the mod. */
public final class PolnochEntities {
	/** A thrown bottle or brick (stage 3): the client draws it as its item, like a snowball. */
	public static final EntityType<ThrownDistraction> THROWN_ITEM = register("thrown_item",
			EntityType.Builder.<ThrownDistraction>of(ThrownDistraction::new, MobCategory.MISC)
					.sized(0.25F, 0.25F)
					.clientTrackingRange(4)
					.updateInterval(10)
					.noLootTable());

	/**
	 * «Санитар», the enemy of stage 4 ({@link EnemyEntity}): as tall as a player, a dummy model until stage 8. Never
	 * saved — a round spawns its enemies and removes them.
	 */
	public static final EntityType<EnemyEntity> ORDERLY = register("orderly",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.6F, 1.95F)
					.eyeHeight(1.74F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/**
	 * Доктор Шелест, the host of «Корпус «Белый» (stage 15): the body of an enemy like the orderly's, a dummy in a surgeon's
	 * gown pushing an operating lamp until his own model (stage 8). Never saved.
	 */
	public static final EntityType<EnemyEntity> SHELEST = register("shelest",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.6F, 1.95F)
					.eyeHeight(1.74F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/**
	 * «Громила» (stage 7): broad and heavy, as tall as a door — wider than an orderly, so a passage one block wide is not
	 * his way (the way finder agrees, {@code behavior.wide}). Never saved.
	 */
	public static final EntityType<EnemyEntity> BRUTE = register("brute",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.9F, 1.95F)
					.eyeHeight(1.74F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/** «Слухач» (stage 7): thin and blind, its head cocked to listen. Never saved. */
	public static final EntityType<EnemyEntity> LISTENER = register("listener",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.6F, 1.95F)
					.eyeHeight(1.74F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/**
	 * «Ползун» (stage 7): a long body pressed flat, small enough for a duct; it has no gravity — its brain moves it over
	 * floors, walls and ceilings. Never saved.
	 */
	public static final EntityType<EnemyEntity> CRAWLER = register("crawler",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.7F, 0.7F)
					.eyeHeight(0.45F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/** «Шептун» (stage 7): slight and stooped; nobody sees it without a night vision device. Never saved. */
	public static final EntityType<EnemyEntity> WHISPERER = register("whisperer",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.5F, 1.8F)
					.eyeHeight(1.6F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/**
	 * Stage 8: Кочегар, the host of «Ржавчина» (stage 16) — as broad as «Громила», a furnace in his chest. His body is ready;
	 * his behaviour comes with his zone. Never saved.
	 */
	public static final EntityType<EnemyEntity> STOKER = register("stoker",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.9F, 1.95F)
					.eyeHeight(1.7F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/** Stage 8: Библиотекарша, the host of «Тишина» (stage 17): tall and thin. Never saved. */
	public static final EntityType<EnemyEntity> LIBRARIAN = register("librarian",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.6F, 1.95F)
					.eyeHeight(1.8F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/** Stage 8: Машинист, the host of «Глубина» (stage 18). Never saved. */
	public static final EntityType<EnemyEntity> MACHINIST = register("machinist",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.7F, 1.95F)
					.eyeHeight(1.74F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/** Stage 8: Егерь, the host of «Сосны» (stage 19). Never saved. */
	public static final EntityType<EnemyEntity> HUNTSMAN = register("huntsman",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.6F, 1.95F)
					.eyeHeight(1.74F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/** Stage 8: a dog of Егерь (stage 19): low and long. Never saved. */
	public static final EntityType<EnemyEntity> HOUND = register("hound",
			EntityType.Builder.<EnemyEntity>of(EnemyEntity::new, MobCategory.MONSTER)
					.sized(0.7F, 0.9F)
					.eyeHeight(0.75F)
					.clientTrackingRange(10)
					.noSave()
					.noLootTable());

	/**
	 * The eye of a surveillance camera (stage 7): nothing to see, only a place and a direction a player who dropped out
	 * looks from when they watch the cameras. Never saved — the round puts its cameras up and takes them down.
	 */
	public static final EntityType<CameraEye> CAMERA_EYE = register("camera_eye",
			EntityType.Builder.<CameraEye>of(CameraEye::new, MobCategory.MISC)
					.sized(0.2F, 0.2F)
					.eyeHeight(0.1F)
					.clientTrackingRange(8)
					.updateInterval(2)
					.noSave()
					.noLootTable());

	/**
	 * A thrown gadget of a module (stage 5): the smoke canister of «Туман», the decoy of «Сверчок»; drawn as its item.
	 * Never saved — the round removes it.
	 */
	public static final EntityType<ThrownGadget> GADGET = register("gadget",
			EntityType.Builder.<ThrownGadget>of(ThrownGadget::new, MobCategory.MISC)
					.sized(0.3F, 0.3F)
					.clientTrackingRange(6)
					.updateInterval(5)
					.noSave()
					.noLootTable());

	private static final Map<Identifier, EntityType<EnemyEntity>> ENEMY_BODIES = enemyBodies();

	private PolnochEntities() {
	}

	private static Map<Identifier, EntityType<EnemyEntity>> enemyBodies() {
		Map<Identifier, EntityType<EnemyEntity>> out = new LinkedHashMap<>();
		out.put(EnemyDefinition.ORDERLY, ORDERLY);
		out.put(EnemyDefinition.SHELEST, SHELEST);
		out.put(EnemyDefinition.BRUTE, BRUTE);
		out.put(EnemyDefinition.LISTENER, LISTENER);
		out.put(EnemyDefinition.CRAWLER, CRAWLER);
		out.put(EnemyDefinition.WHISPERER, WHISPERER);
		out.put(EnemyDefinition.STOKER, STOKER);
		out.put(EnemyDefinition.LIBRARIAN, LIBRARIAN);
		out.put(EnemyDefinition.MACHINIST, MACHINIST);
		out.put(EnemyDefinition.HUNTSMAN, HUNTSMAN);
		out.put(EnemyDefinition.HOUND, HOUND);

		if (!out.keySet().equals(new LinkedHashSet<>(EnemyDefinition.BODIES))) {
			throw new IllegalStateException("Every body of EnemyDefinition.BODIES needs an entity type: " + EnemyDefinition.BODIES);
		}

		return out;
	}

	/** The body of an enemy by the {@code body} of its file: every body of {@link EnemyDefinition#BODIES} has its own type. */
	public static EntityType<EnemyEntity> enemyBody(Identifier body) {
		return ENEMY_BODIES.getOrDefault(body, ORDERLY);
	}

	/** The body of an entity type of an enemy, the other way round ({@code polnoch:orderly} ...). */
	public static Identifier bodyOf(EntityType<?> type) {
		for (Map.Entry<Identifier, EntityType<EnemyEntity>> entry : ENEMY_BODIES.entrySet()) {
			if (entry.getValue() == type) {
				return entry.getKey();
			}
		}

		return EnemyDefinition.ORDERLY;
	}

	/** Every enemy body's entity type, in the order of {@link EnemyDefinition#BODIES}. */
	public static List<EntityType<EnemyEntity>> enemyTypes() {
		return List.copyOf(ENEMY_BODIES.values());
	}

	private static <T extends net.minecraft.world.entity.Entity> EntityType<T> register(String name, EntityType.Builder<T> builder) {
		ResourceKey<EntityType<?>> key = ResourceKey.create(Registries.ENTITY_TYPE, Polnoch.id(name));
		return Registry.register(BuiltInRegistries.ENTITY_TYPE, key, builder.build(key));
	}

	/** Loads the class (which registers the entity types), gives the enemy its attributes, returns how many types there are. */
	static int init() {
		for (EntityType<EnemyEntity> type : ENEMY_BODIES.values()) {
			FabricDefaultAttributeRegistry.register(type, EnemyEntity.createAttributes());
		}

		return ENEMY_BODIES.size() + 3;
	}
}
