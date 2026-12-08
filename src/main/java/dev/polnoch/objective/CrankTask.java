package dev.polnoch.objective;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.NoiseKind;

/**
 * A winch turned together (stage 15, the lift of «Корпус «Белый»): players on their feet hold the use button on the
 * task's object and the drum turns — but only while every player on their feet is inside the zone (the cabin: nobody is
 * left behind). {@code players} turning it do the work in {@code seconds}; fewer take longer, in proportion — alone,
 * twice as long when two are asked for. More than {@code players} do not turn it faster. It groans and its chains rattle:
 * a noise ({@code noise_radius.winch}) every half second it turns.
 */
public final class CrankTask extends TaskRuntime {
	/** A noise every this many ticks of turning. */
	static final int NOISE_EVERY = 10;
	/** «Wait for everybody» is said at most this often. */
	static final int WAIT_MESSAGE_EVERY = 40;

	private final Set<UUID> turning = new LinkedHashSet<>();
	private double done;
	private int turnedTicks;
	private int lastWaitMessage = Integer.MIN_VALUE / 2;

	CrankTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? 100 : (int) Math.floor(this.done * 100);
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

	/** The share turned, 0–1. */
	public double share() {
		return isDone() ? 1.0 : this.done;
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
		if (this.turning.isEmpty() || isDone()) {
			this.turning.clear();
			return;
		}

		List<ServerPlayer> able = this.round.playersAble();
		AABB cabin = this.round.zoneBox(this.definition.zone().orElseThrow());
		List<ServerPlayer> turners = able.stream().filter(player -> this.turning.contains(player.getUUID())).toList();
		this.turning.clear();

		if (turners.isEmpty()) {
			return;
		}

		long inside = able.stream().filter(player -> cabin.contains(player.position().add(0.0, 0.1, 0.0))).count();

		if (inside < able.size()) {
			if (this.round.playTicks() - this.lastWaitMessage >= WAIT_MESSAGE_EVERY) {
				this.lastWaitMessage = this.round.playTicks();

				for (ServerPlayer player : turners) {
					this.round.actionBar(player, Component.translatable("message.polnoch.trial.crank.wait", inside, able.size()));
				}
			}

			return;
		}

		int needed = this.definition.playersNeeded();
		int crankers = Math.min(turners.size(), needed);
		this.done = Math.min(1.0, this.done + crankers / (needed * this.definition.seconds() * 20.0));
		this.turnedTicks++;

		if (this.turnedTicks % NOISE_EVERY == 0) {
			this.round.object(this.definition.object().orElseThrow()).ifPresent(object -> {
				this.round.level().playSound(null, object.pos(), SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.9F, 0.5F);
				this.round.level().playSound(null, object.pos(), SoundEvents.CHAIN_STEP, SoundSource.BLOCKS, 1.0F, 0.6F);
				this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.WINCH, java.util.Optional.of(turners.getFirst().getUUID()));
			});

			if (crankers < needed) {
				for (ServerPlayer player : turners) {
					this.round.actionBar(player, Component.translatable("message.polnoch.trial.crank.alone", progress()));
				}
			}
		}

		if (this.done >= 1.0) {
			complete(turners.getFirst());
		}
	}
}
