package dev.polnoch.gear;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.interaction.InteractionProvider;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.objective.UseResult;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundGear;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialManager;

/**
 * What a player can do with the gear in a playing round (stage 5), asked after the round's own interactions and before
 * the doors': search a container for loot (held), pick a lock with a lock pick (a click starts the game), stun an
 * enemy within reach with a shocker — or the one that holds the player, wherever they look.
 */
public final class GearInteractions implements InteractionProvider {
	@Override
	public Optional<Interaction> find(ServerPlayer player, InteractionTarget target) {
		Optional<Round> found = TrialManager.get(player.level().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()));

		if (found.isEmpty() || found.get().state() != RoundState.PLAYING) {
			return Optional.empty();
		}

		Round round = found.get();
		Optional<Participant> participant = round.participant(player.getUUID());

		if (participant.isEmpty() || !participant.get().inside() || !participant.get().role().able() || participant.get().concealment().hiding().enclosed()
				|| round.instance().map(instance -> instance.level() != player.level()).orElse(true)) {
			return Optional.empty();
		}

		Optional<EnemyBrain> holder = round.enemies().holder(player.getUUID());

		if (holder.isPresent()) {
			// Held: the shocker is the only thing to reach for.
			return RoundGear.carries(player, PolnochItems.SHOCKER) ? Optional.of(shock(round, holder.get())) : Optional.empty();
		}

		return switch (target) {
			case InteractionTarget.OfBlock(BlockPos pos) -> block(round, player, participant.get(), pos);
			case InteractionTarget.OfEntity entity -> entity.entity(player.level()).flatMap(other -> enemy(round, player, other));
			case InteractionTarget.Nothing nothing -> Optional.empty();
		};
	}

	private static Optional<Interaction> block(Round round, ServerPlayer player, Participant participant, BlockPos pos) {
		if (player.level().getBlockState(pos).getBlock() instanceof LootContainerBlock) {
			return round.gear().loot().interaction(player, participant, pos);
		}

		Optional<BlockPos> lower = Doors.lowerHalf(player.level(), pos);

		if (lower.isPresent() && Doors.lock(player.level(), lower.get()).orElse(DoorLock.NONE) == DoorLock.LOCKED
				&& RoundGear.carries(player, PolnochItems.LOCKPICK)) {
			BlockPos lock = lower.get();
			return Interaction.instant("lockpick:" + lock.toShortString(), Component.translatable("hud.polnoch.hint.lockpick"), clicker -> {
				round.gear().startLockpick(clicker, participant, lock);
				return UseResult.CONSUME;
			}).optional();
		}

		return Optional.empty();
	}

	private static Optional<Interaction> enemy(Round round, ServerPlayer player, Entity entity) {
		if (!(entity instanceof EnemyEntity mob) || !RoundGear.carries(player, PolnochItems.SHOCKER)) {
			return Optional.empty();
		}

		double reach = ContentManager.CONSUMABLE.get(Polnoch.id("shocker")).map(ConsumableDefinition::reach).orElse(2.5);

		if (player.distanceTo(mob) > reach + 0.6) {
			return Optional.empty();
		}

		return round.enemies().brain(mob).map(brain -> shock(round, brain));
	}

	private static Interaction shock(Round round, EnemyBrain brain) {
		return Interaction.instant("shocker:" + brain.mob().getId(), Component.translatable("hud.polnoch.hint.shocker"), clicker -> {
			round.gear().shock(clicker, brain);
			return UseResult.CONSUME;
		}).build();
	}
}
