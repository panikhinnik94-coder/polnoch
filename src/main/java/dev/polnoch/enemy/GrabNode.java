package dev.polnoch.enemy;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code grab} («захват») of a behavior tree: while the enemy holds a player it grabbed, it stands and looks at
 * them; the round ({@code Enemies}) holds them in front of it, counts their struggle and throws them. An enemy whose tree
 * has no such leaf never grabs: its swings are hits.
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
		brain.enemies.host().player(held.get()).ifPresent(player -> brain.lookAt = player.getEyePosition());
		brain.steer(Vec3.ZERO, now);
		return true;
	}
}
