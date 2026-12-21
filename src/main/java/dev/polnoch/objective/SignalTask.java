package dev.polnoch.objective;

import java.util.Optional;
import java.util.SplittableRandom;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 16, «Отливка»: «отлить ключ по сигналу в нужный момент» — the lever ({@code object}) pulled while its signal lamp
 * ({@code objects}) is lit. The lamp waits {@link #WAIT_MIN}–{@link #WAIT_MAX} ticks (the furnace roars
 * {@link #WARN_TICKS} before it lights: a warning one hears), lights for {@code seconds} and goes out, and the wait begins
 * again; the waits come from the round's seed. A pull while it is lit counts; {@code count} of them do the task. A pull
 * while it is out splashes metal: the one who pulled it is burnt ({@link #SPLASH_PERCENT} of their health), it is loud
 * (an alarm of {@link #SPLASH_NOISE} blocks), and the lamp waits again from the start.
 */
public final class SignalTask extends TaskRuntime {
	public static final int WAIT_MIN = 80;
	public static final int WAIT_MAX = 200;
	public static final int WARN_TICKS = 40;
	public static final double SPLASH_PERCENT = 20.0;
	public static final double SPLASH_NOISE = 20.0;

	private SplittableRandom random;
	private Phase phase = Phase.WAIT;
	private int phaseTicks;
	private int waitTicks;
	private int good;
	private int misses;

	SignalTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	/** What the lamp does now. */
	public enum Phase {
		WAIT,
		WARN,
		LIT
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.good;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	/** Whether the lamp is lit now: the moment to pull (for the bots and the tests). */
	public boolean lit() {
		return !isDone() && status() == Status.ACTIVE && this.phase == Phase.LIT;
	}

	public Phase phase() {
		return this.phase;
	}

	/** Pulls made while the lamp was out. */
	public int misses() {
		return this.misses;
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		return Component.translatable(this.phase == Phase.LIT ? "hud.polnoch.hint.signal.now" : "hud.polnoch.hint.signal.wait", title());
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		return 0;
	}

	@Override
	protected void onActivate() {
		this.random = SlotPicker.random(this.round.seed(), "signal:" + id());
		startWait();
	}

	private void startWait() {
		this.phase = Phase.WAIT;
		this.phaseTicks = 0;
		this.waitTicks = WAIT_MIN + this.random.nextInt(WAIT_MAX - WAIT_MIN + 1);
		lamps(false);
	}

	@Override
	protected void tick() {
		if (isDone() || status() != Status.ACTIVE) {
			return;
		}

		this.phaseTicks++;

		switch (this.phase) {
			case WAIT -> {
				if (this.phaseTicks >= this.waitTicks - WARN_TICKS) {
					this.phase = Phase.WARN;
					this.phaseTicks = 0;
					this.round.object(this.definition.objects().getFirst())
							.ifPresent(lamp -> Sfx.play(this.round.level(), lamp.pos(), Sfx.FOUNDRY_ROAR, SoundSource.BLOCKS));
				}
			}
			case WARN -> {
				if (this.phaseTicks >= WARN_TICKS) {
					this.phase = Phase.LIT;
					this.phaseTicks = 0;
					lamps(true);
					this.round.object(this.definition.objects().getFirst())
							.ifPresent(lamp -> Sfx.play(this.round.level(), lamp.pos(), Sfx.FOUNDRY_SIGNAL, SoundSource.BLOCKS));
				}
			}
			case LIT -> {
				if (this.phaseTicks >= (int) Math.round(this.definition.seconds() * 20)) {
					startWait();
				}
			}
		}
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		ServerLevel level = this.round.level();

		if (this.phase == Phase.LIT) {
			this.good++;
			pull(object.pos(), true);
			Sfx.play(level, object.pos(), Sfx.FOUNDRY_POUR, SoundSource.BLOCKS);
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.signal.good", this.good, target()));

			if (this.good >= target()) {
				lamps(false);
				complete(player);
			} else {
				startWait();
			}

			return UseResult.CONSUME;
		}

		this.misses++;
		pull(object.pos(), false);
		Sfx.play(level, object.pos(), Sfx.FOUNDRY_SPLASH, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.ALARM, Optional.of(player.getUUID()));
		this.round.hurt(player, SPLASH_PERCENT);
		this.round.actionBar(player, Component.translatable("message.polnoch.trial.signal.miss").withStyle(ChatFormatting.RED));
		startWait();
		return UseResult.CONSUME;
	}

	@Override
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		return UseResult.CONSUME;
	}

	/** The lever shows the pull: down after a good one, back up after a splash. */
	private void pull(BlockPos lever, boolean down) {
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(lever);

		if (state.hasProperty(BlockStateProperties.POWERED)) {
			level.setBlock(lever, state.setValue(BlockStateProperties.POWERED, down), Block.UPDATE_CLIENTS);
		}
	}

	private void lamps(boolean lit) {
		ServerLevel level = this.round.level();

		for (String name : this.definition.objects()) {
			this.round.object(name).ifPresent(lamp -> {
				BlockState state = level.getBlockState(lamp.pos());

				if (state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT) != lit) {
					level.setBlock(lamp.pos(), state.setValue(BlockStateProperties.LIT, lit), Block.UPDATE_CLIENTS);
				}
			});
		}
	}

	@Override
	protected void onComplete() {
		if (this.random != null) {
			lamps(false);
		}
	}
}
