package dev.polnoch.objective;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.player.PlayerRole;

/**
 * Get out: a player in play who reaches the exit zone has escaped and watches the rest. The task is
 * done when nobody still in play is left inside and at least one player escaped.
 */
final class EscapeTask extends TaskRuntime {
	private int escaped;

	EscapeTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return this.escaped;
	}

	@Override
	public int target() {
		return this.escaped + (isDone() ? 0 : this.round.playersInPlay().size());
	}

	@Override
	public boolean ownsObject(String objectId) {
		return false;
	}

	@Override
	protected void tick() {
		for (ServerPlayer player : this.round.playersInPlayIn(this.definition.zone().orElseThrow())) {
			this.round.setRole(player, PlayerRole.ESCAPED);
			this.round.creditTask(player.getUUID());
			this.escaped++;
			this.round.broadcast(Component.translatable("message.polnoch.trial.escaped", player.getName()));
		}

		if (this.escaped > 0 && this.round.playersInPlay().isEmpty()) {
			complete(null);
		}
	}
}
