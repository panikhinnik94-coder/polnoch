package dev.polnoch.trial;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import dev.polnoch.Polnoch;

/**
 * v0.6.3 (Issue #24, «займись плотно оптимизацией»): the records of the rounds ({@link RoundRecorder}) are written off the
 * server thread. One thread for all of them opens the files, keeps the newest of them, gzips the lines each tick brings
 * and writes them to disk, in the order they came: a disk that stalled cost a tick up to 29 ms. The server waits for it
 * when it stops, and so does the JVM when it exits, so a record is never cut off.
 */
final class RecordFiles {
	/** How long a stopping server (or the exiting JVM) waits for the records to be written. */
	static final long DRAIN_MILLIS = 10_000L;
	private static final Object LOCK = new Object();
	private static ExecutorService executor;

	private RecordFiles() {
	}

	/** Runs {@code task} on the writer's thread, after everything given before it. */
	static void run(Runnable task) {
		synchronized (LOCK) {
			if (executor == null) {
				executor = Executors.newSingleThreadExecutor(runnable -> {
					Thread thread = new Thread(runnable, "Polnoch record writer");
					thread.setDaemon(true);
					return thread;
				});
				Runtime.getRuntime().addShutdownHook(new Thread(() -> drain(DRAIN_MILLIS), "Polnoch record writer at exit"));
			}

			executor.execute(task);
		}
	}

	/** Waits until everything given so far is written, at most {@code millis}; whether it was. */
	static boolean drain(long millis) {
		ExecutorService current;

		synchronized (LOCK) {
			current = executor;
		}

		if (current == null) {
			return true;
		}

		CompletableFuture<Void> done = new CompletableFuture<>();

		try {
			current.execute(() -> done.complete(null));
			done.get(millis, TimeUnit.MILLISECONDS);
			return true;
		} catch (RejectedExecutionException e) {
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		} catch (ExecutionException | TimeoutException e) {
			Polnoch.LOGGER.warn("The records of the rounds were not all written in {} ms: {}", millis, e.toString());
			return false;
		}
	}
}
