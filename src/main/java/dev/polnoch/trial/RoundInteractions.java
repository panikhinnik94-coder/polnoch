package dev.polnoch.trial;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.body.Body;
import dev.polnoch.door.Doors;
import dev.polnoch.institute.PosterBlock;
import dev.polnoch.institute.Readings;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.interaction.InteractionProvider;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.objective.CraneTask;
import dev.polnoch.objective.CrankTask;
import dev.polnoch.objective.ObjectiveTracker;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.Stat;

/**
 * What a player can do in a playing round: use its objects (a click or a hold, as the task says), help an unconscious
 * teammate up (hold on them), get into a hiding spot and out of it (stage 3), cut a tripwire (stage 6), push a breaker up
 * or pull it down, turn the lift's winch together, push a gurney (stage 15), deal with the traps of stage 7 (open a bear
 * trap on a teammate — on the trap or on them; v0.5.1: work one's own open alone, and spring an armed one by hand with
 * the hands key), knock the fuse out of a camera panel, read a poster or a note on a wall (v0.6.1), or, unconscious, get
 * up alone with «Стальной хребет». An unconscious player can do nothing else, and a player shut in a locker can only get
 * out: every click of theirs ends here.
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
			// Stage 7: a trap or a camera panel first — their places are objects of the map too.
			case InteractionTarget.OfBlock block -> round.traps().interaction(player, block.pos())
					.or(() -> round.cameras().interaction(player, block.pos()))
					.or(() -> round.foundry().interaction(player, block.pos()))
					.or(() -> round.archive().interaction(player, block.pos()))
					.or(() -> round.objectAt(block.pos()).flatMap(object -> object(round, player, object)))
					.or(() -> round.props().interaction(player, block.pos()))
					.or(() -> round.senses().enter(player, block.pos()))
					.or(() -> read(round, player, block.pos()))
					.or(() -> noMenu(player, block.pos()));
			case InteractionTarget.OfEntity entity -> entity.entity(player.level())
					.flatMap(other -> revive(round, player, other).or(() -> round.traps().interaction(player, other)));
			case InteractionTarget.Nothing nothing -> Optional.empty();
		};
	}

	/**
	 * v0.5.1: the hands key (E) of a player in play and on their feet — an armed bear trap the player looks at is sprung
	 * by hand ({@code Traps.hands}). Nothing else is done by hand yet.
	 */
	@Override
	public Optional<Interaction> findHands(ServerPlayer player, InteractionTarget target) {
		if (!(target instanceof InteractionTarget.OfBlock block)) {
			return Optional.empty();
		}

		Optional<Round> found = TrialManager.get(player.level().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()));

		if (found.isEmpty() || found.get().state() != RoundState.PLAYING || !found.get().onFeet(player.getUUID())
				|| found.get().instance().map(instance -> instance.level() != player.level()).orElse(true)) {
			return Optional.empty();
		}

		Round round = found.get();

		if (round.participant(player.getUUID()).map(participant -> participant.concealment().hiding().enclosed()).orElse(false)) {
			return Optional.empty();
		}

		return round.traps().hands(player, block.pos());
	}

	/** An object of the round: what its task says, or a plain click for an object no task uses. */
	private static Optional<Interaction> object(Round round, ServerPlayer player, RoundObject object) {
		Optional<Interaction> breaker = round.power().interaction(player, object);

		if (breaker.isPresent()) {
			return breaker;
		}

		Optional<CrankTask> crank = round.objectives().crank(object.id());

		if (crank.isPresent()) {
			return crank(round, player, object, crank.get());
		}

		Optional<CraneTask> crane = round.objectives().crane(object.id());

		if (crane.isPresent() && crane.get().hooked()) {
			return crane(round, player, object, crane.get());
		}

		Optional<ObjectiveTracker.ObjectUse> use = round.objectives().describe(player, object);
		String key = "object:" + object.id();

		if (use.isEmpty() && Doors.isDoor(player.level(), object.pos())) {
			// A door that no task needs: the doors' own interactions (open, push, slam) take it.
			return Optional.empty();
		}

		if (use.isEmpty() && object.id().startsWith(Traps.PLACE_PREFIX)) {
			// v0.6.4: the place of a trap the round may set — a gurney a tray may lie on, a locker a doll may sit in — is that
			// block still, whether the trap is there or not: pushed, hidden in, as any other.
			return Optional.empty();
		}

		if (use.isEmpty()) {
			// No task needs it: a scripted object (object_used) or scenery that the map marked. A click, as at stage 1.
			Component hint = object.label().map(label -> (Component) Component.translatable("hud.polnoch.hint.click", Component.translatable(label)))
					.orElse(Component.empty());
			// The block keeps its own reaction (a button goes down); a held button does not repeat the click. A block with a
			// menu of the game keeps it shut: a note on a lectern is read through the script, not opened.
			return Interaction.instant(key, hint, clicker -> {
				UseResult result = round.onUseBlock(clicker, object.pos());
				return result != UseResult.IGNORED ? result : opensMenu(clicker.level(), object.pos()) ? UseResult.CONSUME : UseResult.PASS;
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

	/**
	 * A winch (stage 15; v0.6.1 — the lift's, in its machine room): held as long as it takes. Every tick of the hold turns
	 * it (the task counts who turns and moves the cabin of its lift); the hold ends when the task is done, whoever held
	 * longer. The ring fills in the time one player alone would take.
	 */
	private static Optional<Interaction> crank(Round round, ServerPlayer player, RoundObject object, CrankTask crank) {
		int ticks = (int) Math.ceil(crank.definition().playersNeeded() * crank.definition().seconds() * 20) + 20;
		return Interaction.hold("crank:" + object.id(), crank.hint(player, object), Component.translatable("hud.polnoch.action.crank"), ticks,
						holder -> {
						})
				.progress((holder, fraction) -> crank.turn(holder))
				.finishWhen(holder -> crank.isDone())
				.valid(holder -> round.objectAt(object.pos()).isPresent())
				.optional();
	}

	/**
	 * Stage 16: the console of the crane, with a load on its hook — held as long as the load travels. Every tick of the
	 * hold drives the crane (the task moves the load); the hold ends when the load is set down in its place.
	 */
	private static Optional<Interaction> crane(Round round, ServerPlayer player, RoundObject object, CraneTask crane) {
		int ticks = (int) Math.ceil(crane.definition().seconds() * 20 * CraneTask.UNGUIDED_SLOWER) + 40;
		return Interaction.hold("crane:" + object.id(), crane.hint(player, object), Component.translatable("hud.polnoch.action.crane.drive"), ticks,
						holder -> {
						})
				.progress((holder, fraction) -> crane.drive(holder))
				.finishWhen(holder -> !crane.hooked())
				.valid(holder -> round.objectAt(object.pos()).isPresent())
				.optional();
	}

	/**
	 * v0.6.1 (Issue #20: «все таблички и прочее должно иметь смысл»): a poster of the Institute or a note on a wall that is
	 * no object of the round is read with a click — its whole text in the chat ({@link Readings}): a rule of the hospital
	 * that is a rule of the game, an instruction, a word the subjects before left. A plan of evacuation that is an object
	 * says where one is through the script instead (the objects come first).
	 */
	private static Optional<Interaction> read(Round round, ServerPlayer player, BlockPos pos) {
		BlockState state = player.level().getBlockState(pos);

		if (state.getBlock() instanceof PosterBlock) {
			// A poster that is an object has it in its bottom left block: any part of it is that object.
			BlockPos corner = PosterBlock.corner(state, pos);
			Optional<RoundObject> object = corner.equals(pos) ? Optional.empty() : round.objectAt(corner);

			if (object.isPresent()) {
				return object(round, player, object.get());
			}
		}

		Optional<String> text = Readings.of(state);

		if (text.isEmpty()) {
			return Optional.empty();
		}

		return Interaction.instant("read:" + pos.asLong(), Component.translatable("hud.polnoch.hint.read_wall"), reader -> {
			round.read(reader, Component.translatable(text.get()));
			return UseResult.CONSUME;
		}).optional();
	}

	/**
	 * A block of the game that would open its menu (a lectern's book, a grindstone, a barrel) and that nothing of the
	 * round uses: in a round the click does nothing (stage 15: the lift's winch was a grindstone).
	 */
	private static Optional<Interaction> noMenu(ServerPlayer player, BlockPos pos) {
		if (!opensMenu(player.level(), pos)) {
			return Optional.empty();
		}

		return Interaction.instant("menu:" + pos.asLong(), Component.empty(), clicker -> UseResult.CONSUME).optional();
	}

	static boolean opensMenu(Level level, BlockPos pos) {
		return level.getBlockState(pos).getMenuProvider(level, pos) != null;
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
