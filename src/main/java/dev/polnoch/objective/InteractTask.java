package dev.polnoch.objective;

import net.minecraft.server.level.ServerPlayer;

/** Use one object once: a switch, a valve. The block keeps its own reaction (a lever flips). */
final class InteractTask extends TaskRuntime {
	InteractTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? 1 : 0;
	}

	@Override
	public int target() {
		return 1;
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		complete(player);
		return UseResult.PASS;
	}

	@Override
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		return UseResult.PASS;
	}
}
