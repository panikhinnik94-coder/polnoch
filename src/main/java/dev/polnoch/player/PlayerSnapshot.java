package dev.polnoch.player;

import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Everything a player had before entering a trial: where they stood, their game mode, inventory,
 * health, food and effects. Stored on the player as the persistent attachment {@code polnoch:return_point}
 * ({@link PolnochAttachments#RETURN_POINT}), so it survives a disconnect, a crash and a server restart.
 *
 * @param round     number of the round the player entered (for logs)
 * @param dimension where to return
 * @param pos       position to return to
 * @param yRot      body rotation
 * @param xRot      head pitch
 * @param gameType  game mode before the trial
 * @param items     non-empty inventory slots (main, armour, offhand)
 * @param selected  selected hotbar slot
 * @param health    health
 * @param food      food level
 * @param saturation saturation
 * @param effects   active effects
 */
public record PlayerSnapshot(int round, ResourceKey<Level> dimension, Vec3 pos, float yRot, float xRot, GameType gameType,
		List<SlotStack> items, int selected, float health, int food, float saturation, List<MobEffectInstance> effects) {
	public static final Codec<PlayerSnapshot> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.INT.fieldOf("round").forGetter(PlayerSnapshot::round),
			Level.RESOURCE_KEY_CODEC.fieldOf("dimension").forGetter(PlayerSnapshot::dimension),
			Vec3.CODEC.fieldOf("pos").forGetter(PlayerSnapshot::pos),
			Codec.FLOAT.fieldOf("y_rot").forGetter(PlayerSnapshot::yRot),
			Codec.FLOAT.fieldOf("x_rot").forGetter(PlayerSnapshot::xRot),
			GameType.CODEC.fieldOf("game_type").forGetter(PlayerSnapshot::gameType),
			SlotStack.CODEC.listOf().fieldOf("items").forGetter(PlayerSnapshot::items),
			Codec.INT.fieldOf("selected").forGetter(PlayerSnapshot::selected),
			Codec.FLOAT.fieldOf("health").forGetter(PlayerSnapshot::health),
			Codec.INT.fieldOf("food").forGetter(PlayerSnapshot::food),
			Codec.FLOAT.fieldOf("saturation").forGetter(PlayerSnapshot::saturation),
			MobEffectInstance.CODEC.listOf().fieldOf("effects").forGetter(PlayerSnapshot::effects)
	).apply(instance, PlayerSnapshot::new));

	/** Records the player's current state; the return position is given separately (see {@code Round}). */
	public static PlayerSnapshot capture(ServerPlayer player, int round, ResourceKey<Level> dimension, Vec3 pos, float yRot, float xRot) {
		Inventory inventory = player.getInventory();
		List<SlotStack> items = new ArrayList<>();

		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (!stack.isEmpty()) {
				items.add(new SlotStack(slot, stack.copy()));
			}
		}

		List<MobEffectInstance> effects = player.getActiveEffects().stream().map(MobEffectInstance::new).toList();
		return new PlayerSnapshot(round, dimension, pos, yRot, xRot, player.gameMode(), List.copyOf(items), inventory.getSelectedSlot(),
				player.getHealth(), player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel(), effects);
	}

	/** Gives the player back their inventory, health, food, effects and game mode (not the position). */
	public void restoreState(ServerPlayer player) {
		Inventory inventory = player.getInventory();
		inventory.clearContent();

		for (SlotStack slot : this.items) {
			if (slot.slot() >= 0 && slot.slot() < inventory.getContainerSize()) {
				inventory.setItem(slot.slot(), slot.stack().copy());
			}
		}

		if (this.selected >= 0 && this.selected < Inventory.getSelectionSize()) {
			inventory.setSelectedSlot(this.selected);
		}

		inventory.setChanged();
		player.removeAllEffects();

		for (MobEffectInstance effect : this.effects) {
			player.addEffect(new MobEffectInstance(effect));
		}

		player.setGameMode(this.gameType);
		player.setHealth(Math.max(1.0F, Math.min(this.health, player.getMaxHealth())));
		player.getFoodData().setFoodLevel(this.food);
		player.getFoodData().setSaturation(this.saturation);
		player.clearFire();
		player.resetFallDistance();
	}

	/** Number of items in the snapshot (all stacks summed). */
	public int itemCount() {
		return this.items.stream().mapToInt(slot -> slot.stack().getCount()).sum();
	}

	/** One inventory slot. */
	public record SlotStack(int slot, ItemStack stack) {
		public static final Codec<SlotStack> CODEC = RecordCodecBuilder.create(instance -> instance.group(
				Codec.INT.fieldOf("slot").forGetter(SlotStack::slot),
				ItemStack.CODEC.fieldOf("stack").forGetter(SlotStack::stack)
		).apply(instance, SlotStack::new));
	}
}
