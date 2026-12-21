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
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import dev.polnoch.Polnoch;
import dev.polnoch.archive.ArchiveThingBlock;
import dev.polnoch.archive.CardCabinetBlock;
import dev.polnoch.archive.MobileShelfBlock;
import dev.polnoch.archive.ParquetBlock;
import dev.polnoch.archive.PostStationBlock;
import dev.polnoch.archive.PostTubeBlock;
import dev.polnoch.archive.ReadingLampBlock;
import dev.polnoch.archive.StackShelfBlock;
import dev.polnoch.camera.CameraBlock;
import dev.polnoch.camera.CameraPanelBlock;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.foundry.ConveyorBlock;
import dev.polnoch.foundry.CraneHookBlock;
import dev.polnoch.foundry.EmbersBlock;
import dev.polnoch.foundry.FurnaceBlock;
import dev.polnoch.foundry.LadleBlock;
import dev.polnoch.foundry.MoldPartBlock;
import dev.polnoch.foundry.SlagBlock;
import dev.polnoch.foundry.SteamBlock;
import dev.polnoch.foundry.SteamValveBlock;
import dev.polnoch.gear.ContainerKind;
import dev.polnoch.gear.LootContainerBlock;
import dev.polnoch.gear.SnareBlock;
import dev.polnoch.gear.StrongboxBlock;
import dev.polnoch.institute.BarsBlock;
import dev.polnoch.institute.CeilingPanelBlock;
import dev.polnoch.institute.CladdingBlock;
import dev.polnoch.institute.CodePlateBlock;
import dev.polnoch.institute.FloorMarkBlock;
import dev.polnoch.institute.FurnitureBlock;
import dev.polnoch.institute.LampBlock;
import dev.polnoch.institute.LinoleumBlock;
import dev.polnoch.institute.PaintedWallBlock;
import dev.polnoch.institute.PosterBlock;
import dev.polnoch.institute.RoomNumberBlock;
import dev.polnoch.institute.RugBlock;
import dev.polnoch.institute.ScreenBlock;
import dev.polnoch.institute.ShapedBlock;
import dev.polnoch.institute.SignBlock;
import dev.polnoch.institute.SignalLampBlock;
import dev.polnoch.institute.TallFurnitureBlock;
import dev.polnoch.institute.WallDecorBlock;
import dev.polnoch.institute.WallFixtureBlock;
import dev.polnoch.institute.WallMarkBlock;
import dev.polnoch.institute.WindowBlock;
import dev.polnoch.institute.WornBlock;
import dev.polnoch.objective.TaskItemBlock;
import dev.polnoch.prop.CurtainBlock;
import dev.polnoch.prop.GurneyBlock;
import dev.polnoch.prop.IvStandBlock;
import dev.polnoch.prop.LiftBrakeBlock;
import dev.polnoch.prop.LiftDialBlock;
import dev.polnoch.prop.WinchBlock;
import dev.polnoch.stealth.block.CotBlock;
import dev.polnoch.stealth.block.CrateBlock;
import dev.polnoch.stealth.block.LayerBlock;
import dev.polnoch.stealth.block.LockerBlock;
import dev.polnoch.trap.BearTrapBlock;
import dev.polnoch.trap.DoorBellBlock;
import dev.polnoch.trap.DoorSpringBlock;
import dev.polnoch.trap.GasValveBlock;
import dev.polnoch.trap.MotionSensorBlock;
import dev.polnoch.trap.NoiseBookBlock;
import dev.polnoch.trap.SignalDollBlock;
import dev.polnoch.trap.TripwireBlock;
import dev.polnoch.trap.WallPhoneBlock;

/** Blocks of the mod. Models and block states are written by tools/gen_models.py, textures by tools/gen_textures.py. */
public final class PolnochBlocks {
	private static final List<Block> ALL = new ArrayList<>();

	/**
	 * «Дверь» of the Institute: opens slowly, stands ajar, slams; can be boarded up, locked by a card reader or sealed.
	 * v0.5.1: it occludes — a shut door keeps the light of the room behind it (InstituteDoorBlock), and only a strip of it
	 * gets out under the door (RoundAtmosphere).
	 */
	public static final Block DOOR = register("door", InstituteDoorBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GREEN)
			.strength(3.0F)
			.sound(SoundType.WOOD)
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

	/**
	 * v0.6.5 «Занавеска» / «простыня»: cloth two blocks high on a rail or a line — bodies go through it, eyes do not
	 * ({@link CurtainBlock}).
	 */
	public static final Block CURTAIN = register("curtain", CurtainBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOL)
			.strength(0.5F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.WOOL)
			.pushReaction(PushReaction.POPPED));

	/**
	 * «Лебёдка лифта» (v0.6.1): the gearbox with the shaft of the hand drive and the drum with the cable, in the machine
	 * room of the hospital's lift; they turn while the cabin moves.
	 */
	public static final Block WINCH = register("winch", WinchBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GREEN)
			.strength(5.0F)
			.noOcclusion()
			.sound(SoundType.IRON));

	/** «Рычаг растормаживания» (v0.6.1): the brake lever of the lift's winch. */
	public static final Block LIFT_BRAKE = register("lift_brake", LiftBrakeBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(3.0F)
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Указатель этажей» (v0.6.1): the dial over the doors of the lift; its needle follows the cabin. */
	public static final Block LIFT_DIAL = register("lift_dial", LiftDialBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.TERRACOTTA_WHITE)
			.strength(1.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	/**
	 * v0.5.1, «вещь для задания»: what a collect task puts at its slots — the thing lying flat, a paper tag and a frame of
	 * red stencil paint round it (the things the tasks want stand out of the clutter at first glance).
	 */
	public static final Block TASK_ITEM = register("task_item", TaskItemBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_RED)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.WOOD)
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

	/**
	 * v0.6.4 (stage 24, the hospital's own traps): «пружина» over a door — the door slams shut by itself a moment after it
	 * is opened.
	 */
	public static final Block DOOR_SPRING = register("door_spring", DoorSpringBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CHAIN)
			.pushReaction(PushReaction.POPPED));

	/** v0.6.4: «датчик движения» under the ceiling — whoever moves in front of it gets a lamp lit over them. */
	public static final Block MOTION_SENSOR = register("motion_sensor", MotionSensorBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL)
			.pushReaction(PushReaction.POPPED));

	/** v0.6.4: «телефон на посту» — rings when somebody comes near and calls an orderly. */
	public static final Block WALL_PHONE = register("wall_phone", WallPhoneBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.STONE)
			.pushReaction(PushReaction.POPPED));

	/** «Камера наблюдения»: watches a corridor and raises the alarm (stage 7). */
	public static final Block CAMERA = register("camera", CameraBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(3.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Щиток камер»: the fuse panel of a group of cameras; its fuse knocked out puts them out (stage 7). */
	public static final Block CAMERA_PANEL = register("camera_panel", CameraPanelBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(3.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	// --- Stage 23: the Institute's own blocks (dev.polnoch.institute). Models: tools/env_models.py, textures:
	// tools/gen_env_textures.py. A map builds its walls, floors and ceilings only of these (tools/maplib.py, the zone set).

	/** «Крашеная стена»: oil paint up to 1.5 m, a border line, whitewash above; the paint tells the zone. */
	public static final Block PAINTED_WALL = register("painted_wall", PaintedWallBlock::new, BlockBehaviour.Properties.of()
			.mapColor(state -> state.getValue(PaintedWallBlock.PAINT).mapColor())
			.strength(3.0F)
			.sound(SoundType.STONE));

	/** «Кафельная стена»: glazed tiles (operating rooms, the morgue, the procedure rooms). */
	public static final Block TILED_WALL = register("tiled_wall", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.SNOW)
			.strength(3.0F)
			.sound(SoundType.DEEPSLATE_TILES));

	/** «Оштукатуренная стена»: whitewashed plaster (stores, stairs); bricks where it fell off. */
	public static final Block PLASTER_WALL = register("plaster_wall", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.strength(3.0F)
			.sound(SoundType.CALCITE));

	/** «Бетонная стена»: cast concrete (the basement, the tunnel). */
	public static final Block CONCRETE_WALL = register("concrete_wall", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.STONE)
			.strength(4.0F)
			.sound(SoundType.STONE));

	/** «Линолеум»: the floor of wards and offices; quiet underfoot. Its underside is the ceiling of the room below. */
	public static final Block LINOLEUM = register("linoleum", LinoleumBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.TERRACOTTA_BROWN)
			.strength(3.0F)
			.sound(SoundType.WOOL));

	/** «Метлахская плитка»: a small floor tile; rings underfoot. */
	public static final Block FLOOR_TILE = register("floor_tile", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.TERRACOTTA_RED)
			.strength(3.0F)
			.sound(SoundType.DEEPSLATE_TILES));

	/** «Мраморная крошка»: the floor of corridors and halls, with brass strips in squares of a metre. */
	public static final Block TERRAZZO = register("terrazzo", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.STONE)
			.strength(3.0F)
			.sound(SoundType.POLISHED_TUFF));

	/** «Бетонный пол»: the basement, the tunnel, the stores; and the slab between the floors. */
	public static final Block CONCRETE_FLOOR = register("concrete_floor", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.STONE)
			.strength(4.0F)
			.sound(SoundType.STONE));

	/** «Металлический настил»: checker plate (ducts, technical rooms); loud underfoot. */
	public static final Block STEEL_FLOOR = register("steel_floor", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(5.0F)
			.sound(SoundType.METAL));

	/** «Подвесной потолок»: a panel of the suspended ceiling; where one fell out, the dark above shows. */
	public static final Block CEILING_PANEL = register("ceiling_panel", CeilingPanelBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.strength(0.5F)
			.noCollision()
			.sound(SoundType.WOOL));

	/** «Лампа»: the light of a room (a fluorescent fixture, a plafond, a lamp of the suspended ceiling, an alarm lamp). */
	public static final Block LAMP = register("lamp", LampBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.SNOW)
			.strength(0.5F)
			.noCollision()
			.lightLevel(LampBlock::light)
			.emissiveRendering(state -> state.getValue(LampBlock.LIT))
			.sound(SoundType.GLASS));

	/** «Сигнальная лампа»: the light of a fuse box in a wall, lit with the power. */
	public static final Block SIGNAL_LAMP = register("signal_lamp", SignalLampBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(2.0F)
			.lightLevel(state -> state.getValue(SignalLampBlock.LIT) ? SignalLampBlock.LIGHT : 0)
			.emissiveRendering(state -> state.getValue(SignalLampBlock.LIT))
			.sound(SoundType.METAL));

	/** «Радиатор»: cast-iron sections against a wall. */
	public static final Block RADIATOR = register("radiator", properties -> new WallDecorBlock(properties, 1, 0, 12, 15, 12, 16),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.METAL)
					.strength(3.0F)
					.noOcclusion()
					.sound(SoundType.METAL));

	/** «Трубы»: two pipes along a wall under the ceiling. */
	public static final Block PIPES = register("pipes", properties -> new WallDecorBlock(properties, 0, 6, 12, 16, 14, 16),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.METAL)
					.strength(2.0F)
					.noCollision()
					.noOcclusion()
					.sound(SoundType.METAL));

	/** «Вентрешётка»: a ventilation grille on a wall. */
	public static final Block VENT_GRILLE = register("vent_grille", properties -> new WallDecorBlock(properties, 3, 3, 15, 13, 10, 16),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.METAL)
					.strength(1.0F)
					.noCollision()
					.noOcclusion()
					.sound(SoundType.METAL));

	/** A switch, a socket, a fire bell, a clock stopped at midnight. */
	public static final Block WALL_FIXTURE = register("wall_fixture", WallFixtureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.strength(0.5F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.STONE));

	/** «Окно»: painted over or boarded up; a whole block of wall. */
	public static final Block WINDOW = register("window", WindowBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.strength(1.0F)
			.sound(SoundType.GLASS));

	/** A coloured plate by a button of a code lock. */
	public static final Block CODE_PLATE = register("code_plate", CodePlateBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(3.0F)
			.sound(SoundType.METAL));

	/** «След на полу»: dirt, a stain, drag marks, scratches, fallen plaster, papers. */
	public static final Block FLOOR_MARK = register("floor_mark", FloorMarkBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.NONE)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.replaceable()
			.sound(SoundType.WOOL)
			.pushReaction(PushReaction.POPPED));

	/** «След на стене»: rust running down, a crack, damp, soot, scratches. */
	public static final Block WALL_MARK = register("wall_mark", WallMarkBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.NONE)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.replaceable()
			.sound(SoundType.WOOL)
			.pushReaction(PushReaction.POPPED));

	/** «Облицовка»: tiles, plaster or concrete over the inside of a room's walls (the corridor keeps its paint). */
	public static final Block CLADDING = register("cladding", CladdingBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.strength(1.5F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CALCITE)
			.pushReaction(PushReaction.POPPED));

	/** «Табличка»: an enamel plate with a text of the Institute. */
	public static final Block SIGN = register("sign", SignBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLUE)
			.strength(1.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	/** v0.6.4: «Номер комнаты» — the letter of the department and the number of the room, by its door. */
	public static final Block ROOM_NUMBER = register("room_number", RoomNumberBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLUE)
			.strength(1.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Плакат»: a poster of the Institute, two blocks by two. */
	public static final Block POSTER = register("poster", PosterBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.SAND)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.WOOL));

	/** «Стол»: a table on white steel legs with a laminate top. */
	public static final Block TABLE = register("table", Block::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GRAY)
			.strength(2.0F)
			.noOcclusion()
			.sound(SoundType.WOOD));

	/** «Письменный стол»: a heavy office desk with drawers. */
	public static final Block DESK = register("desk", FurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BROWN)
			.strength(2.5F)
			.sound(SoundType.WOOD));

	/** «Тумба»: a white enamel cabinet with a worktop. */
	public static final Block COUNTER = register("counter", FurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.QUARTZ)
			.strength(2.5F)
			.sound(SoundType.METAL));

	/** «Операционный стол». */
	public static final Block OPERATING_TABLE = register("operating_table", FurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(3.0F)
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Опрокинутая каталка»: a gurney lying on its side (stage 23, the staged stories of the hospital); it does not move. */
	public static final Block FALLEN_GURNEY = register("fallen_gurney", FurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(3.0F)
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Стеллаж»: open shelves of files, two blocks high. */
	public static final Block SHELF = register("shelf", TallFurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOD)
			.strength(2.0F)
			.sound(SoundType.WOOD));

	/** «Железный шкаф»: a steel cabinet two blocks high, glass doors above. */
	public static final Block STEEL_CABINET = register("steel_cabinet", TallFurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GREEN)
			.strength(4.0F)
			.sound(SoundType.METAL));

	/** «Ширма»: a hospital screen, two blocks high. */
	public static final Block SCREEN = register("screen", ScreenBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOL)
			.strength(1.0F)
			.sound(SoundType.WOOL));

	/** «Скамья»: a bench of slats; one stands on it like on a slab. */
	public static final Block BENCH = register("bench", properties -> new ShapedBlock(properties, 0, 0, 0, 16, 8, 16),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.WOOD)
					.strength(2.0F)
					.noOcclusion()
					.sound(SoundType.WOOD));

	/** «Ковровая дорожка»: a corridor runner. */
	public static final Block RUG = register("rug", RugBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_RED)
			.strength(0.1F)
			.sound(SoundType.WOOL));

	/** «Ведро»: an enamel bucket with a mop. */
	public static final Block BUCKET = register("bucket", properties -> new ShapedBlock(properties, 4, 0, 4, 12, 10, 12),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.QUARTZ)
					.strength(1.0F)
					.noOcclusion()
					.sound(SoundType.METAL));

	/** «Бочка»: a steel drum. */
	public static final Block DRUM = register("drum", Block::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLUE)
			.strength(3.0F)
			.sound(SoundType.METAL));

	/** «Решётка»: steel bars. */
	public static final Block BARS = register("bars", BarsBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(5.0F)
			.noOcclusion()
			.sound(SoundType.IRON));

	/** «Ступень»: a stair step of terrazzo with a steel nosing (a slab). */
	public static final Block STEP = register("step", SlabBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.STONE)
			.strength(3.0F)
			.sound(SoundType.POLISHED_TUFF));

	/** v0.6.4: «Стальная ступень» — a tread of chequered steel, the fire stairs (a slab; it rings: surface/metal). */
	public static final Block STEEL_STEP = register("steel_step", SlabBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(3.0F)
			.sound(SoundType.METAL));

	/** v0.6.4: «Бетонная ступень» — a cast concrete step, chipped at the edge, the service stairs (a slab). */
	public static final Block CONCRETE_STEP = register("concrete_step", SlabBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.STONE)
			.strength(3.0F)
			.sound(SoundType.STONE));


	// --- Stage 16: «Цех «Ржавчина»» — the walls, floors and things of the foundry (dev.polnoch.foundry). The walls and the
	// floor: tools/env_models.py and tools/gen_env_textures.py (the zone set rust); the things: tools/foundry_art.py.

	/** «Кирпичная стена»: factory brick, black with soot over the fires; plaster and mortar gone where it is worn. */
	public static final Block BRICK_WALL = register("brick_wall", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.TERRACOTTA_RED)
			.strength(4.0F)
			.sound(SoundType.STONE));

	/** «Листовая сталь»: riveted steel sheets on a frame (partitions, the crane cab, the airlock), rust bleeding at the joints. */
	public static final Block SHEET_WALL = register("sheet_wall", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.TERRACOTTA_ORANGE)
			.strength(5.0F)
			.sound(SoundType.METAL));

	/** «Чугунная плита»: the ribbed cast-iron floor of the shops; it rings under a heel (surface/tile). */
	public static final Block CAST_IRON_FLOOR = register("cast_iron_floor", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(5.0F)
			.sound(SoundType.METAL));

	/** «Топка котла»: the firebox door of a boiler of the boiler house; lit, the fire shows and it is hot in front of it. */
	public static final Block BOILER = register("boiler", FurnaceBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.strength(6.0F)
			.lightLevel(FurnaceBlock::light)
			.emissiveRendering(state -> state.getValue(FurnaceBlock.LIT))
			.sound(SoundType.METAL));

	/** «Вагранка»: the tap hole of the cupola furnace of the foundry; lit, molten iron glows in it. */
	public static final Block CUPOLA = register("cupola", FurnaceBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.strength(6.0F)
			.lightLevel(FurnaceBlock::light)
			.emissiveRendering(state -> state.getValue(FurnaceBlock.LIT))
			.sound(SoundType.METAL));

	/** «Конвейер»: a belt level with the floor; running, it carries whoever stands on it. */
	public static final Block CONVEYOR = register("conveyor", ConveyorBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.strength(4.0F)
			.sound(SoundType.METAL));

	/** «Деталь формы»: a heavy flask of the casting mould; only the crane lifts it. */
	public static final Block MOLD_PART = register("mold_part", MoldPartBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GRAY)
			.strength(6.0F)
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Крюк крана»: the hook and chains over a hooked part. */
	public static final Block CRANE_HOOK = register("crane_hook", CraneHookBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.METAL)
			.strength(2.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CHAIN));

	/** «Паровой вентиль»: a red wheel on the steam line; open, steam hides everybody in it. */
	public static final Block STEAM_VALVE = register("steam_valve", SteamValveBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_RED)
			.strength(2.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Угли»: the burning trail of the Stoker's poker; it dies down by itself. */
	public static final Block EMBERS = register("embers", EmbersBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.FIRE)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.replaceable()
			.lightLevel(EmbersBlock::light)
			.emissiveRendering(state -> true)
			.sound(SoundType.WOOL)
			.pushReaction(PushReaction.POPPED));

	/** «Шлак»: a glowing crust of slag on the floor; hot to stand in. */
	public static final Block SLAG = register("slag", SlagBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.FIRE)
			.strength(1.0F)
			.noCollision()
			.noOcclusion()
			.lightLevel(state -> SlagBlock.LIGHT)
			.emissiveRendering(state -> true)
			.sound(SoundType.BASALT)
			.pushReaction(PushReaction.POPPED));

	/** «Ковш»: the pouring ladle; full, molten iron glows in it. */
	public static final Block LADLE = register("ladle", LadleBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_BLACK)
			.strength(6.0F)
			.noOcclusion()
			.lightLevel(LadleBlock::light)
			.emissiveRendering(state -> state.getValue(LadleBlock.FULL))
			.sound(SoundType.METAL));

	/** «Куча угля»: a heap of coal half a block high (one stands on it like on a slab); the boilers are fed from it. */
	public static final Block COAL_HEAP = register("coal_heap", properties -> new ShapedBlock(properties, 0, 0, 0, 16, 8, 16),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.COLOR_BLACK)
					.strength(1.0F)
					.noOcclusion()
					.sound(SoundType.GRAVEL));

	/** «Пар»: a cell of the cloud of an open valve; no collision, no eye sees through it (stage 16). */
	public static final Block STEAM = register("steam", SteamBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.SNOW)
			.strength(-1.0F, 3600000.0F)
			.noCollision()
			.noOcclusion()
			.replaceable()
			.noLootTable()
			.sound(SoundType.WOOL)
			.pushReaction(PushReaction.POPPED));

	// --- Stage 17: «Архив «Тишина»» — the walls, the parquet and the things of the archive (dev.polnoch.archive). The walls
	// and the floor: tools/env_models.py and tools/gen_env_textures.py (the zone set silence); the things: tools/archive_art.py.

	/** «Дубовая панель»: the oak wainscot of the reading halls; varnish gone and panels split where it is worn. */
	public static final Block OAK_PANEL = register("oak_panel", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.PODZOL)
			.strength(3.0F)
			.sound(SoundType.WOOD));

	/** «Свод»: limewashed brick of the vault under the halls, damp coming through it. */
	public static final Block VAULT_WALL = register("vault_wall", WornBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.CLAY)
			.strength(4.0F)
			.sound(SoundType.STONE));

	/** «Паркет»: herringbone parquet; a risen board creaks under a foot (stage 17). */
	public static final Block PARQUET = register("parquet", ParquetBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.WOOD)
			.strength(2.5F)
			.sound(SoundType.WOOD));

	/** «Стеллаж»: a rack of the stacks, its shelves full; a cracked one comes down at a noise beside it. */
	public static final Block STACK_SHELF = register("stack_shelf", StackShelfBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GRAY)
			.strength(3.0F)
			.sound(SoundType.METAL));

	/** «Передвижной стеллаж»: a carriage of the mobile stacks, moved by the wheels at its ends. */
	public static final Block MOBILE_SHELF = register("mobile_shelf", MobileShelfBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GREEN)
			.strength(5.0F)
			.sound(SoundType.METAL));

	/** «Каталожный шкаф»: a cabinet of drawers with cards. */
	public static final Block CARD_CABINET = register("card_cabinet", CardCabinetBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_ORANGE)
			.strength(2.5F)
			.sound(SoundType.WOOD));

	/** «Читальная лампа»: a brass lamp with a green shade; a click lights it. */
	public static final Block READING_LAMP = register("reading_lamp", ReadingLampBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_GREEN)
			.strength(1.0F)
			.noOcclusion()
			.lightLevel(ReadingLampBlock::light)
			.sound(SoundType.METAL)
			.pushReaction(PushReaction.POPPED));

	/** «Станция пневмопочты»: the desk and the brass mouth of the pneumatic post. */
	public static final Block POST_STATION = register("post_station", PostStationBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.GOLD)
			.strength(5.0F)
			.lightLevel(PostStationBlock::light)
			.sound(SoundType.METAL));

	/** «Труба пневмопочты»: a brass tube from station to station. */
	public static final Block POST_TUBE = register("post_tube", PostTubeBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.GOLD)
			.strength(2.0F)
			.noCollision()
			.noOcclusion()
			.sound(SoundType.METAL));

	/** «Книга-шумелка»: a book with a spring clapper on the floor; a foot on it bangs (stage 17, a trap). */
	public static final Block NOISE_BOOK = register("noise_book", NoiseBookBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_CYAN)
			.instabreak()
			.noCollision()
			.noOcclusion()
			.sound(SoundType.CHISELED_BOOKSHELF)
			.pushReaction(PushReaction.POPPED));

	/** «Обрушенный стеллаж»: broken shelves and files over an aisle, a whole block high. */
	public static final Block SHELF_RUBBLE = register("shelf_rubble", Block::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GRAY)
			.strength(4.0F)
			.sound(SoundType.WOOD));

	/** «Печатная машинка». */
	public static final Block TYPEWRITER = register("typewriter", properties -> new ArchiveThingBlock(properties, 1, 0, 3, 15, 8, 13),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.COLOR_BLACK)
					.strength(2.0F)
					.noOcclusion()
					.sound(SoundType.METAL));

	/** «Глобус»: the globe of the reading hall on its stand. */
	public static final Block GLOBE = register("globe", properties -> new ShapedBlock(properties, 3, 0, 3, 13, 14, 13),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.WATER)
					.strength(1.5F)
					.noOcclusion()
					.sound(SoundType.WOOD));

	/** «Бюст»: the plaster founder of the Institute. */
	public static final Block BUST = register("bust", properties -> new ArchiveThingBlock(properties, 3, 0, 4, 13, 14, 12),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.QUARTZ)
					.strength(1.5F)
					.noOcclusion()
					.sound(SoundType.CALCITE));

	/** «Тележка с книгами». */
	public static final Block BOOK_CART = register("book_cart", properties -> new ArchiveThingBlock(properties, 0, 0, 3, 16, 15, 13),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.WOOD)
					.strength(2.0F)
					.noOcclusion()
					.sound(SoundType.WOOD));

	/** «Аппарат для чтения микрофильмов». */
	public static final Block MICROFILM_READER = register("microfilm_reader", properties -> new ArchiveThingBlock(properties, 1, 0, 3, 15, 13, 15),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.COLOR_LIGHT_GRAY)
					.strength(2.0F)
					.noOcclusion()
					.sound(SoundType.METAL));

	/** «Связки бумаг»: bundles of files tied with string, on the floor. */
	public static final Block PAPER_STACK = register("paper_stack", properties -> new ShapedBlock(properties, 1, 0, 2, 15, 9, 14),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.SAND)
					.strength(1.0F)
					.noOcclusion()
					.sound(SoundType.WOOL));

	/** «Газетная стойка»: newspapers on their sticks. */
	public static final Block NEWSPAPER_RACK = register("newspaper_rack", properties -> new ArchiveThingBlock(properties, 0, 0, 3, 16, 16, 13),
			BlockBehaviour.Properties.of()
					.mapColor(MapColor.WOOD)
					.strength(1.5F)
					.noOcclusion()
					.sound(SoundType.WOOD));

	/** «Картохранилище»: a chest of flat drawers for maps and drawings. */
	public static final Block FLAT_FILE = register("flat_file", FurnitureBlock::new, BlockBehaviour.Properties.of()
			.mapColor(MapColor.PODZOL)
			.strength(2.5F)
			.sound(SoundType.WOOD));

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
