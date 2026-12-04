package dev.polnoch.trial.script;

import java.util.Optional;
import java.util.UUID;

/**
 * Something that happened in a round. Posted on the round's {@link EventBus}; objectives, triggers,
 * the director and tests listen to it.
 *
 * @param kind   what happened
 * @param id     which stage, task, zone, timer... (see {@link EventKind})
 * @param player the player involved, if any
 */
public record TrialEvent(EventKind kind, String id, Optional<UUID> player) {
	public static TrialEvent of(EventKind kind, String id) {
		return new TrialEvent(kind, id, Optional.empty());
	}

	public static TrialEvent of(EventKind kind, String id, UUID player) {
		return new TrialEvent(kind, id, Optional.of(player));
	}

	@Override
	public String toString() {
		return this.kind.id() + ":" + this.id + this.player.map(uuid -> " (" + uuid + ")").orElse("");
	}
}
