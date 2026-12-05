package dev.polnoch.test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.gametest.framework.GameTestHelper;

/**
 * A GameTest that runs over many ticks: each step waits for its condition, then runs its action.
 * The test succeeds after the last step. If it times out, the message names the step it was waiting for.
 */
final class Scenario {
	private final GameTestHelper helper;
	private final List<Step> steps = new ArrayList<>();
	private Supplier<String> diagnostics = () -> "";
	private int index;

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

	void start() {
		this.helper.onEachTick(this::tick);
		this.helper.runBeforeTestEnd(() -> {
			if (this.index < this.steps.size()) {
				throw this.helper.assertionException("timed out waiting for step '" + this.steps.get(this.index).name() + "' " + this.diagnostics.get());
			}
		});
	}

	private void tick() {
		while (this.index < this.steps.size()) {
			Step step = this.steps.get(this.index);

			if (!step.condition().getAsBoolean()) {
				return;
			}

			step.action().run();
			this.index++;

			if (this.index == this.steps.size()) {
				this.helper.succeed();
				return;
			}

			// The next step waits at least one tick, so the round reacts to what this step did.
			return;
		}
	}

	private record Step(String name, BooleanSupplier condition, Runnable action) {
	}
}
