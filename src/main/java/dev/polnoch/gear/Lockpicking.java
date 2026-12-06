package dev.polnoch.gear;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;

import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.net.LockpickPayload;

/**
 * The lock pick's game of one player (stage 5): a lock has {@code gear.lockpick.pins} pins, lifted one after another. A
 * marker runs across the lock and back in {@code sweep_seconds}; a press (the attack button) lifts the pin when the
 * marker is inside the pin's zone ({@code zone} of the lock's width, «Ловкач» wider). A miss clicks and counts; after
 * {@code mistakes} misses the pick breaks. The zones come from the round's seed and the lock's place.
 *
 * <p>The client draws the marker by its own clock and says where it was when the button went down; the server checks
 * that place against the zone.
 */
public final class Lockpicking {
	private boolean active;
	private BlockPos lock = BlockPos.ZERO;
	private float[] centers = new float[0];
	private float width;
	private int pin;
	private int mistakes;
	private int maxMistakes;
	private int sweepTicks;

	/** What a press did. */
	public enum Result {
		/** A pin is up; more to go. */
		PIN,
		/** The last pin is up: the lock opens. */
		OPEN,
		/** Outside the zone: a click, one mistake more. */
		MISS,
		/** Too many mistakes: the pick broke. */
		BROKEN,
		/** No game is running. */
		NONE
	}

	public boolean active() {
		return this.active;
	}

	/** The lock being picked. */
	public BlockPos lock() {
		return this.lock;
	}

	public int pin() {
		return this.pin;
	}

	public int pins() {
		return this.centers.length;
	}

	public int mistakes() {
		return this.mistakes;
	}

	/** Where the zone of the current pin is, 0–1 across the lock. */
	public float center() {
		return this.active && this.pin < this.centers.length ? this.centers[this.pin] : 0.5F;
	}

	/** Width of a zone, 0–1. */
	public float width() {
		return this.width;
	}

	/** Starts picking the lock at {@code lock}; {@code zoneFactor} is the player's {@code lockpick_zone} stat. */
	public void start(BlockPos lock, long seed, BalanceDefinition.Lockpick rules, double zoneFactor) {
		RandomSource random = RandomSource.create(seed ^ lock.asLong() * 0x9E3779B97F4A7C15L);
		this.active = true;
		this.lock = lock.immutable();
		this.width = (float) Math.min(0.9, rules.zone() * zoneFactor);
		this.centers = new float[rules.pins()];
		float margin = this.width / 2 + 0.05F;

		for (int i = 0; i < this.centers.length; i++) {
			this.centers[i] = margin + random.nextFloat() * Math.max(0.0F, 1.0F - 2 * margin);
		}

		this.pin = 0;
		this.mistakes = 0;
		this.maxMistakes = rules.mistakes();
		this.sweepTicks = Math.max(4, (int) Math.round(rules.sweepSeconds() * 20));
	}

	/** A press with the marker at {@code position} (0–1). */
	public Result attempt(float position) {
		if (!this.active) {
			return Result.NONE;
		}

		if (Math.abs(position - center()) <= this.width / 2) {
			this.pin++;

			if (this.pin >= this.centers.length) {
				this.active = false;
				return Result.OPEN;
			}

			return Result.PIN;
		}

		if (++this.mistakes >= this.maxMistakes) {
			this.active = false;
			return Result.BROKEN;
		}

		return Result.MISS;
	}

	public void stop() {
		this.active = false;
	}

	/** What the client shows: the game, or that it ended and how ({@code result}). */
	public LockpickPayload payload(Result result) {
		return new LockpickPayload(this.active, this.pin, this.centers.length, center(), this.width, this.sweepTicks, this.mistakes, this.maxMistakes,
				result.ordinal());
	}
}
