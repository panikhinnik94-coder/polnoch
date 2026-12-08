package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Leaf {@code ward_round} («обход палат», stage 15) of a host's behavior tree: the script orders a round of a ward
 * ({@link EnemyBrain#orderRound}); it walks from bed to bed in the order it was given and looks under each for
 * {@code look_seconds}, its lamp lighting the floor — whoever lies under that bed is found and pulled out. Only a player
 * it spots in the open breaks the round off; when the last bed is done it goes back to its patrol.
 */
final class WardRoundNode {
	private WardRoundNode() {
	}

	static void tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.planIndex >= brain.plan.size()) {
			brain.plan = List.of();
			brain.resumePatrol(now);
			return;
		}

		HidingSpot bed = brain.plan.get(brain.planIndex);

		if (brain.checkTicks == 0) {
			brain.nav.moveTo(bed.standPos(), brain.definition.speeds().patrol(), 0.45, false, true);
			EnemyNavigator.Status status = brain.nav.status();

			if (status == EnemyNavigator.Status.ARRIVED && brain.stateTicks > 1) {
				brain.checkTicks = 1;
				brain.nav.stop();
				brain.level().playSound(null, bed.spot(), SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.HOSTILE, 0.6F, 0.7F);
			} else if (status == EnemyNavigator.Status.FAILED) {
				brain.planIndex++;
			}

			return;
		}

		brain.activity = EnemyActivity.CHECK_SPOT;
		brain.lookAt = bed.lookAt();
		brain.checkTicks++;
		int look = node.bedLookTicks();

		if (brain.checkTicks == Math.max(1, look / 2)) {
			Optional<ServerPlayer> inside = brain.enemies.occupant(bed);

			if (inside.isPresent()) {
				HidingSearchNode.found(brain, inside.get(), bed, now);
				return;
			}
		}

		if (brain.checkTicks >= look) {
			brain.enemies.markChecked(bed);
			brain.checkedSpots.add(bed.spot());
			brain.planIndex++;
			brain.checkTicks = 0;
		}
	}
}
