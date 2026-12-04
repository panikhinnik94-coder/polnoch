package dev.polnoch.trial.script;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

import dev.polnoch.Polnoch;

/**
 * Event bus of one round. {@link #post} only queues; the round calls {@link #drain} at safe points (the end
 * of a tick, of a player action, of a command), so listeners never run in the middle of a change of the
 * objectives. Events posted by listeners are handled in the same drain, in order. A chain longer than
 * {@link #MAX_EVENTS_PER_DRAIN} is cut with a warning: that is a loop in the trial's triggers.
 */
public final class EventBus {
	public static final int MAX_EVENTS_PER_DRAIN = 1000;

	private final String owner;
	private final List<Consumer<TrialEvent>> listeners = new ArrayList<>();
	private final Deque<TrialEvent> queue = new ArrayDeque<>();
	private boolean draining;

	public EventBus(String owner) {
		this.owner = owner;
	}

	public void subscribe(Consumer<TrialEvent> listener) {
		this.listeners.add(listener);
	}

	public void post(TrialEvent event) {
		this.queue.addLast(event);
	}

	public boolean isEmpty() {
		return this.queue.isEmpty();
	}

	/** Handles every queued event, including the ones posted meanwhile. Does nothing if already draining. */
	public void drain() {
		if (this.draining) {
			return;
		}

		this.draining = true;
		int handled = 0;

		try {
			while (!this.queue.isEmpty()) {
				if (++handled > MAX_EVENTS_PER_DRAIN) {
					Polnoch.LOGGER.warn("{}: more than {} events in one chain, the rest is dropped (a loop in the trial's triggers?): next {}",
							this.owner, MAX_EVENTS_PER_DRAIN, this.queue.peekFirst());
					this.queue.clear();
					break;
				}

				TrialEvent event = this.queue.pollFirst();

				for (Consumer<TrialEvent> listener : List.copyOf(this.listeners)) {
					listener.accept(event);
				}
			}
		} finally {
			this.draining = false;
		}
	}
}
