package dev.polnoch.gear;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import dev.polnoch.data.ContentManager;

/**
 * The round inventory (stage 5): inside a round the ordinary inventory is closed, and the hotbar is laid out as
 * <ul>
 *     <li>slot 1 ({@link #HAND}) — the empty hand («руки»), where a round starts;</li>
 *     <li>slots 2–4 ({@link #FIRST_CONSUMABLE}…) — consumables, one kind per slot, up to the kind's {@code stack}; «Запасливый»
 *     opens slot 5;</li>
 *     <li>slots 6–9 ({@link #FIRST_KEY}–{@link #LAST_KEY}) — key items of the trial (fuses, key cards); more go to the hidden
 *     rows of the inventory.</li>
 * </ul>
 * The round puts every player's inventory in this order every tick ({@link #arrange}): what a player picks up, is given
 * or moves lands in its place; consumables that do not fit fall to the floor (and are picked up again when there is
 * room). Numbers in this class are hotbar indices (0–8).
 */
public final class Kit {
	/** The empty hand. */
	public static final int HAND = 0;
	/** The first consumable slot. */
	public static final int FIRST_CONSUMABLE = 1;
	/** Consumable slots never go past this one (four with «Запасливый»). */
	public static final int LAST_CONSUMABLE = 4;
	/** Key items. */
	public static final int FIRST_KEY = 5;
	public static final int LAST_KEY = 8;
	/** The hidden rows of the inventory: key items that do not fit the hotbar. */
	private static final int FIRST_HIDDEN = 9;
	private static final int LAST_HIDDEN = 35;

	private Kit() {
	}

	/** The consumable an item is, if it is one. */
	public static Optional<ConsumableDefinition> consumable(Item item) {
		return ContentManager.CONSUMABLE.get(BuiltInRegistries.ITEM.getKey(item));
	}

	public static boolean isConsumable(ItemStack stack) {
		return !stack.isEmpty() && consumable(stack.getItem()).isPresent();
	}

	/** How many of the item one consumable slot holds. */
	public static int perSlot(ItemStack stack) {
		return Math.min(stack.getMaxStackSize(), consumable(stack.getItem()).map(ConsumableDefinition::stack).orElse(1));
	}

	/** Index of the last consumable slot for {@code slots} slots. */
	public static int lastConsumable(int slots) {
		return Math.min(LAST_CONSUMABLE, FIRST_CONSUMABLE + slots - 1);
	}

	/**
	 * Puts the inventory in order: consumables into their slots (merging a kind, up to its stack), key items into the key
	 * slots, the hand empty. Only slots that change are written.
	 *
	 * @return what did not fit (consumables beyond the slots), already taken out of the inventory
	 */
	public static List<ItemStack> arrange(ServerPlayer player, int slots) {
		Inventory inventory = player.getInventory();
		int last = lastConsumable(slots);
		List<ItemStack> misplaced = new ArrayList<>();

		for (int slot = 0; slot <= LAST_HIDDEN; slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (stack.isEmpty()) {
				continue;
			}

			boolean consumable = isConsumable(stack);
			boolean fits = consumable ? slot >= FIRST_CONSUMABLE && slot <= last : slot >= FIRST_KEY;

			if (!fits) {
				misplaced.add(stack.copy());
				inventory.setItem(slot, ItemStack.EMPTY);
			} else if (consumable && stack.getCount() > perSlot(stack)) {
				misplaced.add(stack.split(stack.getCount() - perSlot(stack)));
				inventory.setItem(slot, stack);
			}
		}

		ItemStack offhand = inventory.getItem(Inventory.SLOT_OFFHAND);

		if (!offhand.isEmpty()) {
			misplaced.add(offhand.copy());
			inventory.setItem(Inventory.SLOT_OFFHAND, ItemStack.EMPTY);
		}

		List<ItemStack> overflow = new ArrayList<>();

		for (ItemStack stack : misplaced) {
			ItemStack left = place(inventory, stack, last);

			if (!left.isEmpty()) {
				overflow.add(left);
			}
		}

		if (!misplaced.isEmpty()) {
			inventory.setChanged();
		}

		return overflow;
	}

	/**
	 * Gives a stack the round way: a consumable into the consumable slots, anything else into the key slots.
	 *
	 * @return what did not fit
	 */
	public static ItemStack give(ServerPlayer player, ItemStack stack, int slots) {
		ItemStack left = place(player.getInventory(), stack.copy(), lastConsumable(slots));
		player.getInventory().setChanged();
		return left;
	}

	/** How many of a consumable still fit into the slots. */
	public static int room(ServerPlayer player, ItemStack stack, int slots) {
		if (!isConsumable(stack)) {
			return stack.getCount();
		}

		Inventory inventory = player.getInventory();
		int perSlot = perSlot(stack);
		int room = 0;

		for (int slot = FIRST_CONSUMABLE; slot <= lastConsumable(slots); slot++) {
			ItemStack there = inventory.getItem(slot);

			if (there.isEmpty()) {
				room += perSlot;
			} else if (ItemStack.isSameItemSameComponents(there, stack)) {
				room += Math.max(0, perSlot - there.getCount());
			}
		}

		return room;
	}

	/** Every consumable the player carries, by slot (for the HUD and tests). */
	public static List<ItemStack> consumables(ServerPlayer player, int slots) {
		List<ItemStack> found = new ArrayList<>();

		for (int slot = FIRST_CONSUMABLE; slot <= lastConsumable(slots); slot++) {
			found.add(player.getInventory().getItem(slot));
		}

		return found;
	}

	/** The hand is selected (a round starts with empty hands); the client is told. */
	public static void selectHand(ServerPlayer player) {
		player.getInventory().setSelectedSlot(HAND);
		player.connection.send(new ClientboundSetHeldSlotPacket(HAND));
	}

	private static ItemStack place(Inventory inventory, ItemStack stack, int lastConsumable) {
		if (isConsumable(stack)) {
			int perSlot = perSlot(stack);

			for (int slot = FIRST_CONSUMABLE; slot <= lastConsumable && !stack.isEmpty(); slot++) {
				ItemStack there = inventory.getItem(slot);

				if (!there.isEmpty() && ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < perSlot) {
					int moved = Math.min(stack.getCount(), perSlot - there.getCount());
					there.grow(moved);
					stack.shrink(moved);
				}
			}

			for (int slot = FIRST_CONSUMABLE; slot <= lastConsumable && !stack.isEmpty(); slot++) {
				if (inventory.getItem(slot).isEmpty()) {
					inventory.setItem(slot, stack.split(Math.min(perSlot, stack.getCount())));
				}
			}

			return stack;
		}

		for (int slot = FIRST_KEY; slot <= LAST_HIDDEN && !stack.isEmpty(); slot++) {
			ItemStack there = inventory.getItem(slot);

			if (!there.isEmpty() && ItemStack.isSameItemSameComponents(there, stack) && there.getCount() < there.getMaxStackSize()) {
				int moved = Math.min(stack.getCount(), there.getMaxStackSize() - there.getCount());
				there.grow(moved);
				stack.shrink(moved);
			}
		}

		for (int slot = FIRST_KEY; slot <= LAST_HIDDEN && !stack.isEmpty(); slot++) {
			if (inventory.getItem(slot).isEmpty()) {
				inventory.setItem(slot, stack.split(Math.min(stack.getMaxStackSize(), stack.getCount())));
			}
		}

		return stack;
	}
}
