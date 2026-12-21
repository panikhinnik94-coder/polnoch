package dev.polnoch.test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.archive.MobileShelfBlock;
import dev.polnoch.archive.ParquetBlock;
import dev.polnoch.archive.PostStationBlock;
import dev.polnoch.archive.ReadingLampBlock;
import dev.polnoch.archive.StackShelfBlock;
import dev.polnoch.core.TickBudget;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.BehaviorNode;
import dev.polnoch.enemy.BehaviorTree;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.SilenceArchive;
import dev.polnoch.objective.CaseFile;
import dev.polnoch.objective.CatalogTask;
import dev.polnoch.objective.PostTask;
import dev.polnoch.objective.ShelvesTask;
import dev.polnoch.objective.StageDefinition;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.objective.TaskType;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.MobileStacks;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundArchive;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.Traps;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialResults;

/**
 * Stage 17, «Архив «Тишина» и Библиотекарша»: the archive and its host. The trial and its map by the numbers; the chain of
 * the scenario (the cards open the vault, the files the dispatch, the last capsule the service stairs, then hall after hall
 * goes dark); the puzzle of the shelf marks; the mobile stacks that roll loudly and crush nobody; the scale of silence that
 * calls the Librarian from anywhere; the boards that creak; the racks that come down and leave a way round; her books; her
 * blindness; the post that sends one file at a time and gives back the lost ones. The bots play the archive to its end on
 * three seeds (three layouts of the files), everyone walks their routes, and the tick keeps its budget with four players.
 */
public class ArchiveGameTests {
	static final String ENVIRONMENT = "polnoch-test:archive";
	/** The Librarian's and the longer rounds: a batch of their own, a round takes one of the eight pavilions. */
	static final String LIBRARIAN = "polnoch-test:archive_librarian";
	/** The long runs (the bots, the walks, the tick budget). */
	static final String BOTS = "polnoch-test:archive_bots";
	static final Identifier ARCHIVE = SilenceArchive.ID;
	static final String ROOM = "map.polnoch.silence_archive.room.";
	/** The test's own Librarian: a book every 5 seconds (data/polnoch-test). */
	static final Identifier BOOKKEEPER = Identifier.fromNamespaceAndPath("polnoch-test", "bookkeeper");
	private static final int L = SilenceArchive.LOWER_Y;
	private static final int M = SilenceArchive.MIDDLE_Y;
	private static final int U = SilenceArchive.UPPER_Y;
	private static final List<BlockPos> EXITS = List.of(new BlockPos(103, U, 63), new BlockPos(104, U, 63), new BlockPos(105, U, 63), new BlockPos(104, U, 62));
	private static final List<String> STATIONS = List.of("post_a", "post_b", "post_d");
	private static final List<String> SEALED = List.of("gate_vault", "gate_stack", "gate_post_1", "gate_post_2", "gate_sorting", "service_door");
	/** Cells of the map: the reading hall, the main stacks, the post hall, behind the exit. */
	private static final BlockPos HALL = new BlockPos(30, M, 25);
	private static final BlockPos STACKS = new BlockPos(32, L, 9);
	private static final BlockPos POST_HALL = new BlockPos(99, L, 43);
	private static final BlockPos TUNNEL = new BlockPos(104, U, 60);
	private static final int BUDGET_TICKS = 600;
	/** Times a bot turns a wheel for one file at most: the script moves the bays, an archivist in the aisle stops them. */
	private static final int WHEEL_TRIES = 30;
	/** The archive as the night runs play it. */
	static final BotGameTests.Course COURSE = new BotGameTests.Course(ARCHIVE, ROOM, "service_door", List.of("lamp_c_1"), 4, count -> 4 + count,
			bot -> EXITS.get(bot % EXITS.size()), (round, bots, course) -> plan(round, bots));

	/** «Подземное книгохранилище, лабиринт стеллажей… читальный зал, каталожная, пневмопочта»: the shipped trial, its host, its map. */
	@GameTest(environment = ENVIRONMENT)
	public void archiveContentLoads(GameTestHelper helper) {
		helper.assertTrue(ContentManager.lastReport().problems().isEmpty(), "content errors: " + ContentManager.lastReport().problems());
		TrialDefinition archive = archive(helper);
		helper.assertValueEqual(archive.stages().stream().map(StageDefinition::id).toList(), List.of("catalogue", "files", "post", "closing"),
				"«Каталог», «Дела», «Пневмопочта», «Закрытие»");
		helper.assertValueEqual(archive.allTasks().stream().map(TaskDefinition::type).toList(),
				List.of(TaskType.CATALOG, TaskType.SHELVES, TaskType.POST, TaskType.ESCAPE), "the tasks of the archive");
		helper.assertTrue(!archive.debug(), "the archive is a trial for players");
		helper.assertValueEqual(archive.power().stream().map(TrialDefinition.PowerSection::id).toList(), List.of("reading", "catalogue", "vault", "dispatch"),
				"a power section for every department: «свет гаснет зал за залом»");
		helper.assertTrue(archive.enemies().stream().map(TrialDefinition.EnemySpawn::type).collect(Collectors.toSet())
				.equals(Set.of(EnemyDefinition.ORDERLY, EnemyDefinition.LISTENER)), "orderlies and a listener; the script brings the Librarian");
		helper.assertTrue(archive.enemies().stream().filter(spawn -> spawn.type().equals(EnemyDefinition.ORDERLY))
				.allMatch(spawn -> spawn.look().equals(Optional.of("silence"))), "the orderlies of the archive are its archivists");

		EnemyDefinition librarian = ContentManager.ENEMY.get(EnemyDefinition.LIBRARIAN).orElseThrow(() -> helper.assertionException("the Librarian is not loaded"));
		helper.assertValueEqual(librarian.body(), EnemyDefinition.LIBRARIAN, "her own body");
		helper.assertValueEqual(librarian.senses().sightMultiplier(), 0.0, "«Библиотекарша слепа»");
		helper.assertTrue(librarian.behavior().hearsSilence(), "«каждый звук сверх порога притягивает её»");
		helper.assertTrue(!librarian.behavior().shouts(), "she raises no alarm: it is quiet here");
		helper.assertTrue(librarian.senses().voiceMultiplier() > 1.0, "«главные враги — голос в чате…»: " + librarian.senses());
		BehaviorTree tree = ContentManager.BEHAVIOR_TREE.get(librarian.tree()).orElseThrow(() -> helper.assertionException("no tree " + librarian.tree()));
		helper.assertTrue(tree.leafTypes().contains(BehaviorNode.Type.SCATTER), "«раскидывает книги-шумелки»: " + tree.leafTypes());

		MapTemplate map = archive.mapTemplate();
		helper.assertValueEqual(map.id(), ARCHIVE, "the map of the archive");
		helper.assertTrue(map.sizeX() >= 110 && map.sizeZ() >= 60, "the size of the archive: " + map.sizeX() + " x " + map.sizeZ());
		List<MapZone> rooms = map.zones().values().stream().filter(zone -> zone.id().startsWith(MapTemplate.ROOM_PREFIX)).toList();
		helper.assertTrue(rooms.size() >= 80, "some ninety rooms, got " + rooms.size());
		helper.assertValueEqual(rooms.stream().map(zone -> zone.min().getY()).collect(Collectors.toSet()), Set.of(L, M, U), "three levels");

		int boards = 0;
		int parquet = 0;
		int cracked = 0;
		int lamps = 0;
		int burning = 0;
		int mobile = 0;
		int stations = 0;
		int vanilla = 0;
		Set<String> numbers = new HashSet<>();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);
					boards += ParquetBlock.creaks(state) ? 1 : 0;
					parquet += state.is(PolnochBlocks.PARQUET) ? 1 : 0;
					cracked += state.is(PolnochBlocks.STACK_SHELF) && state.getValue(StackShelfBlock.CRACKED) ? 1 : 0;
					lamps += state.getBlock() instanceof ReadingLampBlock ? 1 : 0;
					burning += state.getBlock() instanceof ReadingLampBlock && state.getValue(ReadingLampBlock.LIT) ? 1 : 0;
					mobile += state.is(PolnochBlocks.MOBILE_SHELF) ? 1 : 0;
					stations += state.getBlock() instanceof PostStationBlock ? 1 : 0;
					vanilla += !state.isAir() && "minecraft".equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace())
							&& !state.is(Blocks.LEVER) && !state.is(Blocks.LECTERN) ? 1 : 0;

					if (state.is(PolnochBlocks.ROOM_NUMBER)) {
						numbers.add(state.getValue(dev.polnoch.institute.RoomNumberBlock.DEPT).getSerializedName() + "-"
								+ state.getValue(dev.polnoch.institute.RoomNumberBlock.NUMBER));
					}
				}
			}
		}

		helper.assertTrue(boards >= 200 && boards * 4 < parquet, "creaky boards here and there in the parquet: " + boards + " of " + parquet);
		helper.assertTrue(cracked >= 8, "cracked racks: " + cracked);
		helper.assertTrue(lamps >= 20, "the reading lamps: " + lamps);
		helper.assertValueEqual(burning, 9, "«читальные лампы создают островки света»: some of them burn from the start");
		helper.assertTrue(mobile >= 100, "the mobile stacks: " + mobile);
		helper.assertValueEqual(stations, 6, "three stations of the post, two blocks each");
		helper.assertValueEqual(vanilla, 0, "built of the zone set: no vanilla block but the levers and the lecterns");
		helper.assertTrue(numbers.size() >= 50 && numbers.containsAll(Set.of("a-1", "b-1", "c-1", "d-1")), "the number plates of the rooms: " + numbers);

		for (String object : List.of("gate_vault", "gate_stack", "gate_post_1", "gate_post_2", "gate_sorting", "service_door", "post_a", "post_b", "post_d",
				"breaker_a", "breaker_b", "breaker_c", "breaker_d", "note_1", "note_4", "evac_a", "evac_b2", "evac_d", "lamp_a_1", "lamp_d_1", "librarian_hunt_1",
				"collapse_1", "collapse_8", "drawer_1_1", "drawer_3_5")) {
			helper.assertTrue(map.object(object).isPresent(), "object " + object + " is missing in the archive");
		}

		for (String route : List.of("librarian_den", "librarian_stacks", "librarian_halls", "librarian_post", "a_reading", "b_catalog", "c_stacks", "d_dispatch")) {
			helper.assertTrue(map.route(route).map(points -> points.size() >= 8).orElse(false), "a route " + route);
		}

		helper.assertValueEqual(map.slots().getOrDefault("slip", List.of()).size(), 10, "ten places of the request slips: four of them by the seed");
		helper.assertValueEqual(CaseFile.bays(map).size(), 3, "three bays of the mobile stacks");
		helper.assertTrue(map.zone("exit").isPresent(), "the exit");
		helper.assertValueEqual(map.roomAt(3, M, 31), Optional.of(ROOM + "vestibule"), "the spawn is in the vestibule");
		helper.assertValueEqual(map.roomAt(30, M, 25), Optional.of(ROOM + "reading_hall"), "the reading hall");
		helper.assertValueEqual(map.roomAt(62, M, 28), Optional.of(ROOM + "catalog_hall"), "the catalogue hall");
		helper.assertValueEqual(map.roomAt(99, L, 45), Optional.of(ROOM + "post_hall"), "the hall of the post");
		helper.assertValueEqual(map.departmentAt(30, M, 25), Optional.of("a"), "the reading hall is А");
		helper.assertValueEqual(map.departmentAt(62, M, 28), Optional.of("b"), "the catalogue is Б");
		helper.assertValueEqual(map.departmentAt(32, L, 9), Optional.of("c"), "the vault is В");
		helper.assertValueEqual(map.departmentAt(99, L, 45), Optional.of("d"), "the dispatch is Г");

		// «Минимум 3 варианта раскладки»: the files of three seeds stand in other drawers and other aisles.
		List<List<CaseFile>> layouts = List.of(CaseFile.of(map, 17101L, 4), CaseFile.of(map, 17102L, 4), CaseFile.of(map, 17104L, 4));

		for (List<CaseFile> files : layouts) {
			helper.assertValueEqual(files.size(), 4, "four files");
			helper.assertValueEqual(files.stream().map(CaseFile::drawer).distinct().count(), 4L, "each card in a drawer of its own: " + files);
			helper.assertValueEqual(files.stream().map(file -> file.bay() + ":" + file.aisle()).distinct().count(), 4L, "each file in an aisle of its own: " + files);
			helper.assertValueEqual(files.stream().map(CaseFile::mark).distinct().count(), 4L, "each mark once: " + files);
		}

		helper.assertValueEqual(layouts.stream().distinct().count(), 3L, "three seeds, three layouts");
		helper.succeed();
	}

	/**
	 * The chain of the scenario: the vault, the dispatch and the service stairs are sealed and the building is dark; the cards
	 * give the light of three departments and open the stairs down; the files open the dispatch; the last capsule opens the
	 * service stairs, the scale does not fall to nothing any more, and hall after hall goes dark while racks come down.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 4000)
	public void zonesOpenInOrder(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_zones");
		Round round = start(helper, List.of(player), RoundOptions.instant(17001L));

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " silence " + round.silence() + " collapsed " + round.archive().collapsed())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(round.place(SliceGameTests.participant(round, player)), ROOM + "vestibule", "the round starts in the vestibule");

					for (String door : SEALED) {
						helper.assertValueEqual(Doors.lock(round.level(), object(round, door)), Optional.of(DoorLock.SEALED), door + " is sealed: the script opens it");
					}

					for (String section : List.of("reading", "catalogue", "vault", "dispatch")) {
						helper.assertTrue(!round.power().lit(section), section + " is dark");
					}

					helper.assertTrue(round.archive().active(), "the archive of the round");
					helper.assertTrue(walk(round, HALL, STACKS).isEmpty(), "nobody walks into the vault before the cards");
					helper.assertTrue(walk(round, HALL, new BlockPos(62, M, 28)).isPresent(), "the catalogue is open");
					helper.assertTrue(round.objectives().filesInStacks().isEmpty(), "no file is named before the cards");
					helper.assertTrue(round.objectives().completeTask("cards"), "the cards are found");
				})
				.then("the vault is open", () -> open(round, "gate_vault") && open(round, "gate_stack") && round.power().lit("vault"), () -> {
					helper.assertTrue(round.power().lit("reading") && round.power().lit("catalogue") && SliceGameTests.lit(round, "lamp_c_1"), "the lamps are lit");
					helper.assertTrue(!round.power().lit("dispatch"), "the dispatch is still dark");
					helper.assertTrue(way(round, HALL, STACKS).isPresent(), "the vault is open");
					List<CaseFile> files = round.objectives().filesInStacks();
					helper.assertValueEqual(files.size(), 4, "four files in the stacks");

					for (CaseFile file : files) {
						BlockState shelf = round.level().getBlockState(object(round, "files#" + file.number()));
						helper.assertTrue(shelf.is(PolnochBlocks.MOBILE_SHELF) && shelf.getValue(MobileShelfBlock.CASE) != MobileShelfBlock.CaseSide.NONE,
								"the red tag of the file " + file.mark() + ": " + shelf);
					}

					helper.assertTrue(walk(round, STACKS, POST_HALL).isEmpty(), "the dispatch is shut");
					round.objectives().completeCurrentStage();
				})
				.then("the dispatch is open", () -> open(round, "gate_post_1") && open(round, "gate_sorting") && round.power().lit("dispatch"), () -> {
					helper.assertTrue(way(round, STACKS, POST_HALL).isPresent(), "the dispatch is open");
					helper.assertValueEqual(SliceGameTests.darkLamps(round), List.of(), "every lamp of the archive burns: the four sections are on");
					helper.assertTrue(round.objectives().postReady("send"), "there is pressure in the line");

					for (String station : STATIONS) {
						helper.assertTrue(round.level().getBlockState(object(round, station)).getValue(PostStationBlock.READY), "the green lamp of " + station);
					}

					helper.assertTrue(walk(round, POST_HALL, TUNNEL).isEmpty(), "the service stairs are shut");
					helper.assertValueEqual(round.archive().collapsed(), 0, "every rack stands");
					round.objectives().completeCurrentStage();
				})
				.then("the service stairs are open", () -> open(round, "service_door") && !round.power().lit("reading"), () -> {
					helper.assertTrue(walk(round, POST_HALL, TUNNEL).isPresent(), "out by the service stairs");
					helper.assertTrue(round.silence() >= 0.3, "she hears every step now: " + round.silence());
					helper.assertTrue(SliceGameTests.darkLamps(round).contains(new BlockPos(29, SilenceArchive.UPPER_Y + 3, 25)), "the big lamps of the reading hall go out first");
					helper.assertTrue(round.power().lit("catalogue") && round.power().lit("vault"), "hall after hall, not all at once");
				})
				.then("the catalogue is dark", () -> !round.power().lit("catalogue"), () -> helper.assertTrue(round.power().lit("vault"), "the vault still has light"))
				.then("the vault is dark", () -> !round.power().lit("vault"), () -> {
					helper.assertTrue(round.power().lit("dispatch"), "the dispatch goes last");
					helper.assertTrue(round.archive().collapsed() >= 1, "a rack came down");
				})
				.then("the dispatch is dark", () -> !round.power().lit("dispatch"), () -> {
					helper.assertTrue(round.archive().collapsed() >= 2, "racks came down: " + round.archive().collapsed());
					helper.assertTrue(walk(round, STACKS, TUNNEL).isPresent(), "the way out of the vault is still open");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «По шифрам из записок найти в каталоге 4 карточки (головоломка)»: a slip gives a mark; the year is the cabinet, the
	 * letter the drawer; a wrong drawer bangs, the right one stays open; four cards do the task, and the drawers say again
	 * where the files are.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void cardsByTheMarks(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_cards");
		Round round = start(helper, List.of(player), RoundOptions.instant(17002L));

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					CatalogTask catalog = (CatalogTask) round.objectives().task("cards").orElseThrow();
					List<CaseFile> files = round.objectives().caseFiles("cards");
					List<BlockPos> slips = round.objectives().pickupPositions("cards");
					List<BlockPos> places = round.map().slots().get("slip").stream().map(round::toWorld).toList();
					helper.assertValueEqual(files.size(), 4, "four files");
					helper.assertValueEqual(slips.size(), 4, "four request slips");
					helper.assertTrue(places.containsAll(slips), "the slips lie at their places");
					helper.assertValueEqual(files, CaseFile.of(round.map(), round.seed(), 4), "the seed alone gives the files");
					round.onUseBlock(player, object(round, files.getFirst().drawer()));
					helper.assertValueEqual(catalog.slams(), 0, "without a mark a drawer has nothing to say");
					helper.assertValueEqual(catalog.progress(), 0, "and nothing is found by chance");

					for (BlockPos slip : slips) {
						helper.assertValueEqual(round.onUseBlock(player, slip), UseResult.CONSUME, "a slip is read");
						helper.assertTrue(round.level().getBlockState(slip).isAir(), "and taken off the table");
					}

					helper.assertValueEqual(round.objectives().wantedCards("cards").size(), 4, "four marks to look for");

					for (CaseFile file : files) {
						// The puzzle can be solved by the plates: the year is one of the cabinet's, the letter one of the drawer's.
						String[] years = CaseFile.years(file.drawer()).getString().split("–");
						String[] letters = CaseFile.letters(file.drawer()).getString().split("–");
						helper.assertTrue(file.year() >= Integer.parseInt(years[0]) && file.year() <= Integer.parseInt(years[1]), file.mark() + " is of " + file.drawer());
						helper.assertTrue(file.letter().compareTo(letters[0]) >= 0 && file.letter().compareTo(letters[1]) <= 0, file.mark() + " by " + file.drawer());
					}

					Set<String> right = files.stream().map(CaseFile::drawer).collect(Collectors.toSet());
					String wrong = round.map().objects().keySet().stream().filter(name -> CaseFile.DRAWER.matcher(name).matches() && !right.contains(name)).sorted()
							.findFirst().orElseThrow();
					long since = round.noiseCount();
					round.onUseBlock(player, object(round, wrong));
					helper.assertValueEqual(catalog.slams(), 1, "the wrong drawer bangs");
					helper.assertTrue(heard(round, since, NoiseKind.DRAWER) == 1, "and is heard");
					helper.assertValueEqual(catalog.progress(), 0, "no card there");
					since = round.noiseCount();

					for (int i = 0; i < files.size(); i++) {
						BlockPos drawer = object(round, files.get(i).drawer());
						helper.assertTrue(!round.level().getBlockState(drawer).getValue(BlockStateProperties.OPEN), "a drawer is shut before its card is found");
						round.onUseBlock(player, drawer);
						helper.assertTrue(catalog.found(files.get(i)) && round.level().getBlockState(drawer).getValue(BlockStateProperties.OPEN), "the card of "
								+ files.get(i).mark() + " is in " + files.get(i).drawer());
					}

					helper.assertTrue(heard(round, since, NoiseKind.DRAWER) == 0, "the right drawers do not bang");
				})
				.then("the cards are found", () -> round.isTaskDone("cards"), () -> {
					helper.assertValueEqual(round.onUseBlock(player, object(round, "drawer_1_1")), UseResult.CONSUME, "a drawer says again where the files are");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Передвижные стеллажи перекрывают проходы… двигаются громко»: a wheel held, the carriages roll with a howl, the aisle
	 * of the file opens and the one that stood open is shut; the file goes with its carriage and is taken out of the open
	 * aisle only. A carriage stops at a body and rolls back — nobody is crushed, nobody shut in —, a thing on the floor is
	 * pushed out in front of the bay.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void stacksRollAndCrushNobody(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_stacks");
		Round round = start(helper, List.of(player), RoundOptions.instant(17003L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<CaseFile> wanted = new AtomicReference<>();
		AtomicReference<BlockPos> before = new AtomicReference<>();
		AtomicReference<BlockPos> held = new AtomicReference<>();
		AtomicLong since = new AtomicLong();
		AtomicInteger at = new AtomicInteger();
		Supplier<MobileStacks> stacks = () -> round.archive().stacks();

		new Scenario(helper)
				.diagnostics(() -> round + " file " + wanted.get() + " open " + (wanted.get() == null ? "-" : stacks.get().openAisle(wanted.get().bay()) + " still "
						+ stacks.get().still(wanted.get().bay())) + " blocked " + stacks.get().blocked() + " player " + player.blockPosition())
				.everyTick(() -> {
					player.setOnGround(true);

					if (held.get() != null) {
						// The use button held: the client sends it again and again.
						interactions.use(player, new InteractionTarget.OfBlock(held.get()));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(stacks.get().bays(), List.of(1, 2, 3), "three bays");
					helper.assertValueEqual(stacks.get().rows(1), 3, "three carriages in five blocks");
					round.objectives().completeTask("cards");
				})
				.then("the files are named", () -> round.objectives().filesInStacks().size() == 4, () -> {
					CaseFile file = round.objectives().filesInStacks().getFirst();
					wanted.set(file);
					before.set(object(round, "files#" + file.number()));
					ShelvesTask task = (ShelvesTask) round.objectives().task("files").orElseThrow();
					helper.assertTrue(!stacks.get().open(file), "the aisle of a file is shut at the start");
					round.onUseBlock(player, before.get());
					helper.assertValueEqual(task.progress(), 0, "nothing to take through a shut aisle");
					// The wheel of the file's row at the south end of the bay, by hand.
					int bay = file.bay();
					int row = stacks.get().openAisle(bay) < file.aisle() ? file.aisle() : file.aisle() + 1;
					BlockPos wheel = stacks.get().wheelAt(bay, row, Direction.SOUTH);
					player.snapTo(wheel.getX() + 0.5, round.toWorld(new BlockPos(0, L, 0)).getY(), wheel.getZ() + 1.5, 180.0F, 0.0F);
					player.setOnGround(true);
					since.set(round.noiseCount());
					helper.assertValueEqual(interactions.use(player, new InteractionTarget.OfBlock(wheel)), UseResult.CONSUME, "the wheel is turned by hand");
					held.set(wheel);
				})
				.then("the wheel is turned", () -> !stacks.get().still(wanted.get().bay()), () -> {
					held.set(null);
					interactions.release(player);
				})
				.then("the aisle is open", () -> stacks.get().open(wanted.get()), () -> {
					CaseFile file = wanted.get();
					helper.assertTrue(heard(round, since.get(), NoiseKind.STACKS) >= 2, "the carriages howl on their rails");
					Vec3 howl = last(round, since.get(), NoiseKind.STACKS).orElseThrow().pos();
					helper.assertTrue(howl.z > round.toWorld(CaseFile.bays(round.map()).get(file.bay()).max()).getZ() + 1, "heard from the wheel, not from the aisle: " + howl);
					BlockPos now = object(round, "files#" + file.number());
					helper.assertTrue(round.level().getBlockState(now).getValue(MobileShelfBlock.CASE) != MobileShelfBlock.CaseSide.NONE, "the file went with its carriage: " + now);
					BlockPos cell = stacks.get().aisleCell(file.bay(), file.aisle(), now.getZ());
					helper.assertTrue(round.level().getBlockState(cell).isAir() && round.level().getBlockState(cell.east()).isAir(), "an aisle two blocks wide at " + cell);
					// Into the aisle, by the file; and somebody turns another wheel.
					player.snapTo(Vec3.atBottomCenterOf(cell));
					ItemEntity bottle = new ItemEntity(round.level(), cell.getX() + 1.5, cell.getY() + 0.1, cell.getZ() + 0.5, new ItemStack(PolnochItems.BOTTLE));
					bottle.setDeltaMovement(Vec3.ZERO);
					round.level().addFreshEntity(bottle);
					int other = file.aisle() == stacks.get().rows(file.bay()) ? 0 : stacks.get().rows(file.bay());
					helper.assertTrue(stacks.get().open(file.bay(), other, Optional.empty()), "somebody turns another wheel of the bay");
					at.set(stacks.get().blocked());
				})
				.then("a carriage stopped at a body", () -> stacks.get().blocked() > at.get(), () ->
						helper.assertTrue(round.level().noCollision(player, player.getBoundingBox()), "nobody is crushed: " + player.position()))
				.then("it rolled back or waits", () -> round.playTicks() % 20 == 0, () -> {
					helper.assertTrue(round.level().noCollision(player, player.getBoundingBox()), "nobody is shut in a shelf");
					BlockPos feet = player.blockPosition();
					int z = feet.getZ();
					BlockPos end = new BlockPos(feet.getX(), feet.getY(), round.toWorld(new BlockPos(0, 0, 27)).getZ());

					for (; z <= end.getZ(); z++) {
						helper.assertTrue(round.level().getBlockState(new BlockPos(feet.getX(), feet.getY(), z)).isAir(), "the way out of the aisle is free at z " + z);
					}
				})
				.then("the bay stands", () -> stacks.get().still(wanted.get().bay()), () -> {
					CaseFile file = wanted.get();

					if (!stacks.get().open(file)) {
						// The other way was free first: the aisle is opened again with nobody in it.
						SliceGameTests.stand(player, round, 60, L, 28);
						helper.assertTrue(stacks.get().open(file.bay(), file.aisle(), Optional.empty()), "opened again");
					}
				})
				.then("open again", () -> stacks.get().open(wanted.get()), () -> {
					CaseFile file = wanted.get();
					BlockPos now = object(round, "files#" + file.number());
					player.snapTo(Vec3.atBottomCenterOf(stacks.get().aisleCell(file.bay(), file.aisle(), now.getZ())));
					helper.assertValueEqual(round.onUseBlock(player, now), UseResult.CONSUME, "the file is taken");
					helper.assertValueEqual(count(player), 1, "a file with a red tag in the pocket");
					helper.assertValueEqual(round.level().getBlockState(now).getValue(MobileShelfBlock.CASE), MobileShelfBlock.CaseSide.NONE, "its place is empty");
					helper.assertValueEqual(round.objectives().filesInStacks().size(), 3, "three are left");
					SliceGameTests.stand(player, round, 60, L, 28);
					int other = file.aisle() == stacks.get().rows(file.bay()) ? 0 : stacks.get().rows(file.bay());
					helper.assertTrue(stacks.get().open(file.bay(), other, Optional.empty()), "the bay is moved with nobody in it");
				})
				.then("the bay moved", () -> stacks.get().still(wanted.get().bay()) && !stacks.get().open(wanted.get()), () -> {
					MapZone bay = CaseFile.bays(round.map()).get(wanted.get().bay());
					AABB inside = new AABB(Vec3.atLowerCornerOf(round.toWorld(bay.min())), Vec3.atLowerCornerOf(round.toWorld(bay.max()).offset(1, 1, 1)));
					helper.assertTrue(round.level().getEntitiesOfClass(ItemEntity.class, inside, item -> item.getItem().is(PolnochItems.BOTTLE)
							&& !round.level().getBlockState(item.blockPosition()).isAir()).isEmpty(), "nothing is lost inside a carriage");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * An archivist who came into an aisle for a noise leaves it when the rails howl: the carriages wait for him, they do not
	 * roll back as they do from a player. One who cannot leave is shoved out in the end: no enemy shuts the stacks for good.
	 */
	@GameTest(environment = LIBRARIAN, maxTicks = 3000)
	public void archivistsMakeWay(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_way");
		Round round = start(helper, List.of(player), RoundOptions.instant(17015L));
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicReference<EnemyBrain> stuck = new AtomicReference<>();
		AtomicInteger wanted = new AtomicInteger();
		AtomicInteger turned = new AtomicInteger();
		int bay = 2;

		new Scenario(helper)
				.diagnostics(() -> round + " open " + round.archive().stacks().openAisle(bay) + " wanted " + wanted.get() + " still " + round.archive().stacks().still(bay)
						+ " blocked " + round.archive().stacks().blocked() + " orderly " + shown(round, orderly.get()))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("cards");
					calm(round);
					SliceGameTests.stand(player, round, 5, U, 24);
					MobileStacks stacks = round.archive().stacks();
					Vec3 aisle = Vec3.atBottomCenterOf(stacks.aisleCell(bay, stacks.openAisle(bay), round.toWorld(new BlockPos(0, L, 19)).getZ()));
					wanted.set(stacks.openAisle(bay) == 0 ? stacks.rows(bay) : 0);
					orderly.set(round.enemies().spawn(EnemyDefinition.ORDERLY, route(round, "c_west"), aisle, 0.0F)
							.orElseThrow(() -> helper.assertionException("no orderly")));
					round.noise(aisle, NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
				})
				.then("he looks into the noise", () -> orderly.get().state() != EnemyState.PATROL, () -> {
					helper.assertTrue(round.archive().stacks().open(bay, wanted.get(), Optional.empty()), "a wheel of the bay he stands in is turned");
					turned.set(round.playTicks());
				})
				.then("the bay stands", () -> round.archive().stacks().still(bay), () -> {
					helper.assertValueEqual(round.archive().stacks().openAisle(bay), wanted.get(), "the other aisle is open");
					helper.assertValueEqual(round.archive().stacks().blocked(), 0, "it did not roll back");
					helper.assertTrue(round.playTicks() - turned.get() < MobileStacks.WAIT_TICKS, "he left by himself: " + (round.playTicks() - turned.get()));
					helper.assertTrue(!orderly.get().stunned() && round.level().noCollision(orderly.get().mob(), orderly.get().mob().getBoundingBox()),
							"he is not in a shelf: " + orderly.get().mob().position());
					// Another one lies stunned in the aisle that is open now: he cannot leave.
					MobileStacks stacks = round.archive().stacks();
					Vec3 aisle = Vec3.atBottomCenterOf(stacks.aisleCell(bay, wanted.get(), round.toWorld(new BlockPos(0, L, 19)).getZ()));
					stuck.set(round.enemies().spawn(EnemyDefinition.ORDERLY, route(round, "c_west"), aisle, 0.0F)
							.orElseThrow(() -> helper.assertionException("no orderly")));
					stuck.get().stun(2000);
					wanted.set(wanted.get() == 0 ? stacks.rows(bay) : 0);
					turned.set(round.playTicks());
					helper.assertTrue(stacks.open(bay, wanted.get(), Optional.empty()), "the wheel is turned again");
				})
				.then("the bay stands again", () -> round.archive().stacks().still(bay), () -> {
					helper.assertValueEqual(round.archive().stacks().openAisle(bay), wanted.get(), "an enemy does not shut the stacks for good");
					helper.assertTrue(round.playTicks() - turned.get() >= MobileStacks.WAIT_TICKS, "they waited for him first");
					MapZone zone = CaseFile.bays(round.map()).get(bay);
					double z = stuck.get().mob().getZ();
					helper.assertTrue(z < round.toWorld(zone.min()).getZ() || z > round.toWorld(zone.max()).getZ() + 1, "he is shoved out of the bay: "
							+ stuck.get().mob().position());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Инвентаризация»: the script moves every bay by itself, again and again, until the files are out. */
	@GameTest(environment = LIBRARIAN, maxTicks = 6000)
	public void theInventoryMovesTheStacks(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_inventory");
		Round round = start(helper, List.of(player), RoundOptions.instant(17004L));

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " turns " + round.archive().stacks().turns())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("cards");
				})
				.then("all three bays moved", () -> round.archive().stacks().turns() >= 3, () ->
						helper.assertTrue(round.playTicks() > 2400, "not before the team has had its time: " + round.playTicks()))
				.then("and stand again", () -> round.archive().stacks().bays().stream().allMatch(round.archive().stacks()::still), () -> {
					helper.assertValueEqual(round.objectives().filesInStacks().size(), 4, "the files are still there");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «На всю карту «шкала тишины»: каждый звук сверх порога притягивает её»: a quiet step does not move the scale, plain
	 * steps lift it to its half and no higher, a loud noise fills it, of the noises of a moment the loudest counts, left
	 * alone it falls. Full, it sends an archivist while she is not there, and then her — from the vault to the reading hall
	 * two levels up.
	 */
	@GameTest(environment = LIBRARIAN, maxTicks = 6000)
	public void theSilenceCallsHer(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_silence");
		Round round = start(helper, List.of(player), RoundOptions.instant(17005L));
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicReference<EnemyBrain> librarian = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicBoolean walking = new AtomicBoolean();
		Vec3 loud = Vec3.atBottomCenterOf(new BlockPos(20, M, 12));

		new Scenario(helper)
				.diagnostics(() -> round + " silence " + round.silence() + " calls " + round.archive().calls() + " orderly " + shown(round, orderly.get())
						+ " librarian " + shown(round, librarian.get()))
				.everyTick(() -> {
					if (walking.get() && round.playTicks() % 5 == 0) {
						round.noise(at(round, loud), NoiseKind.WALK, 6.0, Optional.of(player.getUUID()));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("cards");
					// Out of everybody's way, a level above.
					calm(round);
					SliceGameTests.stand(player, round, 5, U, 24);
					helper.assertValueEqual(round.silence(), 0.0, "silence");
					round.noise(at(round, loud), NoiseKind.CROUCH_STEP, RoundArchive.QUIET_RADIUS, Optional.of(player.getUUID()));
					since.set(round.playTicks());
				})
				.then("a quiet step", () -> round.playTicks() >= since.get() + 3, () -> {
					helper.assertValueEqual(round.silence(), 0.0, "a quiet step does not move the scale");
					round.noise(at(round, loud), NoiseKind.WALK, 12.0, Optional.empty());
					since.set(round.playTicks());
				})
				.then("nobody's noise", () -> round.playTicks() >= since.get() + 3, () -> {
					helper.assertValueEqual(round.silence(), 0.0, "a noise of no player does not either");

					for (int i = 0; i < 4; i++) {
						round.noise(at(round, loud), NoiseKind.WALK, 10.0, Optional.of(player.getUUID()));
					}
				})
				.then("four steps at once", () -> round.silence() > 0.0, () -> {
					double one = RoundArchive.gain(10.0);
					helper.assertTrue(Math.abs(round.silence() - one) < 0.05, "four who walk are no louder than one: " + round.silence() + " for " + one);
				})
				.then("left alone it falls", () -> round.silence() == 0.0, () -> {
					helper.assertValueEqual(RoundArchive.cap(6.0), 0.5, "a plain step is under the threshold");
					walking.set(true);
					since.set(round.playTicks());
				})
				.then("a long walk", () -> round.playTicks() >= since.get() + 600, () -> {
					walking.set(false);
					helper.assertTrue(round.silence() > 0.4 && round.silence() <= 0.5, "plain steps lift the scale to its half: " + round.silence());
				})
				.then("quiet after the walk", () -> round.silence() == 0.0, () -> {
					helper.assertValueEqual(round.archive().calls(), 0, "nobody was called");
					// An archivist on his round in the catalogue, she is not out yet.
					List<BlockPos> catalogue = route(round, "b_catalog");
					orderly.set(round.enemies().spawn(EnemyDefinition.ORDERLY, catalogue, Vec3.atBottomCenterOf(catalogue.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no orderly")));
					round.noise(at(round, loud), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
				})
				.then("the scale called", () -> round.archive().calls() == 1, () -> since.set(round.playTicks()))
				.then("the archivist goes", () -> orderly.get().state() == EnemyState.INVESTIGATE || orderly.get().state() == EnemyState.ALERT, () -> {
					helper.assertTrue(orderly.get().interest().map(point -> point.distanceTo(at(round, loud)) < 3.0).orElse(true), "to where it was loud: "
							+ orderly.get().interest());
					List<BlockPos> den = route(round, "librarian_den");
					librarian.set(round.enemies().spawn(EnemyDefinition.LIBRARIAN, den, Vec3.atBottomCenterOf(den.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no Librarian")));
				})
				.then("quiet again", () -> round.silence() < 0.05 && round.playTicks() > since.get() + RoundArchive.CALL_EVERY, () -> {
					helper.assertTrue(!librarian.get().state().hunting(), "she goes her round in the vault: " + librarian.get().state());
					round.noise(at(round, loud), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
				})
				.then("she is called", () -> round.archive().calls() == 2 && librarian.get().state() == EnemyState.INVESTIGATE, () ->
						helper.assertTrue(librarian.get().interest().map(point -> point.distanceTo(at(round, loud)) < 3.0).orElse(false), "she goes to the last noise: "
								+ librarian.get().interest()))
				.then("she is there", () -> librarian.get().mob().position().distanceTo(at(round, loud)) < 4.0, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Скрипучие доски можно заметить глазом»: a risen board creaks under an upright foot once a step onto it, half as far
	 * under a creeping one, farther under a running one; the plain parquet beside it does not.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void boardsCreak(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_boards");
		Round round = start(helper, List.of(player), RoundOptions.instant(17006L));
		AtomicReference<BlockPos> board = new AtomicReference<>();
		AtomicReference<BlockPos> plain = new AtomicReference<>();
		AtomicLong since = new AtomicLong();
		AtomicInteger at = new AtomicInteger();
		double creak = round.balance().noiseRadius().creak();

		new Scenario(helper)
				.diagnostics(() -> round + " creaks " + round.archive().creaks() + " player " + player.blockPosition() + " board " + board.get())
				.everyTick(() -> player.setOnGround(true))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Set<BlockPos> boards = round.archive().boards();
					board.set(boards.stream().filter(pos -> pos.getY() == round.toWorld(new BlockPos(0, M - 1, 0)).getY()
							&& round.level().getBlockState(pos.above()).isAir() && round.level().getBlockState(pos.east().above()).isAir() && !boards.contains(pos.east())
							&& round.level().getBlockState(pos.east()).is(PolnochBlocks.PARQUET)).min(Comparator.naturalOrder())
							.orElseThrow(() -> helper.assertionException("no creaky board beside a plain one")));
					helper.assertTrue(round.level().getBlockState(board.get()).getValue(ParquetBlock.CREAKY), "a risen board");
					plain.set(board.get().east());
					since.set(round.noiseCount());
					SliceGameTests.place(player, Vec3.atBottomCenterOf(plain.get().above()));
					at.set(round.playTicks());
				})
				.then("on plain parquet", () -> round.playTicks() >= at.get() + 5, () -> {
					helper.assertValueEqual(round.archive().creaks(), 0, "plain parquet does not creak");
					SliceGameTests.place(player, Vec3.atBottomCenterOf(board.get().above()));
					at.set(round.playTicks());
				})
				.then("on the board", () -> round.playTicks() >= at.get() + 10, () -> {
					helper.assertValueEqual(round.archive().creaks(), 1, "it creaks once, not every tick");
					Noise noise = last(round, since.get(), NoiseKind.CREAK).orElseThrow(() -> helper.assertionException("the creak is a noise"));
					helper.assertValueEqual(noise.radius(), creak, "as far as the balance has it");
					SliceGameTests.place(player, Vec3.atBottomCenterOf(plain.get().above()));
					player.setShiftKeyDown(true);
					at.set(round.playTicks());
				})
				.then("creeping", () -> round.playTicks() >= at.get() + 3, () -> {
					SliceGameTests.place(player, Vec3.atBottomCenterOf(board.get().above()));
					at.set(round.playTicks());
				})
				.then("crept onto the board", () -> round.playTicks() >= at.get() + 3, () -> {
					Noise noise = last(round, since.get(), NoiseKind.CREAK).orElseThrow();
					helper.assertValueEqual(round.archive().creaks(), 2, "a second creak");
					helper.assertValueEqual(noise.radius(), creak * RoundArchive.CREEP_CREAK, "half as far under a creeping foot");
					player.setShiftKeyDown(false);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Обрушения стеллажей меняют маршруты»: a cracked rack does not mind a quiet noise; a loud one beside it brings it down
	 * after a groan — whoever stayed is hurt and thrown out of the aisle, the aisle is shut. With every rack of the vault
	 * down the vault can still be crossed: no goal is cut off.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void racksComeDownAndLeaveAWay(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_racks");
		Round round = start(helper, List.of(player), RoundOptions.instant(17007L));
		AtomicInteger at = new AtomicInteger();
		AtomicReference<Float> health = new AtomicReference<>();
		AtomicReference<Vec3> stood = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " collapsed " + round.archive().collapsed() + " standing " + round.archive().standingRacks() + " player " + player.position())
				.everyTick(() -> player.setOnGround(true))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(round.archive().standingRacks().size(), 8, "eight cracked racks");
					round.objectives().completeTask("cards");
					// The second rack stands alone: a noise by the first or the third brings both of them down.
					List<BlockPos> aisle = round.archive().rackAisle("collapse_2");
					helper.assertTrue(!aisle.isEmpty(), "the aisle of the rack");
					// Crouching: put there from another hall in one tick, an upright player would count as running.
					player.setShiftKeyDown(true);
					SliceGameTests.place(player, Vec3.atBottomCenterOf(aisle.getFirst()));
					stood.set(player.position());
					at.set(round.playTicks());
				})
				.then("crept into its aisle", () -> round.playTicks() >= at.get() + 10, () -> {
					player.setShiftKeyDown(false);
					health.set(player.getHealth());
					round.noise(player.position(), NoiseKind.WALK, RoundArchive.SHAKE_NOISE - 3.0, Optional.of(player.getUUID()));
					at.set(round.playTicks());
				})
				.then("a quiet noise", () -> round.playTicks() >= at.get() + RoundArchive.FALL_TICKS + 5, () -> {
					helper.assertValueEqual(round.archive().collapsed(), 0, "a quiet noise does not shake it");
					round.noise(player.position(), NoiseKind.LANDING, RoundArchive.SHAKE_NOISE, Optional.of(player.getUUID()));
					at.set(round.playTicks());
				})
				.then("it comes down", () -> round.archive().collapsed() == 1, () -> {
					int took = round.playTicks() - at.get();
					helper.assertTrue(took >= RoundArchive.FALL_TICKS - 2 && took <= RoundArchive.FALL_TICKS + 5, "it groans first: " + took + " ticks");
					helper.assertTrue(player.getHealth() < health.get(), "whoever stayed is hurt: " + player.getHealth());
					helper.assertTrue(player.position().distanceTo(stood.get()) > 0.7 && round.level().noCollision(player, player.getBoundingBox()),
							"and thrown out of it, not buried: " + player.position());
					helper.assertTrue(round.archive().rackAisle("collapse_2").stream().allMatch(cell -> round.level().getBlockState(cell).is(PolnochBlocks.SHELF_RUBBLE)),
							"the aisle is full of files");
					helper.assertTrue(round.noises().stream().anyMatch(noise -> noise.kind() == NoiseKind.COLLAPSE), "heard over half the archive");
					SliceGameTests.stand(player, round, 45, L, 9);

					for (int rack = 1; rack <= 8; rack++) {
						round.archive().collapse("collapse_" + rack);
					}
				})
				.then("every rack is down", () -> round.archive().collapsed() == 8, () -> {
					helper.assertTrue(round.archive().standingRacks().isEmpty(), "none stands");
					BlockPos passage = new BlockPos(20, L, 43);
					helper.assertTrue(walk(round, STACKS, passage).isPresent(), "the vault can still be crossed");
					helper.assertTrue(walk(round, new BlockPos(17, L, 12), new BlockPos(45, L, 36)).isPresent(), "from corner to corner");

					for (CaseFile file : round.objectives().filesInStacks()) {
						int z = object(round, "files#" + file.number()).getZ() - round.toWorld(BlockPos.ZERO).getZ();
						helper.assertTrue(walk(round, passage, new BlockPos(63, L, 28)).isPresent(), "to the mobile stacks, z " + z);
					}

					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Раскидывает книги-шумелки»: on her round she leaves books behind her, armed, never on her own way in a passage nor
	 * under anybody's feet; stepped on upright, a book rattles, crept over it does not, shut by hand it is gone.
	 */
	@GameTest(environment = LIBRARIAN, maxTicks = 4000)
	public void sheLeavesBooksBehindHer(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_books");
		Round round = start(helper, List.of(player), RoundOptions.instant(17008L));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		AtomicReference<EnemyBrain> librarian = new AtomicReference<>();
		AtomicReference<List<BlockPos>> books = new AtomicReference<>(List.of());
		AtomicReference<BlockPos> held = new AtomicReference<>();
		AtomicInteger hung = new AtomicInteger();
		AtomicInteger at = new AtomicInteger();
		AtomicLong since = new AtomicLong();

		new Scenario(helper)
				.diagnostics(() -> round + " books " + round.archive().scattered() + " librarian " + shown(round, librarian.get()) + " traps " + round.traps().standing())
				.everyTick(() -> {
					player.setOnGround(true);

					if (held.get() != null) {
						interactions.use(player, new InteractionTarget.OfBlock(held.get()));
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("cards");
					calm(round);
					SliceGameTests.stand(player, round, 5, U, 24);
					hung.set(round.traps().hung());
					List<BlockPos> halls = route(round, "librarian_halls");
					librarian.set(round.enemies().spawn(BOOKKEEPER, halls, Vec3.atBottomCenterOf(halls.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no Librarian")));
				})
				.then("three books lie", () -> round.archive().scattered().size() >= 3, () -> {
					books.set(round.archive().scattered());
					helper.assertValueEqual(round.traps().hung(), hung.get(), "they are not among the traps the round hung");

					for (BlockPos book : books.get()) {
						helper.assertTrue(round.level().getBlockState(book).is(PolnochBlocks.NOISE_BOOK) && round.traps().isTrap(book), "a book at " + book);
					}

					// She goes; nobody minds what happens to her books.
					round.enemies().removeAll();
					since.set(round.noiseCount());
					player.setShiftKeyDown(true);
					SliceGameTests.place(player, Vec3.atBottomCenterOf(books.get().getFirst()));
					at.set(round.playTicks());
				})
				.then("crept over", () -> round.playTicks() >= at.get() + 5, () -> {
					helper.assertValueEqual(heard(round, since.get(), NoiseKind.TRAP), 0L, "a book crept over keeps silent");
					player.setShiftKeyDown(false);
					at.set(round.playTicks());
				})
				.then("stood up on it", () -> heard(round, since.get(), NoiseKind.TRAP) == 1, () -> {
					helper.assertTrue(round.traps().trapAt(books.get().getFirst()).map(trap -> !trap.armed()).orElse(true), "it rattles once");
					BlockPos second = books.get().get(1);
					BlockPos beside = BlockPos.betweenClosedStream(second.offset(-1, 0, -1), second.offset(1, 0, 1)).map(BlockPos::immutable)
							.filter(cell -> !cell.equals(second) && round.level().getBlockState(cell).isAir()).findFirst().orElseThrow();
					SliceGameTests.place(player, Vec3.atBottomCenterOf(beside));
					helper.assertValueEqual(interactions.use(player, new InteractionTarget.OfBlock(second)), UseResult.CONSUME, "a book is shut by hand");
					held.set(second);
				})
				.then("shut", () -> !round.traps().isTrap(books.get().get(1)), () -> {
					held.set(null);
					interactions.release(player);
					helper.assertValueEqual(heard(round, since.get(), NoiseKind.TRAP), 1L, "without a sound");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Библиотекарша слепа… если все замерли — бродит медленно… рядом слышно шиканье»: a player who stands still in the light
	 * right in front of her is not seen, only hushed; a step upright is heard, and she comes for whoever made it.
	 */
	@GameTest(environment = LIBRARIAN, maxTicks = 3000)
	public void sheIsBlindAndHushes(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_blind");
		Round round = start(helper, List.of(player), RoundOptions.instant(17009L));
		AtomicReference<EnemyBrain> librarian = new AtomicReference<>();
		AtomicInteger at = new AtomicInteger();
		AtomicInteger hushed = new AtomicInteger(-1);

		new Scenario(helper)
				.diagnostics(() -> round + " librarian " + shown(round, librarian.get()) + " player " + player.position() + " hushed " + hushed.get())
				.everyTick(() -> {
					player.setOnGround(true);

					if (librarian.get() != null && EnemyGesture.byOrdinal(librarian.get().mob().action() >> 8 & 0xFF) == EnemyGesture.HUSH) {
						hushed.compareAndSet(-1, round.playTicks());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeTask("cards");
				})
				.then("the hall is lit", () -> round.power().lit("reading"), () -> {
					SliceGameTests.stand(player, round, 30, M, 25);
					librarian.set(round.enemies().spawn(EnemyDefinition.LIBRARIAN, List.of(), Vec3.atBottomCenterOf(round.toWorld(new BlockPos(36, M, 25))), 90.0F)
							.orElseThrow(() -> helper.assertionException("no Librarian")));
					at.set(round.playTicks());
				})
				.then("she stands and listens", () -> round.playTicks() >= at.get() + 200, () -> {
					helper.assertTrue(!librarian.get().state().hunting() && librarian.get().state() != EnemyState.INVESTIGATE,
							"a player who stands still is not seen, not even in the light: " + librarian.get().state());
					helper.assertTrue(hushed.get() > 0, "but hushed: a finger to her lips");
					round.noise(player.position(), NoiseKind.RUN, 14.0, Optional.of(player.getUUID()));
				})
				.then("she heard", () -> librarian.get().state() != EnemyState.PATROL && librarian.get().state() != EnemyState.IDLE, () ->
						helper.assertTrue(librarian.get().interest().map(point -> point.distanceTo(player.position()) < 4.0).orElse(true), "she comes to the step: "
								+ librarian.get().interest()))
				.then("she is upon them", () -> librarian.get().mob().position().distanceTo(player.position()) < 2.5, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Отправить дела пневмопочтой, каждая отправка шумит»: a file goes by capsule with a howl the archive hears; the line is
	 * one — the lamps of all three stations go out until it has pressure again. And no file is lost to the task: the ones
	 * that are nowhere come back out of a station.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 3000)
	public void thePostSendsAndGivesBack(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_post");
		Round round = start(helper, List.of(player), RoundOptions.instant(17010L));
		AtomicInteger at = new AtomicInteger();
		AtomicLong since = new AtomicLong();
		Supplier<PostTask> post = () -> (PostTask) round.objectives().task("send").orElseThrow();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round) + " sent " + post.get().progress() + " returned " + post.get().returned() + " files " + count(player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.objectives().completeCurrentStage();
					round.objectives().completeCurrentStage();
				})
				.then("the post is ready", () -> round.objectives().postReady("send"), () -> {
					SliceGameTests.stand(player, round, 105, L, 42);
					round.onUseBlock(player, object(round, "post_d"));
					helper.assertValueEqual(post.get().progress(), 0, "nothing to send yet");
					player.getInventory().add(new ItemStack(PolnochItems.CASE_FILE, 4));
					since.set(round.noiseCount());
					helper.assertValueEqual(round.onUseBlock(player, object(round, "post_d")), UseResult.CONSUME, "a file goes");
					helper.assertValueEqual(post.get().progress(), 1, "one of four");
					helper.assertValueEqual(count(player), 3, "three left");
					Noise noise = last(round, since.get(), NoiseKind.POST).orElseThrow(() -> helper.assertionException("the capsule is heard"));
					helper.assertTrue(noise.radius() >= 20.0, "over half the archive: " + noise.radius());

					for (String station : STATIONS) {
						helper.assertTrue(!round.level().getBlockState(object(round, station)).getValue(PostStationBlock.READY), "no pressure at " + station);
					}

					round.onUseBlock(player, object(round, "post_d"));
					helper.assertValueEqual(post.get().progress(), 1, "no second capsule without pressure");
					at.set(round.playTicks());
					// Three files gone for good: somebody left with them.
					player.getInventory().clearContent();
				})
				.then("the post gives them back", () -> post.get().returned() == 3, () -> {
					List<ItemEntity> files = round.level().getEntitiesOfClass(ItemEntity.class, new AABB(object(round, "post_d")).inflate(4),
							item -> item.getItem().is(PolnochItems.CASE_FILE));
					helper.assertValueEqual(files.stream().mapToInt(item -> item.getItem().getCount()).sum(), 3, "three files before the nearest station");
					files.forEach(ItemEntity::discard);
					player.getInventory().add(new ItemStack(PolnochItems.CASE_FILE, 3));
				})
				.then("pressure again", () -> round.objectives().postReady("send"), () -> {
					int took = round.playTicks() - at.get();
					helper.assertTrue(took >= 390 && took <= 420, "twenty seconds: " + took);
					helper.assertTrue(round.level().getBlockState(object(round, "post_a")).getValue(PostStationBlock.READY), "the green lamps are on");
					round.onUseBlock(player, object(round, "post_a"));
					helper.assertValueEqual(post.get().progress(), 2, "two of four, from another station");
					round.objectives().completeCurrentStage();
				})
				.then("the post is done", () -> round.isTaskDone("send"), () -> {
					helper.assertValueEqual(count(player), 0, "the archive has its files");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «Читальные лампы создают островки света»: a click lights a reading lamp or puts it out. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void readingLampsAreSwitched(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "arch_lamps");
		Round round = start(helper, List.of(player), RoundOptions.instant(17011L));
		InteractionManager interactions = SliceGameTests.interactions(helper);

		new Scenario(helper)
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					BlockPos lamp = find(round, state -> state.getBlock() instanceof ReadingLampBlock).orElseThrow(() -> helper.assertionException("no reading lamp"));
					boolean lit = round.level().getBlockState(lamp).getValue(ReadingLampBlock.LIT);
					player.snapTo(lamp.getX() + 0.5, lamp.getY() - 1.0, lamp.getZ() + 1.8, 180.0F, 0.0F);
					helper.assertValueEqual(interactions.use(player, new InteractionTarget.OfBlock(lamp)), UseResult.CONSUME, "a click on the lamp");
					interactions.release(player);
					helper.assertValueEqual(round.level().getBlockState(lamp).getValue(ReadingLampBlock.LIT), !lit, "switched");
					interactions.use(player, new InteractionTarget.OfBlock(lamp));
					interactions.release(player);
					helper.assertValueEqual(round.level().getBlockState(lamp).getValue(ReadingLampBlock.LIT), lit, "and back");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * A softlock of the archive: the one who carries a file drops out of the round — the file falls where they stood, another
	 * picks it up and sends it.
	 */
	@GameTest(environment = LIBRARIAN, maxTicks = 3000)
	public void aFileIsNotLostWithItsCarrier(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer carrier = TestPlayers.join(server, "arch_carrier");
		ServerPlayer other = TestPlayers.join(server, "arch_other");
		Round round = start(helper, List.of(carrier, other), RoundOptions.instant(17012L));
		AtomicReference<BlockPos> dropped = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " tasks " + tasks(round))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(carrier);
					TestPlayers.acceptTeleport(other);
					round.objectives().completeTask("cards");
				})
				.then("the files are named", () -> round.objectives().filesInStacks().size() == 4, () -> {
					CaseFile file = round.objectives().filesInStacks().getFirst();
					MobileStacks stacks = round.archive().stacks();
					helper.assertTrue(stacks.open(file.bay(), file.aisle(), Optional.empty()), "the aisle opens");
				})
				.then("the aisle is open", () -> round.objectives().filesInStacks().stream().anyMatch(round.archive().stacks()::open), () -> {
					CaseFile file = round.objectives().filesInStacks().stream().filter(round.archive().stacks()::open).findFirst().orElseThrow();
					SliceGameTests.stand(carrier, round, 60, L, 28);
					round.onUseBlock(carrier, object(round, "files#" + file.number()));
					helper.assertValueEqual(count(carrier), 1, "the carrier has a file");
					dropped.set(carrier.blockPosition());
					TestPlayers.leave(server, carrier);
				})
				.then("the file fell", () -> !filesAt(round, dropped.get()).isEmpty(), () -> {
					ItemEntity file = filesAt(round, dropped.get()).getFirst();
					other.getInventory().add(file.getItem().copy());
					file.discard();
					round.objectives().completeCurrentStage();
				})
				.then("the post is ready", () -> round.objectives().postReady("send"), () -> {
					helper.assertValueEqual(round.onUseBlock(other, object(round, "post_a")), UseResult.CONSUME, "the other one sends it");
					helper.assertValueEqual(round.objectives().task("send").orElseThrow().progress(), 1, "it is gone");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, other))
				.start();
	}

	// --- The long runs ---------------------------------------------------------------------------------------

	/** «Боты проходят все варианты раскладки»: one bot plays the whole archive, from the vestibule to the tunnel. */
	@GameTest(environment = BOTS, maxTicks = 30000)
	public void botRunSolo(GameTestHelper helper) {
		run(helper, 1, 17101L);
	}

	/** Two bots, another layout of the files. */
	@GameTest(environment = BOTS, maxTicks = 30000)
	public void botRunPair(GameTestHelper helper) {
		run(helper, 2, 17102L);
	}

	/** Four bots, a third layout. */
	@GameTest(environment = BOTS, maxTicks = 30000)
	public void botRunFour(GameTestHelper helper) {
		run(helper, 4, 17104L);
	}

	/** Every route of the archive is walked to its last point: the archivists those of the trial, the Librarian her four. */
	@GameTest(environment = BOTS, maxTicks = 24000)
	public void everyoneWalksTheirRoutes(GameTestHelper helper) {
		// The archivists on every route of the trial, the listener's too: it stops to listen wherever it likes.
		List<TrialDefinition.EnemySpawn> walkers = new ArrayList<>();

		for (TrialDefinition.EnemySpawn spawn : archive(helper).enemies()) {
			walkers.add(new TrialDefinition.EnemySpawn(EnemyDefinition.ORDERLY, spawn.route()));
		}

		for (String route : List.of("librarian_den", "librarian_stacks", "librarian_halls", "librarian_post")) {
			walkers.add(new TrialDefinition.EnemySpawn(EnemyDefinition.LIBRARIAN, route));
		}

		BotGameTests.walkRounds(helper, walkers, ARCHIVE, "arch_watcher", 17110L, new BlockPos(104, U, 63));
	}

	/** «Тик не больше 15 мс при 4 игроках»: four players, the Librarian and six archivists, loud noises, the power off and on. */
	@GameTest(environment = BOTS, maxTicks = 4000)
	public void tickBudgetFourPlayers(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = new ArrayList<>();

		for (int i = 0; i < 4; i++) {
			players.add(TestPlayers.join(server, "abudget_" + i));
		}

		Round round = start(helper, players, RoundOptions.instant(2217L));
		List<EnemyBrain> brains = new ArrayList<>();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " " + round.budget().report())
				.everyTick(() -> {
					if (brains.isEmpty() || round.state() != RoundState.PLAYING) {
						return;
					}

					direction.set(-direction.get());
					int tick = round.playTicks() - since.get();

					if (tick % 200 == 100) {
						round.power().set("*", false);
					} else if (tick % 200 == 0) {
						round.power().set("*", true);
					}

					if (tick % 120 == 60) {
						int bay = 1 + tick / 120 % 3;
						round.archive().stacks().open(bay, round.archive().stacks().openAisle(bay) == 0 ? round.archive().stacks().rows(bay) : 0, Optional.empty());
					}

					for (ServerPlayer player : players) {
						player.setOnGround(true);
						player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());

						if (round.playTicks() % 10 == 0) {
							round.noise(player.position(), NoiseKind.RUN, 14.0, Optional.of(player.getUUID()));
						}

						if (round.playTicks() % 20 == 0 && round.role(player.getUUID()).orElse(PlayerRole.INTACT) != PlayerRole.INTACT
								&& !round.enemies().grabbed(player.getUUID())) {
							round.setRoleFromCommand(player, PlayerRole.INTACT);
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					round.objectives().completeCurrentStage();
					List<String> names = new ArrayList<>(new TreeMap<>(round.map().routes()).keySet());
					names.removeIf(name -> name.startsWith("librarian_"));
					List<BlockPos> stacks = route(round, "librarian_stacks");
					brains.add(round.enemies().spawn(EnemyDefinition.LIBRARIAN, stacks, Vec3.atBottomCenterOf(stacks.getFirst()), 0.0F)
							.orElseThrow(() -> helper.assertionException("no Librarian")));

					for (int i = 0; i < 6; i++) {
						List<BlockPos> points = route(round, names.get(i % names.size()));
						brains.add(round.enemies().spawn(EnemyDefinition.ORDERLY, points, Vec3.atBottomCenterOf(points.getFirst()), 0.0F)
								.orElseThrow(() -> helper.assertionException("no orderly")));
					}

					for (int i = 0; i < players.size(); i++) {
						ServerPlayer player = players.get(i);
						TestPlayers.acceptTeleport(player);
						BlockPos spot = round.map().route(names.get(i)).orElseThrow().get(1);
						SliceGameTests.stand(player, round, spot.getX(), spot.getY(), spot.getZ());
					}

					since.set(round.playTicks());
				})
				.then("measured", () -> round.playTicks() >= since.get() + BUDGET_TICKS, () -> {
					TickBudget budget = round.budget();
					String report = budget.report();
					Polnoch.LOGGER.info("Tick budget with {} players and {} enemies on {}: {}", players.size(), brains.size(), ARCHIVE, report);
					helper.assertValueEqual(round.enemies().brains().size(), 7, "seven enemies all the time");
					helper.assertTrue(budget.averageMillis() <= 15.0, "a tick takes at most 15 ms on average; " + report);
					helper.assertTrue(budget.percentileMillis(0.95) <= 15.0, "95 % of ticks take at most 15 ms; " + report);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> players.forEach(player -> TestPlayers.leave(server, player)))
				.start();
	}

	/** One round of the archive played to its end by {@code count} bots. */
	static void run(GameTestHelper helper, int count, long seed) {
		MinecraftServer server = helper.getLevel().getServer();
		List<ServerPlayer> players = IntStream.range(0, count).mapToObj(i -> TestPlayers.join(server, "abot" + seed + "_" + i)).toList();
		Round round = start(helper, players, RoundOptions.instant(seed));
		InteractionManager interactions = SliceGameTests.interactions(helper);
		List<Bot> bots = new ArrayList<>();
		AtomicReference<List<String>> layout = new AtomicReference<>(List.of());

		new Scenario(helper)
				.diagnostics(() -> round + " play ticks " + round.playTicks() + " tasks " + tasks(round) + " bots: " + bots.stream().map(Bot::describe)
						.collect(Collectors.joining("; ")))
				.everyTick(() -> {
					for (Bot bot : bots) {
						bot.tick();

						if (bot.failure() != null) {
							throw helper.assertionException("a bot gave up: " + bot.describe());
						}
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertTrue(round.traps().standing().size() >= 8, "traps stand for the bots: " + round.traps().standing());

					for (ServerPlayer player : players) {
						bots.add(new Bot(player, round, interactions));
					}

					plan(round, bots);
				})
				.then("the cards are found", () -> round.isStageDone("catalogue"), () -> {
					helper.assertValueEqual(((CatalogTask) round.objectives().task("cards").orElseThrow()).slams(), 0, "by their marks: no drawer banged");
					layout.set(round.objectives().caseFiles("cards").stream().map(file -> file.mark() + " " + file.drawer() + " " + file.bay() + "/" + file.aisle()).toList());
				})
				.then("the vault has light", () -> round.power().lit("vault") && open(round, "gate_vault"), () -> { })
				.then("the files are taken", () -> round.isStageDone("files"), () ->
						helper.assertTrue(round.archive().stacks().turns() >= 1, "the wheels were turned: " + round.archive().stacks().turns()))
				.then("the files are sent", () -> round.isStageDone("post"), () ->
						helper.assertValueEqual(((PostTask) round.objectives().task("send").orElseThrow()).returned(), 0, "none was lost on the way"))
				.then("everyone is out", () -> round.outcome() != RoundOutcome.NONE, () ->
						helper.assertValueEqual(round.outcome(), RoundOutcome.SUCCESS, "the round is won"))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TrialResults results = round.results().orElseThrow(() -> helper.assertionException("no results"));
					helper.assertValueEqual(results.stagesDone(), 4, "stages done");
					helper.assertValueEqual(results.tasksDone(), 4, "tasks done");
					helper.assertTrue(results.players().stream().allMatch(player -> player.role() == PlayerRole.ESCAPED), "everyone escaped: " + results.players());
					helper.assertTrue(bots.stream().mapToInt(Bot::waysThroughTraps).sum() == 0, "a way round every trap");
					helper.assertValueEqual(results.detections(), 0, "nobody to be seen by");
					helper.assertTrue(results.rating() == Rating.S || results.rating() == Rating.A, "a clean run is rated S or A: " + results.rating()
							+ " in " + results.time());
					double walked = bots.stream().mapToDouble(Bot::walked).sum();
					Polnoch.LOGGER.info("Bot run of {}: seed {}, {} bot(s): {} in {} (rating {}), {} blocks walked, files {}, {} wheels turned, {} boards creaked, "
							+ "the silence broke {} time(s), {} traps stood", ARCHIVE, seed, count, results.outcome().id(), results.time(), results.rating(),
							Math.round(walked), layout.get(), round.archive().stacks().turns(), round.archive().creaks(), round.archive().calls(), round.traps().hung());
					players.forEach(player -> TestPlayers.leave(server, player));
				})
				.start();
	}

	/**
	 * Who does what in the archive. The slips are shared out, then the drawers of their marks; the files go by bays — a bay
	 * to a bot, so that no two of them fight over its wheels: a wheel turned until the aisle of the file is open, the file
	 * taken out of it (the script moves the bays meanwhile: then once more); each file is sent by whoever has it, in turn,
	 * each from the next station; and everyone goes up the service stairs.
	 */
	static void plan(Round round, List<Bot> bots) {
		int count = bots.size();
		BooleanSupplier always = () -> true;
		CatalogTask catalog = (CatalogTask) round.objectives().task("cards").orElseThrow();
		ShelvesTask shelves = (ShelvesTask) round.objectives().task("files").orElseThrow();
		PostTask post = (PostTask) round.objectives().task("send").orElseThrow();
		List<BlockPos> slips = round.objectives().pickupPositions("cards");
		List<CaseFile> files = round.objectives().caseFiles("cards");
		MobileStacks stacks = round.archive().stacks();

		for (int k = 0; k < slips.size(); k++) {
			BlockPos slip = slips.get(k);
			bots.get(k % count).use("slip " + (k + 1), () -> slip, always, () -> catalog.isDone() || round.level().getBlockState(slip).isAir());
		}

		for (int k = 0; k < files.size(); k++) {
			CaseFile file = files.get(k);
			bots.get(k % count).use("card " + file.mark(), () -> object(round, file.drawer()),
					() -> catalog.isDone() || round.objectives().wantedCards("cards").contains(file), () -> catalog.found(file));
		}

		// A bay to a bot.
		List<Integer> bays = files.stream().map(CaseFile::bay).distinct().sorted().toList();
		List<CaseFile> order = files.stream().sorted(Comparator.comparingInt(CaseFile::bay).thenComparingInt(CaseFile::aisle)).toList();
		BooleanSupplier vault = () -> round.isStageDone("catalogue") && open(round, "gate_vault") && open(round, "gate_stack");

		for (CaseFile file : order) {
			Bot bot = bots.get(bays.indexOf(file.bay()) % count);
			BooleanSupplier taken = () -> shelves.isDone() || shelves.files().contains(file) && !shelves.left().contains(file);

			for (int attempt = 1; attempt <= WHEEL_TRIES; attempt++) {
				BooleanSupplier turned = () -> taken.getAsBoolean() || vault.getAsBoolean() && (stacks.open(file) || !stacks.still(file.bay()));
				BooleanSupplier still = () -> vault.getAsBoolean() && stacks.still(file.bay()) || taken.getAsBoolean();
				AtomicReference<BlockPos> front = new AtomicReference<>();
				// In front of the wheel first: from the aisle beside it a carriage would only roll onto whoever turned it.
				bot.go("to the wheel " + file.bay() + "/" + file.aisle() + " #" + attempt, () -> {
					front.set(wheel(round, stacks, file).relative(Direction.SOUTH).below());
					return front.get();
				}, still, () -> turned.getAsBoolean() || bot.player().blockPosition().equals(front.get())).again();
				bot.use("wheel " + file.bay() + "/" + file.aisle() + " #" + attempt, () -> wheel(round, stacks, file), still, turned).again();
				bot.use("file " + file.mark() + " #" + attempt, () -> object(round, "files#" + file.number()),
						() -> stacks.still(file.bay()) || taken.getAsBoolean(), () -> taken.getAsBoolean() || stacks.still(file.bay()) && !stacks.open(file)).again();
			}
		}

		for (int k = 0; k < order.size(); k++) {
			int turn = k;
			Bot bot = bots.get(bays.indexOf(order.get(k).bay()) % count);
			String station = STATIONS.get((k + 2) % STATIONS.size());
			BooleanSupplier sent = () -> round.isStageDone("post") || post.progress() > turn;
			BooleanSupplier turned = () -> sent.getAsBoolean() || round.isStageDone("files") && post.progress() == turn && open(round, "gate_post_1");
			// To the station first, while the line gathers pressure: a button pressed too early only says how long to wait.
			bot.go("to " + station + " with file " + (k + 1), () -> front(round, station), turned,
					() -> sent.getAsBoolean() || turned.getAsBoolean() && bot.player().blockPosition().equals(front(round, station)));
			bot.use("send " + (k + 1) + " from " + station, () -> object(round, station), () -> sent.getAsBoolean() || post.ready(), sent);
		}

		for (int i = 0; i < count; i++) {
			Bot bot = bots.get(i);
			BlockPos cell = round.toWorld(EXITS.get(i % EXITS.size()));
			bot.go("exit", () -> cell, () -> round.isStageDone("post") && open(round, "service_door"),
					() -> round.role(bot.player().getUUID()).map(role -> !role.inPlay()).orElse(true));
		}
	}

	/** No traps: nothing goes off by itself in a test that listens. */
	private static void calm(Round round) {
		for (Traps.Trap trap : round.traps().standing()) {
			round.traps().removeAt(trap.pos());
		}
	}

	/** The wheel that opens the aisle of a file now, at the south end of its bay. */
	private static BlockPos wheel(Round round, MobileStacks stacks, CaseFile file) {
		int row = stacks.openAisle(file.bay()) < file.aisle() ? file.aisle() : file.aisle() + 1;
		return stacks.wheelAt(file.bay(), Math.min(row, stacks.rows(file.bay())), Direction.SOUTH);
	}

	/** The cell in front of a station of the post. */
	private static BlockPos front(Round round, String station) {
		BlockPos pos = object(round, station);
		return pos.relative(round.level().getBlockState(pos).getValue(PostStationBlock.FACING)).below();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	static TrialDefinition archive(GameTestHelper helper) {
		return ContentManager.TRIAL.get(ARCHIVE).orElseThrow(() -> helper.assertionException("trial " + ARCHIVE + " is not loaded"));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		return SliceGameTests.start(helper, ARCHIVE, players, options);
	}

	private static BlockPos object(Round round, String id) {
		return SliceGameTests.object(round, id);
	}

	private static boolean open(Round round, String door) {
		return Doors.opening(round.level(), object(round, door)).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN;
	}

	private static List<BlockPos> route(Round round, String name) {
		return round.map().route(name).orElseThrow().stream().map(round::toWorld).toList();
	}

	/** A point of the map, in the world. */
	private static Vec3 at(Round round, Vec3 point) {
		return point.add(Vec3.atLowerCornerOf(round.toWorld(BlockPos.ZERO)));
	}

	private static String tasks(Round round) {
		return round.objectives().tasks().stream().map(task -> task.id() + "=" + task.status() + " " + task.progress() + "/" + task.target()).collect(Collectors.joining(","));
	}

	private static String shown(Round round, EnemyBrain brain) {
		return brain == null ? "-" : brain.state() + " at " + brain.mob().blockPosition().subtract(round.toWorld(BlockPos.ZERO)).toShortString() + " interest "
				+ brain.interest().map(point -> BlockPos.containing(point).subtract(round.toWorld(BlockPos.ZERO)).toShortString()).orElse("-");
	}

	private static int count(ServerPlayer player) {
		int total = 0;

		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);
			total += stack.is(PolnochItems.CASE_FILE) ? stack.getCount() : 0;
		}

		return total;
	}

	private static List<ItemEntity> filesAt(Round round, BlockPos pos) {
		return round.level().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3), item -> item.getItem().is(PolnochItems.CASE_FILE));
	}

	private static long heard(Round round, long since, NoiseKind kind) {
		return round.noisesSince(since).stream().filter(noise -> noise.kind() == kind).count();
	}

	private static Optional<Noise> last(Round round, long since, NoiseKind kind) {
		return round.noisesSince(since).stream().filter(noise -> noise.kind() == kind).reduce((first, second) -> second);
	}

	/** The first block of the map like this, in the world. */
	private static Optional<BlockPos> find(Round round, java.util.function.Predicate<BlockState> wanted) {
		ServerLevel level = round.level();

		for (int y = 0; y < round.map().sizeY(); y++) {
			for (int z = 0; z < round.map().sizeZ(); z++) {
				for (int x = 0; x < round.map().sizeX(); x++) {
					BlockPos pos = round.toWorld(new BlockPos(x, y, z));

					if (wanted.test(level.getBlockState(pos))) {
						return Optional.of(pos);
					}
				}
			}
		}

		return Optional.empty();
	}

	/** The way of an enemy that hunts. */
	private static Optional<List<EnemyPaths.Waypoint>> way(Round round, BlockPos from, BlockPos to) {
		return round.enemies().paths(true).find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}

	/** The way of a player: no sealed door, no barricade. */
	private static Optional<List<EnemyPaths.Waypoint>> walk(Round round, BlockPos from, BlockPos to) {
		return round.enemies().walkerPaths().find(round.toWorld(from), round.toWorld(to), 0.0, false);
	}
}
