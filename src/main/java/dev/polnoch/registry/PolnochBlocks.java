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
import dev.polnoch.camera.CameraBlock;
import dev.polnoch.camera.CameraPanelBlock;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.gear.ContainerKind;
import dev.polnoch.gear.LootContainerBlock;
import dev.polnoch.gear.SnareBlock;
import dev.polnoch.gear.StrongboxBlock;
import dev.polnoch.prop.GurneyBlock;
import dev.polnoch.prop.IvStandBlock;
import dev.polnoch.stealth.block.CotBlock;
import dev.polnoch.stealth.block.CrateBlock;
import dev.polnoch.stealth.block.LayerBlock;
import dev.polnoch.stealth.block.LockerBlock;
import dev.polnoch.trap.BearTrapBlock;
import dev.polnoch.trap.DoorBellBlock;
import dev.polnoch.trap.GasValveBlock;
import dev.polnoch.trap.SignalDollBlock;
import dev.polnoch.trap.TripwireBlock;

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

	/** «Ящик с припасами»: a small wooden box to search for loot (stage 5). */
	public static final Block SUPPLY_BOX = register("supply_box", properties -> new LootContainerBlock(properties, ContainerKind.SUPPLY_BOX),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.WOOD)
					.strength(2.0F)
					.sound(SoundType.WOOD)
					.noOcclusion());

	/** «Железный ящик»: a steel box with a padlock; a lock pick opens it, then it is searched like the others. */
	public static final Block STRONGBOX = register("strongbox", StrongboxBlock::new,
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.METAL)
					.strength(4.0F)
					.sound(SoundType.METAL)
					.noOcclusion());

	/** «Тумбочка»: a bedside cabinet with a drawer, searched for loot. */
	public static final Block NIGHTSTAND = register("nightstand", properties -> new LootContainerBlock(properties, ContainerKind.NIGHTSTAND),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.WOOD)
					.strength(2.0F)
					.sound(SoundType.WOOD)
					.noOcclusion());

	/** «Аптечка»: a white medicine cabinet on the wall, searched for loot. */
	public static final Block MEDICINE_CABINET = register("medicine_cabinet", properties -> new LootContainerBlock(properties, ContainerKind.MEDICINE_CABINET),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.SNOW)
					.strength(2.0F)
					.sound(SoundType.METAL)
					.noOcclusion());

	/** A snare of the module «Капкан» on the floor: steel jaws that hold an enemy (stage 5). */
	public static final Block SNARE = register("snare", SnareBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CHAIN)
			.pushReaction(PushReaction.POPPED));

	/** «Растяжка»: a wire with bottles across the way; walking into it is loud (stage 6). */
	public static final Block TRIPWIRE = register("tripwire", TripwireBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.NONE)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.GLASS)
			.pushReaction(PushReaction.POPPED));

	/** «Каталка»: a gurney on wheels; players push it and vault over it, enemies shove it aside (stage 15). */
	public static final Block GURNEY = register("gurney", GurneyBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(2.0F)
			.sound(SoundType.METAL)
			.noOcclusion());

	/** «Стойка капельницы»: a drip stand that clatters down when somebody walks into it upright (stage 15). */
	public static final Block IV_STAND = register("iv_stand", IvStandBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CHAIN)
			.pushReaction(PushReaction.POPPED));

	/** «Капкан»: steel jaws on the floor that hold a player until a teammate or a lock pick opens them (stage 7). */
	public static final Block BEAR_TRAP = register("bear_trap", BearTrapBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CHAIN)
			.pushReaction(PushReaction.POPPED));

	/** «Газовый вентиль»: a pipe with a valve that lets a clouding gas out on whoever comes near (stage 7; stage 9 dresses it). */
	public static final Block GAS_VALVE = register("gas_valve", GasValveBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_RED)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL)
			.pushReaction(PushReaction.POPPED));

	/** «Сигнальная кукла»: a rag doll that screams when a player walks up to it (stage 7). */
	public static final Block SIGNAL_DOLL = register("signal_doll", SignalDollBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOL)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.WOOL)
			.pushReaction(PushReaction.POPPED));

	/** «Колокольчик»: a bell over a door that rings when the door opens (stage 7). */
	public static final Block DOOR_BELL = register("door_bell", DoorBellBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.GOLD)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL)
			.pushReaction(PushReaction.POPPED));

	/** «Петарда»: a wire across the way with a firecracker on it — a bang that deafens and blinds for a moment (stage 7). */
	public static final Block FIRECRACKER = register("firecracker", TripwireBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_RED)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.GRASS)
			.pushReaction(PushReaction.POPPED));

	/** «Камера наблюдения»: watches a corridor and raises the alarm (stage 7). */
	public static final Block CAMERA = register("camera", CameraBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(3.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL)
			.pushReaction(PushReaction.BLOCK));

	/** «Щиток камер»: the fuse panel of a group of cameras; its fuse knocked out puts them out (stage 7). */
	public static final Block CAMERA_PANEL = register("camera_panel", CameraPanelBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(3.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL)
			.pushReaction(PushReaction.BLOCK));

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
