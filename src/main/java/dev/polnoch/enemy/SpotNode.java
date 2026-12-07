package dev.polnoch.enemy;

import net.minecraft.server.level.ServerPlayer;

/**
 * Leaf {@code spot} of a behavior tree: what the enemy does about the players it is fully aware of. One it sees in the
 * open is chased (another one than the target only while the target is out of sight); one it makes out inside a hiding
 * spot sends it to pull them out. The leaf never runs on its own — it fails, and the leaf of the enemy's state (maybe the
 * chase it has just started) runs after it in the same tick.
 */
final class SpotNode {
	private SpotNode() {
	}

	static void tick(EnemyBrain brain, int now) {
		ServerPlayer spotted = brain.spotted();

		if (spotted != null && (brain.state != EnemyState.CHASE || !spotted.getUUID().equals(brain.target) && !brain.sees(brain.target))) {
			brain.startChase(spotted, now);
		} else if (spotted == null && brain.state != EnemyState.CHASE) {
			brain.spottedHidden(now);
		}
	}
}
