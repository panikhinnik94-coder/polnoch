package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.prop.WinchBlock;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * A winch turned by hand (stage 15; made anew in v0.6.1, Issue #20). Players on their feet hold the use button on the
 * task's object; {@code players} of them do the work in {@code seconds}, fewer take longer in proportion — alone, twice
 * as long when two are asked for — and more do not make it faster. It groans and its chains rattle: a noise
 * ({@code noise_radius.winch}) every half second it turns.
 *
 * <p>The winch of a lift (v0.6.1: its zone is a lift's cabin, {@link RoundContext#handLift}) is the lift's own machine,
 * in its machine room: the first turn shuts the doors of the cabin and sets it off with whoever is inside, and the cabin
 * goes as far as the winch is turned — the dials follow it, and the task is done when it is down. Those who turn it stay
 * behind and come down another way. A cabin with people in it is heavier than its counterweight: once nobody has turned
 * the winch for {@value #CREEP_AFTER} ticks it creeps on by itself, {@value #CREEP_SLOWER} times slower than one player
 * turning (nobody is shut in a cabin halfway for good). While the cabin moves the machine turns ({@link WinchBlock}
 * {@code turning}: the wheel, the drum and the cable).
 *
 * <p>A winch that is no lift's (a task of another trial) keeps the rule of stage 15: it turns only while every player on
 * their feet is inside its zone, and the task is done when it is turned.
 */
public final class CrankTask extends TaskRuntime {
	/** A noise every this many ticks of turning. */
	static final int NOISE_EVERY = 10;
	/** «Wait for everybody» and «the doors are held» are said at most this often. */
	static final int WAIT_MESSAGE_EVERY = 40;
	/** v0.6.1: a cabin with people in it creeps on by itself after this many ticks with nobody at the winch… */
	static final int CREEP_AFTER = 200;
	/** …this many times slower than one player turning alone. */
	static final int CREEP_SLOWER = 3;

	private final Set<UUID> turning = new LinkedHashSet<>();
	/** How far a winch that is no lift's is turned, 0–1. */
	private double done;
	private int turnedTicks;
	private int idleTicks;
	private boolean creeping;
	/** Whether the machine's blocks show it turning. */
	private boolean spinning;
	private int lastWaitMessage = Integer.MIN_VALUE / 2;

	CrankTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		if (isDone()) {
			return 100;
		}

		return (int) Math.floor(lift().map(HandLift::progress).orElse(this.done) * 100);
	}

	@Override
	public int target() {
		return 100;
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	@Override
	public boolean cooperative() {
		return true;
	}

	/** The share turned, 0–1 (for a lift's winch: how far its cabin has gone). */
	public double share() {
		return isDone() ? 1.0 : lift().map(HandLift::progress).orElse(this.done);
	}

	/** Whether this winch moves a lift (v0.6.1). */
	public boolean movesLift() {
		return lift().isPresent();
	}

	/** The lift this winch moves: the lift of its zone. */
	private Optional<HandLift> lift() {
		return this.definition.zone().flatMap(this.round::handLift);
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		return Component.translatable("hud.polnoch.hint.crank", title());
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		return 0;
	}

	/** A player held the button on the winch this tick (their hold goes on until the winch is turned). */
	public void turn(ServerPlayer player) {
		if (!isDone() && status() == Status.ACTIVE) {
			this.turning.add(player.getUUID());
		}
	}

	@Override
	protected void tick() {
		if (isDone()) {
			this.turning.clear();
			return;
		}

		List<ServerPlayer> able = this.round.playersAble();
		List<ServerPlayer> turners = able.stream().filter(player -> this.turning.contains(player.getUUID())).toList();
		this.turning.clear();
		Optional<HandLift> lift = lift();

		if (lift.isPresent()) {
			tickLift(lift.get(), turners);
		} else {
			tickAlone(able, turners);
		}
	}

	/** v0.6.1: the winch of a lift moves its cabin. */
	private void tickLift(HandLift lift, List<ServerPlayer> turners) {
		if (lift.phase() == HandLift.Phase.WAITING && !turners.isEmpty()) {
			// The first turn: the doors shut and the cabin sets off with whoever is in it.
			lift.setOff();
		}

		HandLift.Phase phase = lift.phase();
		int needed = this.definition.playersNeeded();
		double alone = 1.0 / (needed * this.definition.seconds() * 20.0);
		double step = 0.0;

		if (phase == HandLift.Phase.MOVING) {
			if (!turners.isEmpty()) {
				step = Math.min(turners.size(), needed) * alone;
				this.idleTicks = 0;
				this.creeping = false;
			} else if (++this.idleTicks >= CREEP_AFTER && !lift.riders().isEmpty()) {
				step = alone / CREEP_SLOWER;

				if (!this.creeping) {
					this.creeping = true;

					for (ServerPlayer rider : lift.riders()) {
						this.round.actionBar(rider, Component.translatable("message.polnoch.trial.crank.creep").withStyle(ChatFormatting.GRAY));
					}
				}
			}

			lift.move(step);
		} else if (phase == HandLift.Phase.CLOSING && !turners.isEmpty()) {
			if (this.round.playTicks() - this.lastWaitMessage >= WAIT_MESSAGE_EVERY) {
				this.lastWaitMessage = this.round.playTicks();

				for (ServerPlayer player : turners) {
					this.round.actionBar(player, Component.translatable("message.polnoch.trial.crank.doors").withStyle(ChatFormatting.YELLOW));
				}
			}
		}

		spin(step > 0.0);

		if (!turners.isEmpty() && step > 0.0) {
			turned(turners, Math.min(turners.size(), needed) < needed);
		}

		if (lift.phase() == HandLift.Phase.ARRIVED) {
			complete(turners.isEmpty() ? null : turners.getFirst());
		}
	}

	/** Stage 15: a winch that is no lift's turns while everybody on their feet is in its zone. */
	private void tickAlone(List<ServerPlayer> able, List<ServerPlayer> turners) {
		if (turners.isEmpty()) {
			spin(false);
			return;
		}

		AABB zone = this.round.zoneBox(this.definition.zone().orElseThrow());
		long inside = able.stream().filter(player -> zone.contains(player.position().add(0.0, 0.1, 0.0))).count();

		if (inside < able.size()) {
			if (this.round.playTicks() - this.lastWaitMessage >= WAIT_MESSAGE_EVERY) {
				this.lastWaitMessage = this.round.playTicks();

				for (ServerPlayer player : turners) {
					this.round.actionBar(player, Component.translatable("message.polnoch.trial.crank.wait", inside, able.size()));
				}
			}

			spin(false);
			return;
		}

		int needed = this.definition.playersNeeded();
		int crankers = Math.min(turners.size(), needed);
		this.done = Math.min(1.0, this.done + crankers / (needed * this.definition.seconds() * 20.0));
		spin(true);
		turned(turners, crankers < needed);

		if (this.done >= 1.0) {
			complete(turners.getFirst());
		}
	}

	/** A tick of turning: the groan and the noise every half second, and a word to whoever turns it alone. */
	private void turned(List<ServerPlayer> turners, boolean fewer) {
		this.turnedTicks++;

		if (this.turnedTicks % NOISE_EVERY != 0) {
			return;
		}

		this.round.object(this.definition.object().orElseThrow()).ifPresent(object -> {
			Sfx.play(this.round.level(), object.pos(), Sfx.CRANK_TURN, SoundSource.BLOCKS);
			this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.WINCH, Optional.of(turners.getFirst().getUUID()));
		});

		if (fewer) {
			for (ServerPlayer player : turners) {
				this.round.actionBar(player, Component.translatable("message.polnoch.trial.crank.alone", progress()));
			}
		}
	}

	@Override
	protected void onComplete() {
		// A forced completion (a command, a test) still takes the cabin down.
		lift().ifPresent(HandLift::finish);
		spin(false);
	}

	/** The machine of the winch turns (or stands): its blocks at the object and next to it. */
	private void spin(boolean on) {
		if (on == this.spinning) {
			return;
		}

		this.spinning = on;
		this.round.object(this.definition.object().orElseThrow()).ifPresent(object -> {
			ServerLevel level = this.round.level();

			for (BlockPos pos : machine(object.pos())) {
				BlockState state = level.getBlockState(pos);

				if (state.getBlock() instanceof WinchBlock && state.getValue(WinchBlock.TURNING) != on) {
					level.setBlock(pos, state.setValue(WinchBlock.TURNING, on), Block.UPDATE_CLIENTS);
				}
			}
		});
	}

	/** The blocks a winch may be made of: its object and the four next to it. */
	private static List<BlockPos> machine(BlockPos object) {
		List<BlockPos> blocks = new ArrayList<>();
		blocks.add(object);

		for (Direction side : Direction.Plane.HORIZONTAL) {
			blocks.add(object.relative(side));
		}

		return blocks;
	}
}
