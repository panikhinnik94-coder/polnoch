package dev.polnoch.enemy;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code stunned} of a behavior tree: while stunned («Искра», a shocker, a player who broke free) the enemy stands
 * with its head down and does nothing else; a grabbed player is let go by the round ({@code Enemies}).
 */
final class StunnedNode {
	private StunnedNode() {
	}

	/** Whether it ran (the enemy is stunned). */
	static boolean tick(EnemyBrain brain, int now) {
		if (brain.stunTicks <= 0) {
			return false;
		}

		brain.stunTicks--;
		brain.activity = EnemyActivity.STUNNED;
		brain.windup = 0;
		EnemyEntity mob = brain.mob;
		brain.level().sendParticles(ParticleTypes.CRIT, mob.getX(), mob.getEyeY() + 0.4, mob.getZ(), 1, 0.2, 0.1, 0.2, 0.0);
		brain.steer(Vec3.ZERO, now);
		return true;
	}
}
