package dev.polnoch.enemy;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code grab} («захват») of a behavior tree: while the enemy holds a player it grabbed, it stands and looks at
 * them; the round ({@code Enemies}) holds them in front of it, counts their struggle and throws them. An enemy whose tree
 * has no such leaf never grabs: its swings are hits.
 *
 * <p>Stage 7: an enemy that drags ({@code behavior.drags}, «Ползун») does not stand — it hauls its player along the floor
 * to below the vent of its duct (the first point of its route) at half its search speed; there, or when the time runs
 * out, the round takes the player away into the shaft.
 */
final class GrabNode {
	private GrabNode() {
	}

	/** Whether it ran (the enemy holds someone). */
	static boolean tick(EnemyBrain brain, int now) {
		Optional<UUID> held = brain.enemies.heldBy(brain);

		if (held.isEmpty()) {
			return false;
		}

		brain.activity = EnemyActivity.GRAB;

		if (brain.definition.behavior().drags()) {
			drag(brain, now);
			return true;
		}

		brain.enemies.host().player(held.get()).ifPresent(player -> brain.lookAt = player.getEyePosition());
		brain.steer(Vec3.ZERO, now);
		return true;
	}

	/** «Ползун» hauls its player towards its duct. */
	private static void drag(EnemyBrain brain, int now) {
		brain.activity = EnemyActivity.DRAG;

		if (brain.dragTo == null) {
			brain.dragTo = below(brain);
		}

		Vec3 to = brain.dragTo.subtract(brain.mob.position());
		double distance = to.length();

		if (distance < 1.0) {
			brain.dragArrived();
			brain.steer(Vec3.ZERO, now);
			return;
		}

		double step = Math.min(brain.definition.speeds().search() / 40.0, distance);
		Vec3 velocity = to.scale(step / distance);
		// It drags backwards: its face to the player, its back to the duct.
		brain.lookAt = brain.mob.getEyePosition().subtract(to.scale(1.0 / distance));
		brain.steer(velocity, now);
	}

	/** The floor under the first point of its route (its duct); without a route — where it is. */
	private static Vec3 below(EnemyBrain brain) {
		if (brain.route.isEmpty()) {
			return brain.mob.position();
		}

		BlockPos lair = brain.route.getFirst();
		EnemyPaths paths = new EnemyPaths(brain.level(), brain.enemies().rules(false, false));

		for (int down = 0; down <= 6; down++) {
			BlockPos floor = paths.nearestStandable(lair.below(down), 2);

			if (floor != null) {
				return Vec3.atBottomCenterOf(floor);
			}
		}

		return Vec3.atBottomCenterOf(lair);
	}
}
