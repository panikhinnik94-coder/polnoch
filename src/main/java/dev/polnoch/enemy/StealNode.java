package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/**
 * Leaf {@code steal} («крадётся», stage 7, «Шептун») of a behavior tree: on its patrol it notices a player on their feet
 * within {@code range} blocks who is alone — no teammate within {@link #ALONE} blocks — and sneaks up to them. Within
 * reach it takes what it can (its file's {@code steal}: battery charge of the night vision, or a thing from the pockets),
 * whispers and runs for the far end of its route for {@code seconds}. A teammate coming close, or the player hiding,
 * spoils it: it leaves them alone. «Держаться вместе» is the answer.
 */
final class StealNode {
	/** A player with nobody else this close is alone. */
	static final double ALONE = 5.0;
	/** It takes its due from this close. */
	static final double REACH = 1.6;
	/** A player above or below this much is on another floor. */
	static final double FLOOR = 2.5;
	/** It gives up sneaking up on someone after this long. */
	static final int SNEAK_TICKS = 600;

	private StealNode() {
	}

	/** Whether the leaf ran (the enemy sneaks or runs). */
	static boolean tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.state == EnemyState.PATROL || brain.state == EnemyState.IDLE) {
			ServerPlayer prey = prey(brain, node.stealRange());

			if (prey == null) {
				return false;
			}

			brain.setState(EnemyState.STEAL, now);
			brain.target = prey.getUUID();
			brain.stealRunning = false;
			brain.stealUntil = now + SNEAK_TICKS;
		}

		if (brain.state != EnemyState.STEAL) {
			return false;
		}

		if (brain.stealRunning) {
			brain.nav.moveTo(brain.stealTo, brain.definition.speeds().chase(), 1.0, false, true);
			EnemyNavigator.Status status = brain.nav.status();

			if (now >= brain.stealUntil || brain.stateTicks > 2 && (status == EnemyNavigator.Status.ARRIVED || status == EnemyNavigator.Status.FAILED)) {
				brain.target = null;
				brain.resumePatrol(now);
			}

			return true;
		}

		Optional<ServerPlayer> found = brain.target == null ? Optional.empty() : brain.enemies.host().player(brain.target);

		if (found.isEmpty() || now >= brain.stealUntil || !fair(brain, found.get())) {
			brain.target = null;
			brain.resumePatrol(now);
			return true;
		}

		ServerPlayer prey = found.get();
		brain.nav.moveTo(prey.position(), brain.definition.speeds().search(), 1.0, false, true);

		if (brain.mob.position().distanceTo(prey.position()) <= REACH) {
			brain.activity = EnemyActivity.STEAL;
			brain.lookAt = prey.getEyePosition();
			brain.enemies.steal(brain, prey);
			brain.mob.gesture(EnemyGesture.STEAL, 0);
			EnemyEntity mob = brain.mob;
			brain.level().playSound(null, mob.getX(), mob.getY(), mob.getZ(), SoundEvents.VEX_AMBIENT, SoundSource.HOSTILE, 0.7F, 0.5F);
			brain.stealRunning = true;
			brain.stealTo = farthest(brain, prey.position());
			brain.stealUntil = now + node.stealFleeTicks();
			brain.nav.stop();
		}

		return true;
	}

	/** The nearest player on their feet within range who is alone and in the open, on its floor. */
	private static ServerPlayer prey(EnemyBrain brain, double range) {
		ServerPlayer best = null;
		double bestDistance = range;

		for (ServerPlayer player : brain.enemies.host().playersInPlay()) {
			double distance = player.position().distanceTo(brain.mob.position());

			if (distance <= bestDistance && fair(brain, player)) {
				best = player;
				bestDistance = distance;
			}
		}

		return best;
	}

	/** On their feet, not hiding, not held, on its floor, and nobody else close to them. */
	private static boolean fair(EnemyBrain brain, ServerPlayer player) {
		UUID id = player.getUUID();

		if (!brain.enemies.host().onFeet(id) || brain.enemies.grabbed(id) || Math.abs(player.getY() - brain.mob.getY()) > FLOOR
				|| brain.enemies.host().concealment(id).map(concealment -> concealment.hiding().hidden()).orElse(true)) {
			return false;
		}

		for (ServerPlayer other : brain.enemies.host().playersInPlay()) {
			if (other != player && brain.enemies.host().onFeet(other.getUUID()) && other.position().distanceTo(player.position()) <= ALONE) {
				return false;
			}
		}

		return true;
	}

	/** The point of its route farthest from where it stole; without a route — a little way off. */
	private static Vec3 farthest(EnemyBrain brain, Vec3 from) {
		List<BlockPos> route = brain.route;
		Vec3 best = brain.mob.position();
		double bestDistance = -1.0;

		for (BlockPos point : route) {
			Vec3 at = Vec3.atBottomCenterOf(point);
			double distance = at.distanceTo(from);

			if (distance > bestDistance) {
				best = at;
				bestDistance = distance;
			}
		}

		return best;
	}
}
