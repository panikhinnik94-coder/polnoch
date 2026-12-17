package dev.polnoch.objective;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import dev.polnoch.registry.PolnochItems;
import dev.polnoch.sound.Sfx;

/** Bring {@code count} key items to an object: a right click puts in everything the player carries. */
final class DeliverTask extends TaskRuntime {
	private int delivered;

	DeliverTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.delivered;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		Item item = BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
		Component name = new ItemStack(item).getHoverName();

		if (count(player.getInventory(), item) == 0) {
			return Component.translatable("hud.polnoch.hint.deliver.need", name, this.delivered, target());
		}

		return Component.translatable(holdTicks(player, object) > 0 ? "hud.polnoch.hint.deliver.hold" : "hud.polnoch.hint.deliver", name,
				this.delivered, target());
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		// Without the item there is nothing to hold: the click says what is missing.
		Item item = BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
		return count(player.getInventory(), item) == 0 ? 0 : super.holdTicks(player, object);
	}

	private static int count(Inventory inventory, Item item) {
		int total = 0;

		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		Item item = BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
		int taken = take(player.getInventory(), item, target() - this.delivered);

		if (taken == 0) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.deliver.need",
					new ItemStack(item).getHoverName(), this.delivered, target()));
			return UseResult.CONSUME;
		}

		this.delivered += taken;
		Sfx.play(this.round.level(), object.pos(), sound(item), SoundSource.BLOCKS);
		this.round.actionBar(player, Component.translatable("message.polnoch.trial.deliver.done", this.delivered, target()));

		if (this.delivered >= target()) {
			complete(player);
		}

		return UseResult.CONSUME;
	}

	/**
	 * What is heard as the thing goes in: a fuse or a sample case clicks home with a spark and the hum of the power; the
	 * hand wheel of the lift's winch (v0.6.1) clanks onto its shaft.
	 */
	private static SoundEvent sound(Item item) {
		return item == PolnochItems.HANDWHEEL ? Sfx.WINCH_MOUNT : Sfx.TASK_DELIVER;
	}

	/** Removes up to {@code max} items from the inventory; returns how many. */
	static int take(Inventory inventory, Item item, int max) {
		int taken = 0;

		for (int slot = 0; slot < inventory.getContainerSize() && taken < max; slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (!stack.isEmpty() && stack.is(item)) {
				int amount = Math.min(stack.getCount(), max - taken);
				stack.shrink(amount);
				taken += amount;

				if (stack.isEmpty()) {
					inventory.setItem(slot, ItemStack.EMPTY);
				}
			}
		}

		if (taken > 0) {
			inventory.setChanged();
		}

		return taken;
	}
}
