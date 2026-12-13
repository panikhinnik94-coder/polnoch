package dev.polnoch.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.editor.EditSession;
import dev.polnoch.editor.MapEditor;
import dev.polnoch.editor.MapValidator;
import dev.polnoch.map.MapPackage;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.TrialMaps;
import dev.polnoch.map.WhiteAnnex;
import dev.polnoch.map.WhiteBlock;
import dev.polnoch.map.WhiteWing;
import dev.polnoch.net.MapMarkupPayload;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Stage 12: the map editor in the game. A map opens in a pavilion of its own for a person who walks it in creative mode
 * with the marker; the validator checks the markup on the blocks as they stand — the shipped maps pass, a point in a wall,
 * a slot in the air, a route through a wall and a spawn in a wall are caught; the export writes a package that reads back
 * with the changes and nothing else changed, and opens in the editor again (the import); leaving, or leaving the server,
 * brings the person home with what they had. A batch of its own: every test takes a pavilion.
 */
public class MapEditorGameTests {
	static final String ENVIRONMENT = "polnoch-test:editor";
	/** In the annex: the wall between the hall and the switchboard, a free cell of the hall, the floor under it. */
	private static final BlockPos WALL = new BlockPos(15, WhiteAnnex.GROUND_Y, 4);
	private static final BlockPos HALL = new BlockPos(12, WhiteAnnex.GROUND_Y, 7);
	private static final BlockPos HALL_AIR = new BlockPos(10, WhiteAnnex.GROUND_Y + 2, 10);
	private static final BlockPos HALL_FLOOR = new BlockPos(9, WhiteAnnex.GROUND_Y - 1, 10);
	private static final BlockPos OUTER_WALL = new BlockPos(0, WhiteAnnex.GROUND_Y, 0);
	/** The doors of the vestibule into the hall (lower halves). */
	private static final BlockPos VESTIBULE_DOOR = new BlockPos(5, WhiteAnnex.GROUND_Y, 9);

	/** Every shipped map with a room graph passes the validator of the game, as it passed the one of the generator. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 400)
	public void shippedMapsPassTheValidator(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "editor_valid");
		List<String> found = new ArrayList<>();

		try {
			for (Identifier id : List.of(WhiteAnnex.ID, WhiteWing.ID, WhiteBlock.ID)) {
				EditSession session = open(helper, player, TrialMaps.get(id).orElseThrow(() -> helper.assertionException("no map " + id)));
				long started = System.nanoTime();
				List<MapValidator.Problem> problems = session.validate();
				Polnoch.LOGGER.info("The validator of the editor on {}: {} problems in {} ms", id, problems.size(), (System.nanoTime() - started) / 1_000_000);

				if (!problems.isEmpty()) {
					found.add(id + ": " + problems);
				}
			}
		} finally {
			MapEditor.leave(player);
			TestPlayers.leave(server, player);
		}

		helper.assertTrue(found.isEmpty(), "the shipped maps have no markup problems: " + found);
		helper.succeed();
	}

	/**
	 * What a person gets wrong is caught where it is: a search point in a wall, a slot in the air and one in the floor, a
	 * point of a patrol route in a wall, a spawn in the outer wall, a vanilla block that is not of the zone set (stage 23)
	 * — and the overlay shows the same problems; the marker (sneaking) takes the nearest point away.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 200)
	public void validatorCatchesBadMarkup(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "editor_bad");

		try {
			EditSession session = open(helper, player, annex(helper));
			// Stage 23: the person gets the blocks of the zone set, each with the state of its role.
			ItemStack wall = ItemStack.EMPTY;

			for (int slot = 0; slot < player.getInventory().getContainerSize() && wall.isEmpty(); slot++) {
				if (player.getInventory().getItem(slot).is(PolnochItems.PAINTED_WALL)) {
					wall = player.getInventory().getItem(slot);
				}
			}

			helper.assertTrue(!wall.isEmpty(), "the editor hands out the painted wall of the zone set");
			BlockItemStateProperties wallState = wall.get(DataComponents.BLOCK_STATE);
			helper.assertTrue(wallState != null && "high".equals(wallState.properties().get("part")), "the wall of the palette is whitewashed above: " + wallState);
			Set<String> before = keys(session.validate());
			MapEditor.put(player, session, EditSession.Tool.POINT, "", WALL);
			MapEditor.put(player, session, EditSession.Tool.SLOT, "fuse", HALL_AIR);
			MapEditor.put(player, session, EditSession.Tool.SLOT, "fuse", HALL_FLOOR);
			MapEditor.put(player, session, EditSession.Tool.ROUTE, "ground", WALL);
			session.markup().addSpawn(OUTER_WALL, 0.0F);
			BlockPos stone = HALL.above(2);
			session.level().setBlock(session.origin().offset(stone), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
			List<MapValidator.Problem> problems = session.validate();
			Set<String> added = keys(problems);
			added.removeAll(before);
			Set<String> expected = Set.of("search_point_unreachable  " + WALL.toShortString(), "slot_no_floor fuse " + HALL_AIR.toShortString(),
					"slot_not_empty fuse " + HALL_FLOOR.toShortString(), "route_point_blocked ground " + WALL.toShortString(),
					"spawn_blocked  " + OUTER_WALL.toShortString(), "vanilla_block minecraft:stone " + stone.toShortString());
			helper.assertValueEqual(added, expected, "the problems put in");

			MapMarkupPayload payload = session.payload();
			helper.assertValueEqual(payload.problems().size(), problems.size(), "the overlay shows every problem");
			helper.assertTrue(payload.problems().stream().anyMatch(problem -> problem.key().equals("commands.polnoch.map.problem.slot_no_floor")
					&& problem.pos().equals(session.origin().offset(HALL_AIR))), "where it is in the world: " + payload.problems());

			// Sneaking with the marker on the wall takes the search point away first (the nearest, found first), then the route's.
			MapEditor.mark(player, session.origin().offset(WALL), true);
			helper.assertTrue(!session.markup().searchPoints().contains(WALL), "the search point is gone");
			helper.assertTrue(session.markup().routes().get("ground").contains(WALL), "the route keeps its point for now");
			MapEditor.mark(player, session.origin().offset(WALL), true);
			helper.assertTrue(!session.markup().routes().get("ground").contains(WALL), "then the point of the route goes");
			helper.assertTrue(session.problems().isEmpty(), "a change forgets the problems until the next validation");
		} finally {
			MapEditor.leave(player);
			TestPlayers.leave(server, player);
		}

		helper.succeed();
	}

	/**
	 * The export: the markup as changed, a block put, a door left open; read back, the package has the new point and
	 * route, the block, the door shut as the map has it, every other block and the room graph as they were — and it opens
	 * in the editor again (what {@code /polnoch map import} does).
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 200)
	public void exportReadsBack(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "editor_export");
		MapTemplate annex = annex(helper);
		Path folder;

		try {
			folder = Files.createTempDirectory("polnoch-export");
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		try {
			EditSession session = open(helper, player, annex);
			ServerLevel level = session.level();
			BlockPos origin = session.origin();
			MapEditor.put(player, session, EditSession.Tool.POINT, "", HALL);
			List<BlockPos> route = List.of(HALL, new BlockPos(8, WhiteAnnex.GROUND_Y, 10), new BlockPos(12, WhiteAnnex.GROUND_Y, 13));
			route.forEach(point -> MapEditor.put(player, session, EditSession.Tool.ROUTE, "hall", point));
			BlockPos built = new BlockPos(12, WhiteAnnex.GROUND_Y, 15);
			level.setBlock(origin.offset(built), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
			BlockState door = level.getBlockState(origin.offset(VESTIBULE_DOOR));
			helper.assertTrue(door.hasProperty(BlockStateProperties.OPEN) && !door.getValue(BlockStateProperties.OPEN), "a shut door at "
					+ VESTIBULE_DOOR.toShortString() + ": " + door);
			level.setBlock(origin.offset(VESTIBULE_DOOR), door.setValue(BlockStateProperties.OPEN, true), Block.UPDATE_CLIENTS);

			session.export(folder);
			MapTemplate read = MapPackage.load(folder);
			helper.assertValueEqual(read.id(), annex.id(), "the id");
			helper.assertValueEqual(List.of(read.sizeX(), read.sizeY(), read.sizeZ()), List.of(annex.sizeX(), annex.sizeY(), annex.sizeZ()), "the size");
			helper.assertValueEqual(read.searchPoints().size(), annex.searchPoints().size() + 1, "one search point more");
			helper.assertTrue(read.searchPoints().contains(HALL), "the new search point");
			helper.assertValueEqual(read.routes().get("hall"), route, "the new route");
			helper.assertValueEqual(read.routes().keySet(), Set.copyOf(session.markup().routes().keySet()), "every route");
			helper.assertValueEqual(read.slots(), annex.slots(), "the slots as they were");
			helper.assertValueEqual(read.spawns(), annex.spawns(), "the spawns as they were");
			helper.assertValueEqual(read.rooms().areas().size(), annex.rooms().areas().size(), "the areas of the room graph");
			helper.assertValueEqual(read.rooms().portals().size(), annex.rooms().portals().size(), "the portals of the room graph");
			helper.assertValueEqual(read.getState(built.getX(), built.getY(), built.getZ()), Blocks.STONE.defaultBlockState(), "the block put");
			helper.assertValueEqual(read.getState(VESTIBULE_DOOR.getX(), VESTIBULE_DOOR.getY(), VESTIBULE_DOOR.getZ()), door, "the door shut as the map has it");
			List<String> changed = new ArrayList<>();

			for (int y = 0; y < annex.sizeY(); y++) {
				for (int z = 0; z < annex.sizeZ(); z++) {
					for (int x = 0; x < annex.sizeX(); x++) {
						if (!read.getState(x, y, z).equals(annex.getState(x, y, z))) {
							changed.add(x + " " + y + " " + z + ": " + read.getState(x, y, z));
						}
					}
				}
			}

			helper.assertValueEqual(changed, List.of(built.getX() + " " + built.getY() + " " + built.getZ() + ": " + Blocks.STONE.defaultBlockState()),
					"only the block put changed");

			EditSession again = open(helper, player, read);
			helper.assertTrue(again.markup().routes().containsKey("hall") && again.markup().searchPoints().contains(HALL), "the import has the changes");
			helper.assertValueEqual(again.level().getBlockState(again.origin().offset(built)), Blocks.STONE.defaultBlockState(), "and the block");
			Polnoch.LOGGER.info("Map export of {}: {} search points, routes {}, read back and opened again", annex.id(), read.searchPoints().size(),
					read.routes().keySet());
		} catch (IOException e) {
			throw helper.assertionException("the export failed: " + e);
		} finally {
			MapEditor.leave(player);
			TestPlayers.leave(server, player);
		}

		helper.succeed();
	}

	/**
	 * The person's things and place are kept: in the editor they are in creative mode with the marker, in the pavilion
	 * the editor took; {@code leave} brings them home with what they had and frees the pavilion; leaving the server while
	 * editing frees it too, and coming back sends them home.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 200)
	public void leavingBringsThePersonHome(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		TrialManager manager = TrialManager.get(server).orElseThrow(() -> helper.assertionException("no trial manager"));
		ServerPlayer player = TestPlayers.join(server, "editor_home");
		player.getInventory().clearContent();
		player.getInventory().setItem(4, new ItemStack(Items.EMERALD, 3));
		player.setGameMode(GameType.SURVIVAL);
		Level home = player.level();
		int free = manager.instances().free();

		EditSession session = open(helper, player, annex(helper));
		helper.assertTrue(player.level() == session.level(), "the person is in the pavilion");
		helper.assertValueEqual(player.gameMode(), GameType.CREATIVE, "in creative mode");
		helper.assertTrue(player.getMainHandItem().is(PolnochItems.DEBUG_MARKER), "with the marker in hand");
		helper.assertValueEqual(manager.instances().free(), free - 1, "the editor took a pavilion");
		helper.assertTrue(MapEditor.leave(player), "leave");
		helper.assertTrue(player.level() == home, "back home");
		helper.assertValueEqual(player.gameMode(), GameType.SURVIVAL, "in the old game mode");
		helper.assertValueEqual(player.getInventory().getItem(4).getCount(), 3, "with the emeralds");
		helper.assertTrue(!carries(player, PolnochItems.DEBUG_MARKER), "without the marker");
		helper.assertValueEqual(manager.instances().free(), free, "the pavilion is free");
		helper.assertTrue(MapEditor.session(player).isEmpty() && !MapEditor.leave(player), "no editor any more");

		open(helper, player, annex(helper));
		TestPlayers.leave(server, player);
		helper.assertValueEqual(manager.instances().free(), free, "leaving the server frees the pavilion");
		ServerPlayer back = TestPlayers.join(server, "editor_home");

		try {
			helper.assertTrue(back.level().dimension().equals(home.dimension()), "coming back, the person is home: " + back.level().dimension());
			helper.assertValueEqual(back.getInventory().getItem(4).getCount(), 3, "with the emeralds");
			helper.assertValueEqual(back.gameMode(), GameType.SURVIVAL, "in the old game mode");
		} finally {
			TestPlayers.leave(server, back);
		}

		helper.succeed();
	}

	private static MapTemplate annex(GameTestHelper helper) {
		return TrialMaps.get(WhiteAnnex.ID).orElseThrow(() -> helper.assertionException("no annex"));
	}

	/** Opens a map for the person, placed at once. */
	private static EditSession open(GameTestHelper helper, ServerPlayer player, MapTemplate template) {
		try {
			EditSession session = MapEditor.open(player, template, true);
			helper.assertTrue(session.ready(), "the map " + template.id() + " stands");
			return session;
		} catch (TrialException e) {
			throw helper.assertionException("the editor did not open " + template.id() + ": " + e.component().getString());
		}
	}

	private static boolean carries(ServerPlayer player, Item item) {
		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			if (player.getInventory().getItem(slot).is(item)) {
				return true;
			}
		}

		return false;
	}

	/** Problems as text: kind, name, position. */
	private static Set<String> keys(List<MapValidator.Problem> problems) {
		return problems.stream().map(problem -> problem.kind() + " " + problem.name() + " " + problem.pos().toShortString())
				.collect(Collectors.toCollection(HashSet::new));
	}
}
