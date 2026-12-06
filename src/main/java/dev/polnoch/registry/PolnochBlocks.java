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
import dev.polnoch.stealth.block.CotBlock;
import dev.polnoch.stealth.block.CrateBlock;
import dev.polnoch.stealth.block.LayerBlock;
import dev.polnoch.stealth.block.LockerBlock;

/** Blocks of the mod. Models and block states are written by tools/gen_models.py, textures by tools/gen_textures.py. */
public final class PolnochBlocks {
	private static final List<Block> ALL = new ArrayList<>();

	/** «Дверь» of the Institute: opens slowly, stands ajar, slams; can be boarded up, locked by a card reader or sealed. */
	public static final Block DOOR = register("door", InstituteDoorBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GREEN)
			.strength(3.0F)
			.sound(SoundType.WOOD)
			.noOcclusion()
			.pushReaction(PushReaction.POPPED));

	/** «Шкафчик»: a steel locker two blocks high to hide in, looking out through its louvres (stage 3). */
	public static final Block LOCKER = register("locker", LockerBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(4.0F)
			.sound(SoundType.IRON)
			.noOcclusion()
			.pushReaction(PushReaction.POPPED));

	/** «Ящик»: a big wooden crate to curl up in. */
	public static final Block CRATE = register("crate", CrateBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOD)
			.strength(2.5F)
			.sound(SoundType.WOOD)
			.noOcclusion());

	/** «Койка»: an iron bed on legs; a player crawls under it to hide. */
	public static final Block COT = register("cot", CotBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOL)
			.strength(2.0F)
			.sound(SoundType.IRON)
			.noOcclusion());

	/** «Битое стекло»: a layer of shards that crunches loudly under the feet; a thrown bottle leaves it. */
	public static final Block BROKEN_GLASS = register("broken_glass", LayerBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.NONE)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.GLASS)
			.pushReaction(PushReaction.POPPED));

	/** «Лужа»: a shallow puddle that splashes under the feet. */
	public static final Block PUDDLE = register("puddle", LayerBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WATER)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.MUD)
			.pushReaction(PushReaction.POPPED));

	/** «Решётка»: a steel floor grate that rings under the feet. */
	public static final Block FLOOR_GRATE = register("floor_grate", Block::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(5.0F)
			.sound(SoundType.METAL));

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
