package dev.polnoch.stealth;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.registry.PolnochBlocks;

/**
 * What a player walks on, for the loudness of footsteps. A thin layer at the feet (broken glass, a puddle, a carpet)
 * counts first, then the block under the feet. Which blocks are carpet, metal and glass is data: the block tags
 * {@code polnoch:surface/carpet}, {@code polnoch:surface/metal}, {@code polnoch:surface/glass}.
 */
public enum Surface {
	/** Concrete, tile, wood: footsteps as the balance says. */
	PLAIN,
	/** Carpets and wool: quieter ({@code stealth.carpet_multiplier}). */
	CARPET,
	/** Grates, steel plates: louder ({@code stealth.metal_multiplier}). */
	METAL,
	/** Glass floors: louder ({@code stealth.glass_multiplier}). */
	GLASS,
	/** Puddles and shallow water: splashing ({@code stealth.water_multiplier}). */
	WATER,
	/** Broken glass: every step crunches ({@code noise_radius.glass_underfoot}, half when crouching). */
	BROKEN_GLASS;

	public static final TagKey<Block> CARPET_TAG = TagKey.create(Registries.BLOCK, Polnoch.id("surface/carpet"));
	public static final TagKey<Block> METAL_TAG = TagKey.create(Registries.BLOCK, Polnoch.id("surface/metal"));
	public static final TagKey<Block> GLASS_TAG = TagKey.create(Registries.BLOCK, Polnoch.id("surface/glass"));

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** What is under the feet at {@code feet} (a player's position). */
	public static Surface under(Level level, Vec3 feet) {
		BlockPos at = BlockPos.containing(feet.x, feet.y + 0.01, feet.z);
		BlockState layer = level.getBlockState(at);

		if (layer.is(PolnochBlocks.BROKEN_GLASS)) {
			return BROKEN_GLASS;
		}

		if (layer.is(PolnochBlocks.PUDDLE) || level.getFluidState(at).is(FluidTags.WATER)) {
			return WATER;
		}

		Surface own = of(layer);

		if (own != PLAIN) {
			return own;
		}

		return of(level.getBlockState(BlockPos.containing(feet.x, feet.y - 0.2, feet.z)));
	}

	private static Surface of(BlockState state) {
		if (state.is(CARPET_TAG)) {
			return CARPET;
		}

		if (state.is(METAL_TAG)) {
			return METAL;
		}

		if (state.is(GLASS_TAG)) {
			return GLASS;
		}

		return PLAIN;
	}

	/** How much louder (or quieter) a footstep is here. */
	public double multiplier(BalanceDefinition.Stealth rules) {
		return switch (this) {
			case PLAIN, BROKEN_GLASS -> 1.0;
			case CARPET -> rules.carpetMultiplier();
			case METAL -> rules.metalMultiplier();
			case GLASS -> rules.glassMultiplier();
			case WATER -> rules.waterMultiplier();
		};
	}
}
