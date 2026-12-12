package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;

import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.Polnoch;
import dev.polnoch.stealth.Senses;

/**
 * Leaf {@code hiding_search} («обыск укрытий») of a behavior tree: checks the hiding spots of its plan one by one — the one
 * it saw someone get into (or heard from) first and for sure, then the nearest. At each it stands in front, opens a
 * locker or a crate, looks inside for {@code look_seconds}, and at {@code find_at_seconds} rolls the chance to find
 * whoever is there ({@code Senses.findChance}): found, they are pulled out and grabbed. A noise elsewhere draws it away
 * between spots, but not from the spot it is sure of. When the plan is done it searches the area for half the time.
 *
 * <p>Stage 7: an enemy that breaks hiding spots ({@code behavior.breaks_hiding_spots}, «Громила») does not open a locker
 * or a crate — at {@code find_at_seconds} it smashes it: whoever is inside is found, and the spot is gone for the round.
 */
final class HidingSearchNode {
	/** The door or lid of a locker or crate opens on this tick of looking into it. */
	static final int OPEN_TICK = 2;

	private HidingSearchNode() {
	}

	static void tick(EnemyBrain brain, BehaviorNode node, int now) {
		if (brain.checkTicks == 0 && (brain.certain == null || brain.planIndex > 0) && brain.serves(EnemyState.INVESTIGATE)
				&& brain.freshInterest(brain.definition.suspicion().investigate(), now)) {
			// A noise elsewhere draws it away (a bottle) — but a spot it saw someone get into it checks first.
			brain.startInvestigate(now);
			return;
		}

		if (brain.planIndex >= brain.plan.size()) {
			brain.target = null;
			brain.certain = null;
			brain.startSearch(brain.searchCenter, (int) Math.round(brain.definition.memory().searchSeconds() * 10), now);
			return;
		}

		HidingSpot spot = brain.plan.get(brain.planIndex);

		if (brain.checkTicks == 0) {
			brain.nav.moveTo(spot.standPos(), brain.definition.speeds().search(), 0.45, true, true);
			EnemyNavigator.Status status = brain.nav.status();

			if (status == EnemyNavigator.Status.ARRIVED && brain.stateTicks > 1) {
				brain.checkTicks = 1;
				brain.nav.stop();
			} else if (status == EnemyNavigator.Status.FAILED) {
				brain.planIndex++;
			}

			return;
		}

		brain.activity = EnemyActivity.CHECK_SPOT;
		brain.lookAt = spot.lookAt();
		brain.checkTicks++;
		Senses senses = brain.enemies.host().senses();

		if (brain.checkTicks == OPEN_TICK && spot.kind().enclosed() && !brain.definition.behavior().breaksHidingSpots()) {
			senses.openFor(spot.spot());
			brain.opened = true;
		}

		if (brain.definition.behavior().breaksHidingSpots() && spot.kind().enclosed()
				&& brain.checkTicks == Math.max(2, node.findAtTicks() - brain.smashLead())) {
			// Stage 8: the fists go up ahead, so they come down on it when it breaks.
			brain.mob.gesture(EnemyGesture.SMASH, 0);
		}

		if (brain.checkTicks == node.findAtTicks() && brain.definition.behavior().breaksHidingSpots() && spot.kind().enclosed()) {
			Optional<ServerPlayer> inside = brain.enemies.occupant(spot);
			brain.activity = EnemyActivity.SMASH;
			brain.opened = false;

			if (inside.isPresent()) {
				found(brain, inside.get(), spot, now);
			} else {
				brain.enemies.markChecked(spot);
				brain.checkedSpots.add(spot.spot());
				brain.planIndex++;
				brain.checkTicks = 0;
			}

			brain.enemies.smash(brain, spot);
			return;
		}

		if (brain.checkTicks == node.findAtTicks()) {
			Optional<ServerPlayer> inside = brain.enemies.occupant(spot);
			boolean sure = brain.certain != null && brain.certain.spot().equals(spot.spot());

			// Stage 15: a spot its lamp shone into hides nobody.
			double chance = inside.isPresent() && brain.revealedSpot(spot.spot()) ? 1.0 : inside.map(player -> senses.findChance(player, sure)).orElse(0.0);

			if (inside.isPresent() && brain.enemies.roll() < chance) {
				found(brain, inside.get(), spot, now);
				return;
			}
		}

		if (brain.checkTicks >= node.lookTicks()) {
			if (brain.opened) {
				senses.shutAfter(spot.spot());
				brain.opened = false;
			}

			brain.enemies.markChecked(spot);
			brain.checkedSpots.add(spot.spot());
			brain.planIndex++;
			brain.checkTicks = 0;
		}
	}

	/** It found someone in a hiding spot: pulls them out and holds them. */
	static void found(EnemyBrain brain, ServerPlayer player, HidingSpot spot, int now) {
		Senses senses = brain.enemies.host().senses();
		brain.opened = false;
		brain.enemies.markChecked(spot);
		brain.checkedSpots.add(spot.spot());

		if (spot.kind().enclosed()) {
			senses.pullOut(player);

			if (!brain.definition.behavior().breaksHidingSpots()) {
				// Stage 8: the reach in and the yank out (a smashed spot has nothing left to pull from).
				brain.mob.gesture(EnemyGesture.PULL, 0);
			}
		} else {
			brain.enemies.host().concealment(player.getUUID()).ifPresent(concealment -> concealment.setSeenEntering(false));
		}

		Polnoch.LOGGER.info("Enemy {} found {} in a {}", brain.kind, player.getName().getString(), spot.kind().id());
		brain.enemies.host().bark(brain, "found");
		brain.plan = List.of();
		brain.revealed = null;
		brain.startChase(player, now);

		if (brain.grabs() && brain.enemies.grab(brain, player)) {
			brain.grabsMade++;
			brain.grabCooldown = Math.max(1, (int) Math.round(brain.definition.attacks().grabCooldownSeconds() * 20));
		}
	}
}
