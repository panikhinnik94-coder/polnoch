package dev.polnoch.objective;

import java.util.List;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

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
		List<ServerPlayer> inside = this.round.playersInPlayIn(this.definition.zone().orElseThrow());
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
