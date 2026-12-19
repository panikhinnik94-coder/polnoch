package dev.polnoch.test;

import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;

/**
 * A callback on every tick of a GameTest at a constant cost (v0.6.3, Issue #24).
 *
 * <p>{@link GameTestHelper#onEachTick} schedules its callback once for every tick left until the timeout: a night
 * ({@code maxTicks} 2 000 000) put two million entries into the test's map of timed events, a scenario a few thousand,
 * and the framework walks the whole map every tick. In the profile of CI that walk took 80–93 % of the server thread
 * (the game itself a few percent): the nights ran for half an hour, and every tick of the game they measured ran with
 * caches the walk had just emptied.
 *
 * <p>Here the callback is the waiting condition of one sequence of the test: a sequence runs its condition every tick
 * until the condition stops throwing (the game's own tests wait so, {@code thenWaitUntil}), so the callback ends each
 * tick by throwing one ready-made «not yet». Only the end of the test is still a timed event.
 *
 * <p>What the callback throws fails the test as it did from {@code onEachTick}: the exception is thrown again on the next
 * tick by a timed event, and the framework reports it the same way. The end of the test ({@link
 * GameTestHelper#runBeforeTestEnd}) stops the callback, so a timeout keeps the message of {@code beforeEnd}.
 */
final class TestTicks {
	private TestTicks() {
	}

	/**
	 * Runs {@code tick} once every tick of the test from now on, until it throws or the test ends; {@code beforeEnd} runs
	 * before the test times out (it throws to name what the test was waiting for).
	 */
	static void run(GameTestHelper helper, Runnable tick, Runnable beforeEnd) {
		GameTestAssertException notYet = helper.assertionException("the test goes on (a callback a tick)");
		boolean[] ended = {false};

		helper.runBeforeTestEnd(() -> {
			ended[0] = true;
			beforeEnd.run();
		});
		helper.startSequence().thenWaitUntil(() -> {
			if (ended[0]) {
				return;
			}

			try {
				tick.run();
			} catch (RuntimeException e) {
				ended[0] = true;
				// Thrown from a timed event: the framework fails the test with it, as it did from onEachTick.
				helper.runAtTickTime(helper.getTick() + 1, () -> {
					throw e;
				});
				return;
			}

			throw notYet;
		});
	}
}
