package dev.polnoch.test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.gametest.framework.GameTestHelper;

import dev.polnoch.Polnoch;

/**
 * A GameTest that runs over many ticks: each step waits for its condition, then runs its action.
 * The test succeeds after the last step. If it times out, the message names the step it was waiting for.
 *
 * <p>At most one step runs per tick, and nothing runs after a failed step: a step that ran again after a failure would
 * replace the real error with a confusing one. The ticks come from {@link TestTicks} (v0.6.3: the framework's own
 * {@link GameTestHelper#onEachTick} schedules a callback for every tick until the timeout and walks them all every tick).
 */
final class Scenario {
	private final GameTestHelper helper;
	private final List<Step> steps = new ArrayList<>();
	private Supplier<String> diagnostics = () -> "";
	private Runnable cleanup = () -> {
	};
	private Runnable everyTick = () -> {
	};
	private boolean cleanedUp;
	private int index;
	private long lastTick = -1;
	private boolean failed;

	Scenario(GameTestHelper helper) {
		this.helper = helper;
	}

	Scenario then(String name, BooleanSupplier condition, Runnable action) {
		this.steps.add(new Step(name, condition, action));
		return this;
	}

	/** Extra state for the timeout message (the round state, for example). */
	Scenario diagnostics(Supplier<String> diagnostics) {
		this.diagnostics = diagnostics;
		return this;
	}

	/**
	 * Runs once every tick before the step (holding a button, moving a test player): the per-tick work of the test goes
	 * here rather than into a callback of its own.
	 */
	Scenario everyTick(Runnable action) {
		this.everyTick = action;
		return this;
	}

	/** Runs once when the scenario ends: after the last step, after a failed step or at the timeout. */
	Scenario cleanup(Runnable cleanup) {
		this.cleanup = cleanup;
		return this;
	}

	void start() {
		TestTicks.run(this.helper, this::tick, () -> {
			cleanUp();

			if (!this.failed && this.index < this.steps.size()) {
				throw this.helper.assertionException("timed out waiting for step '" + this.steps.get(this.index).name() + "' " + this.diagnostics.get());
			}
		});
	}

	private void tick() {
		long tick = this.helper.getTick();

		if (this.failed || tick == this.lastTick || this.index >= this.steps.size()) {
			return;
		}

		this.lastTick = tick;
		Step step = this.steps.get(this.index);

		try {
			this.everyTick.run();

			if (!step.condition().getAsBoolean()) {
				return;
			}

			step.action().run();
		} catch (RuntimeException | Error e) {
			this.failed = true;
			Polnoch.LOGGER.info("Scenario step '{}' failed on tick {}: {} | {}", step.name(), tick, e.getMessage(), this.diagnostics.get());
			cleanUp();
			throw e;
		}

		// The next step waits at least one tick, so the round reacts to what this step did.
		this.index++;

		if (this.index == this.steps.size()) {
			cleanUp();
			this.helper.succeed();
		}
	}

	private void cleanUp() {
		if (!this.cleanedUp) {
			this.cleanedUp = true;
			this.cleanup.run();
		}
	}

	private record Step(String name, BooleanSupplier condition, Runnable action) {
	}
}
