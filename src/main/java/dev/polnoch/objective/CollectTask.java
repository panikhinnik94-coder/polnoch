package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Items appear at {@code count} slots of a slot group, chosen by the round seed. A player picks one up
 * with a right click and gets the key item; the task is done when all of them are picked up.
 */
final class CollectTask extends TaskRuntime {
	static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

	private final List<String> pickups = new ArrayList<>();
	private int collected;

	CollectTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.collected;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return objectId.startsWith(id() + "#");
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		Item item = BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
		return Component.translatable(holdTicks(player, object) > 0 ? "hud.polnoch.hint.pick_up.hold" : "hud.polnoch.hint.pick_up",
				new ItemStack(item).getHoverName());
	}

	/** World positions of the items still lying at their slots. */
	List<BlockPos> pickupPositions() {
		return this.pickups.stream().map(this.round::object).flatMap(Optional::stream).map(RoundObject::pos).toList();
	}

	@Override
	protected void onActivate() {
		List<BlockPos> slots = this.round.map().slots().getOrDefault(this.definition.slots().orElseThrow(), List.of());
		List<BlockPos> chosen = SlotPicker.pick(slots, this.definition.count(), this.round.seed(), "collect:" + id());

		for (int i = 0; i < chosen.size(); i++) {
			BlockPos pos = this.round.toWorld(chosen.get(i));
			this.round.level().setBlock(pos, this.definition.pickupBlock(), FLAGS);
			String objectId = id() + "#" + (i + 1);
			this.round.addObject(objectId, pos, Optional.empty());
			this.pickups.add(objectId);
		}
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		if (!this.pickups.remove(object.id())) {
			return UseResult.CONSUME;
		}

		this.round.level().setBlock(object.pos(), Blocks.AIR.defaultBlockState(), FLAGS);
		this.round.removeObject(object.id());
		this.collected++;

		Item item = BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
		ItemStack stack = new ItemStack(item);
		Component name = stack.getHoverName();

		if (!player.getInventory().add(stack.copy())) {
			ItemEntity drop = new ItemEntity(this.round.level(), player.getX(), player.getY(), player.getZ(), stack.copy());
			drop.setUnlimitedLifetime();
			this.round.level().addFreshEntity(drop);
		}

		this.round.level().playSound(null, object.pos(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5F, 1.2F);
		this.round.actionBar(player, Component.translatable("message.polnoch.trial.collect.picked", name, this.collected, target()));

		if (this.collected >= target()) {
			complete(player);
		}

		return UseResult.CONSUME;
	}

	@Override
	protected void onComplete() {
		// Forced completion: items still lying around are taken away.
		for (String objectId : List.copyOf(this.pickups)) {
			this.round.object(objectId).ifPresent(object -> this.round.level().setBlock(object.pos(), Blocks.AIR.defaultBlockState(), FLAGS));
			this.round.removeObject(objectId);
		}

		this.pickups.clear();
	}
}
