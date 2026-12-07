package dev.polnoch.trial.script;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.world.phys.Vec3;

/**
 * Something that happened in a round. Posted on the round's {@link EventBus}; objectives, triggers, the director, the
 * record of the round and tests listen to it.
 *
 * @param kind   what happened
 * @param id     which stage, task, zone, timer... (see {@link EventKind})
 * @param player the player involved, if any
 * @param pos    where it happened, if that is known (stage 22: the record of the round keeps it)
 * @param enemy  the entity id of the enemy involved, or -1
 */
public record TrialEvent(EventKind kind, String id, Optional<UUID> player, Optional<Vec3> pos, int enemy) {
	public TrialEvent(EventKind kind, String id, Optional<UUID> player) {
		this(kind, id, player, Optional.empty(), -1);
	}

	public static TrialEvent of(EventKind kind, String id) {
		return new TrialEvent(kind, id, Optional.empty());
	}

	public static TrialEvent of(EventKind kind, String id, UUID player) {
		return new TrialEvent(kind, id, Optional.of(player));
	}

	/** An event at a place, with nobody in particular. */
	public static TrialEvent at(EventKind kind, String id, Vec3 pos) {
		return new TrialEvent(kind, id, Optional.empty(), Optional.of(pos), -1);
	}

	/** An event of a player at a place. */
	public static TrialEvent at(EventKind kind, String id, UUID player, Vec3 pos) {
		return new TrialEvent(kind, id, Optional.of(player), Optional.of(pos), -1);
	}

	/** The same event, done by the enemy with this entity id. */
	public TrialEvent by(int enemyId) {
		return new TrialEvent(this.kind, this.id, this.player, this.pos, enemyId);
	}

	@Override
	public String toString() {
		return this.kind.id() + ":" + this.id + this.player.map(uuid -> " (" + uuid + ")").orElse("");
	}
}
