package dev.polnoch.objective;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

/**
 * Stay in a zone: time runs while enough players in play are inside it and stops (without resetting)
 * when they leave.
 */
final class HoldZoneTask extends TaskRuntime {
	private int heldTicks;

	HoldZoneTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	private int targetTicks() {
		return Math.max(1, (int) Math.round(this.definition.seconds() * 20));
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.heldTicks / 20;
	}

	@Override
	public int target() {
		return (int) Math.ceil(this.definition.seconds());
	}

	@Override
	public boolean ownsObject(String objectId) {
		return false;
	}

	@Override
	protected void tick() {
		AABB zone = this.round.zoneBox(this.definition.zone().orElseThrow());
		// Only players on their feet hold the zone; an unconscious one does not count.
		List<ServerPlayer> inside = this.round.playersAble().stream().filter(player -> zone.contains(player.position())).toList();
		int needed = playersNeeded();

		if (inside.size() >= needed) {
			this.heldTicks++;
		}

		if (!inside.isEmpty() && this.round.playTicks() % 10 == 0) {
			Component status = inside.size() >= needed
					? Component.translatable("message.polnoch.trial.hold.progress", this.heldTicks / 20, target())
					: Component.translatable("message.polnoch.trial.hold.need_more", inside.size(), needed);

			for (ServerPlayer player : inside) {
				this.round.actionBar(player, status);
			}
		}

		if (this.heldTicks >= targetTicks()) {
			complete(inside.isEmpty() ? null : inside.getFirst());
		}
	}
}
