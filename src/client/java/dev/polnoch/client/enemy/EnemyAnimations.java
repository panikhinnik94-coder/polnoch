package dev.polnoch.client.enemy;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;

import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.model.AnimationSet;
import dev.polnoch.enemy.model.EntityModels;
import dev.polnoch.registry.PolnochEntities;

/**
 * The animators of the enemies a client sees (stage 8), one each ({@link EnemyAnimator}). They tick with the client
 * for every enemy in the world, drawn or not — an enemy behind a wall still steps, and its steps are heard — and go when
 * the enemy does.
 */
public final class EnemyAnimations {
	private static final Map<Integer, EnemyAnimator> ANIMATORS = new HashMap<>();
	private static final Map<AnimationSet, SetIndex> INDEXES = new IdentityHashMap<>();

	private EnemyAnimations() {
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(EnemyAnimations::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> ANIMATORS.clear());
	}

	/** The numbered bones and clips of a set, made once. */
	static SetIndex index(AnimationSet set) {
		return INDEXES.computeIfAbsent(set, SetIndex::new);
	}

	/** The animator of an enemy, made on first use; null when its body has no animations. */
	static EnemyAnimator animator(EnemyEntity entity) {
		EnemyAnimator animator = ANIMATORS.get(entity.getId());

		if (animator != null && animator.entity() == entity) {
			return animator;
		}

		Optional<AnimationSet> set = EntityModels.get().animationsOf(PolnochEntities.bodyOf(entity.getType()));

		if (set.isEmpty()) {
			return null;
		}

		animator = new EnemyAnimator(entity, index(set.get()));
		ANIMATORS.put(entity.getId(), animator);
		return animator;
	}

	/** The animator of the enemy with this entity id, if the client has one. */
	public static Optional<EnemyAnimator> byId(int id) {
		return Optional.ofNullable(ANIMATORS.get(id));
	}

	private static void tick(Minecraft client) {
		if (client.level == null) {
			ANIMATORS.clear();
			return;
		}

		if (client.isPaused()) {
			return;
		}

		for (Entity entity : client.level.entitiesForRendering()) {
			if (entity instanceof EnemyEntity enemy) {
				EnemyAnimator animator = animator(enemy);

				if (animator != null) {
					animator.tick(client);
				}
			}
		}

		ANIMATORS.values().removeIf(animator -> animator.entity().isRemoved() || animator.entity().level() != client.level);
	}

	/** Seconds the enemy with this entity id has played {@code gesture}, or −1 when it does not play it (the client test). */
	public static float gestureSeconds(int id, EnemyGesture gesture) {
		EnemyAnimator animator = ANIMATORS.get(id);
		return animator == null ? -1.0F : animator.gestureSeconds(gesture, 0.0F);
	}

	/** What every enemy plays, a line each (the client test logs it). */
	public static String describe() {
		StringBuilder out = new StringBuilder();

		for (EnemyAnimator animator : ANIMATORS.values()) {
			out.append(animator.describe()).append('\n');
		}

		return out.toString();
	}
}
