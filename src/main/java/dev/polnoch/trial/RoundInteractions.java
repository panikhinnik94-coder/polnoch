package dev.polnoch.trial;

import java.util.Optional;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import dev.polnoch.body.Body;
import dev.polnoch.door.Doors;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.interaction.InteractionProvider;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.objective.ObjectiveTracker;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.Stat;

/**
 * What a player can do in a playing round: use its objects (a click or a hold, as the task says), help an unconscious
 * teammate up (hold on them), get into a hiding spot and out of it (stage 3), cut a tripwire (stage 6), or, unconscious, get up alone with
 * «Стальной хребет». An unconscious player can do nothing else, and a player shut in a locker can only get out: every
 * click of theirs ends here.
 */
final class RoundInteractions implements InteractionProvider {
	@Override
	public Optional<Interaction> find(ServerPlayer player, InteractionTarget target) {
		Optional<Round> found = TrialManager.get(player.level().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()));

		if (found.isEmpty()) {
			return Optional.empty();
		}

		Round round = found.get();
		Optional<Participant> participant = round.participant(player.getUUID());

		if (round.state() != RoundState.PLAYING || participant.isEmpty() || !participant.get().inside() || !participant.get().role().inPlay()
				|| round.instance().map(instance -> instance.level() != player.level()).orElse(true)) {
			return Optional.empty();
		}

		if (participant.get().role() == PlayerRole.DOWNED) {
			return unconscious(round, player, participant.get().body());
		}

		if (participant.get().concealment().hiding().enclosed()) {
			// Shut in a locker or crate: the only thing to do is to get out.
			return Optional.of(round.senses().leave(player));
		}

		return switch (target) {
			case InteractionTarget.OfBlock block -> round.objectAt(block.pos()).flatMap(object -> object(round, player, object))
					.or(() -> round.traps().interaction(player, block.pos()))
					.or(() -> round.senses().enter(player, block.pos()));
			case InteractionTarget.OfEntity entity -> entity.entity(player.level()).flatMap(other -> revive(round, player, other));
			case InteractionTarget.Nothing nothing -> Optional.empty();
		};
	}

	/** An object of the round: what its task says, or a plain click for an object no task uses. */
	private static Optional<Interaction> object(Round round, ServerPlayer player, RoundObject object) {
		Optional<ObjectiveTracker.ObjectUse> use = round.objectives().describe(player, object);
		String key = "object:" + object.id();

		if (use.isEmpty() && Doors.isDoor(player.level(), object.pos())) {
			// A door that no task needs: the doors' own interactions (open, push, slam) take it.
			return Optional.empty();
		}

		if (use.isEmpty()) {
			// No task needs it: a scripted object (object_used) or scenery that the map marked. A click, as at stage 1.
			Component hint = object.label().map(label -> (Component) Component.translatable("hud.polnoch.hint.click", Component.translatable(label)))
					.orElse(Component.empty());
			// The block keeps its own reaction; a held button does not repeat the click.
			return Interaction.instant(key, hint, clicker -> {
				UseResult result = round.onUseBlock(clicker, object.pos());
				return result == UseResult.IGNORED ? UseResult.PASS : result;
			}).optional();
		}

		ObjectiveTracker.ObjectUse how = use.get();

		if (how.holdTicks() <= 0) {
			return Interaction.instant(key, how.hint(), clicker -> round.onUseBlock(clicker, object.pos())).optional();
		}

		return Interaction.hold(key, how.hint(), how.label(), how.holdTicks(), holder -> round.onUseBlock(holder, object.pos()))
				.valid(holder -> round.objectAt(object.pos()).isPresent())
				.optional();
	}

	/** Help an unconscious teammate up: hold on them, staying close. */
	private static Optional<Interaction> revive(Round round, ServerPlayer helper, Entity entity) {
		if (!(entity instanceof ServerPlayer target) || round.participant(target.getUUID()).map(p -> p.role() != PlayerRole.DOWNED).orElse(true)) {
			return Optional.empty();
		}

		Body helperBody = round.participant(helper.getUUID()).orElseThrow().body();
		Body targetBody = round.participant(target.getUUID()).orElseThrow().body();
		double seconds = round.balance().downed().reviveDurationSeconds() * helperBody.stat(Stat.REVIVE_TIME);
		double range = round.balance().downed().reviveRange();
		String name = helper.getName().getString();

		return Interaction.hold("revive:" + target.getUUID(), Component.translatable("hud.polnoch.hint.revive", target.getName()),
						Component.translatable("hud.polnoch.action.revive", target.getName()), (int) Math.round(seconds * 20),
						holder -> round.revive(target, holder))
				.progress((holder, fraction) -> targetBody.setReviveProgress(target, fraction, name))
				.cancel((holder, fraction) -> targetBody.setReviveProgress(target, 0.0, ""))
				.valid(holder -> target.isAlive() && round.participant(target.getUUID()).map(p -> p.role() == PlayerRole.DOWNED).orElse(false)
						&& holder.distanceTo(target) <= range)
				.range(range + 2.0)
				.optional();
	}

	/** Unconscious: get up alone if «Стальной хребет» allows it, otherwise nothing at all. */
	private static Optional<Interaction> unconscious(Round round, ServerPlayer player, Body body) {
		if (body.canSelfRevive()) {
			int ticks = (int) Math.round(round.balance().downed().reviveDurationSeconds() * 20);
			String name = player.getName().getString();
			return Interaction.hold("self_revive", Component.translatable("hud.polnoch.hint.self_revive"),
							Component.translatable("hud.polnoch.action.self_revive"), ticks, holder -> round.revive(holder, holder))
					.progress((holder, fraction) -> body.setReviveProgress(holder, fraction, name))
					.cancel((holder, fraction) -> body.setReviveProgress(holder, 0.0, ""))
					.valid(holder -> body.downed())
					.optional();
		}

		return Interaction.instant("unconscious", Component.translatable("hud.polnoch.hint.unconscious"), clicker -> UseResult.CONSUME).optional();
	}
}
