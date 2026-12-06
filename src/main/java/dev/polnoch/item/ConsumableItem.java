package dev.polnoch.item;

import java.util.Optional;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.level.Level;

import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.gear.ConsumableDefinition;
import dev.polnoch.gear.GearRules;
import dev.polnoch.gear.GearState;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.trial.TrialManager;

/**
 * A consumable applied by holding the use button (stage 5): «бинт», «шприц-стимулятор», «антидот», «батарейка». It uses
 * the game's own way of using an item, so the hands show it from both sides (a bandage is wound, a syringe raised, an
 * antidote drunk) and the player slows down meanwhile; damage stops it. Each side checks whether it may start from what
 * it knows of the player (the round's attachments); the server applies it when the time is up
 * ({@code RoundGear.applyConsumable}). The time comes from the item's {@code consumable} file ({@link GearRules}).
 */
public final class ConsumableItem extends Item {
	private final ConsumableDefinition.Effect effect;
	private final ItemUseAnimation animation;

	public ConsumableItem(Properties properties, ConsumableDefinition.Effect effect, ItemUseAnimation animation) {
		super(properties);
		this.effect = effect;
		this.animation = animation;
	}

	public ConsumableDefinition.Effect effect() {
		return this.effect;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		Optional<String> refusal = refusal(player, this.effect);

		if (refusal.isPresent() || GearRules.useTicks(this, level.isClientSide()) <= 0) {
			if (player instanceof ServerPlayer server) {
				refusal.ifPresent(key -> server.sendOverlayMessage(Component.translatable(key)));
			}

			return InteractionResult.FAIL;
		}

		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	/**
	 * Why the player cannot apply a consumable of this effect now (a lang key), from the round's attachments — the same
	 * on both sides: only in a round, on the feet and free, and only when it would do something.
	 */
	public static Optional<String> refusal(Player player, ConsumableDefinition.Effect effect) {
		BodyState body = player.getAttached(PolnochAttachments.BODY);
		GearState gear = player.getAttached(PolnochAttachments.GEAR);

		if (body == null || gear == null) {
			return Optional.of("message.polnoch.gear.not_in_round");
		}

		if (body.downed() || body.grabbed() || body.hiding().enclosed()) {
			return Optional.of("message.polnoch.gear.cannot_now");
		}

		return switch (effect) {
			case HEAL -> body.stage() == HealthStage.INTACT ? Optional.of("message.polnoch.gear.not_wounded") : Optional.empty();
			case CURE -> gear.clouded() > 0 ? Optional.empty() : Optional.of("message.polnoch.gear.not_clouded");
			case BATTERY -> gear.battery() >= 100 ? Optional.of("message.polnoch.gear.battery_full") : Optional.empty();
			default -> Optional.empty();
		};
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return GearRules.useTicks(this, entity.level().isClientSide());
	}

	@Override
	public ItemUseAnimation getUseAnimation(ItemStack stack) {
		return this.animation;
	}

	@Override
	public void onUseTick(Level level, LivingEntity entity, ItemStack stack, int remaining) {
		if (level.isClientSide() || remaining % 10 != 0) {
			return;
		}

		SoundEvent sound = switch (this.effect) {
			case HEAL -> SoundEvents.WOOL_HIT;
			case CURE -> SoundEvents.GENERIC_DRINK.value();
			case BATTERY -> SoundEvents.IRON_TRAPDOOR_CLOSE;
			default -> null;
		};

		if (sound != null) {
			level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), sound, SoundSource.PLAYERS, 0.35F, 1.2F + level.getRandom().nextFloat() * 0.2F);
		}
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		if (entity instanceof ServerPlayer player) {
			TrialManager.get(player.level().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()))
					.ifPresent(round -> round.gear().applyConsumable(player, stack, this.effect));
		}

		return stack;
	}
}
