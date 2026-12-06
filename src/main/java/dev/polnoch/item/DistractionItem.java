package dev.polnoch.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.entity.ThrownDistraction;
import dev.polnoch.trial.TrialManager;

/**
 * «Бутылка» and «Кирпич»: thrown with the use button to make a noise where they land ({@link ThrownDistraction}). They
 * fly at {@code stealth.throw_speed}; a short pause between throws keeps a held button from emptying the pocket.
 */
public final class DistractionItem extends Item {
	/** Ticks between two throws. */
	public static final int COOLDOWN_TICKS = 15;

	public DistractionItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);

		if (player.getCooldowns().isOnCooldown(stack)) {
			return InteractionResult.FAIL;
		}

		level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 0.5F,
				0.4F / (level.getRandom().nextFloat() * 0.4F + 0.8F));

		if (level instanceof ServerLevel server) {
			float speed = (float) balance(server).stealth().throwSpeed();
			Projectile.spawnProjectileFromRotation(ThrownDistraction::new, server, stack, player, 0.0F, speed, 1.0F);
		}

		player.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
		stack.consume(1, player);
		return InteractionResult.SUCCESS;
	}

	/** The balance of the round in this level, or the default one. */
	private static BalanceDefinition balance(ServerLevel level) {
		return TrialManager.get(level.getServer()).flatMap(manager -> manager.roundIn(level)).map(round -> round.balance())
				.or(() -> ContentManager.BALANCE.get(BalanceDefinition.DEFAULT_ID))
				.orElseThrow(() -> new IllegalStateException("no balance " + BalanceDefinition.DEFAULT_ID));
	}
}
