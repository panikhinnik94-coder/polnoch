package dev.polnoch.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import dev.polnoch.Polnoch;
import dev.polnoch.door.InstituteDoorBlock;

/** Blocks of the mod. Models and block states are written by tools/gen_models.py, textures by tools/gen_textures.py. */
public final class PolnochBlocks {
	private static final List<Block> ALL = new ArrayList<>();

	/** «Дверь» of the Institute: opens slowly, stands ajar, slams; can be boarded up, locked by a card reader or sealed. */
	public static final Block DOOR = register("door", InstituteDoorBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GREEN)
			.strength(3.0F)
			.sound(SoundType.WOOD)
			.noOcclusion()
			.pushReaction(PushReaction.DESTROY));

	private PolnochBlocks() {
	}

	private static Block register(String name, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Polnoch.id(name));
		Block block = Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(properties.setId(key)));
		ALL.add(block);
		return block;
	}

	public static List<Block> all() {
		return Collections.unmodifiableList(ALL);
	}

	/** Loads the class (which registers the blocks) and returns how many were registered. */
	static int init() {
		return ALL.size();
	}
}
