package dev.polnoch.data;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonElement;

import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.StrictJsonParser;

import net.fabricmc.fabric.api.resource.v1.DataResourceLoader;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;

import dev.polnoch.Polnoch;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.enemy.BehaviorTree;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.gear.ConsumableDefinition;
import dev.polnoch.gear.LootTable;
import dev.polnoch.gear.ModuleDefinition;
import dev.polnoch.institute.ZoneSet;
import dev.polnoch.player.HabitDefinition;
import dev.polnoch.trap.TrapDefinition;
import dev.polnoch.trial.DifficultyDefinition;
import dev.polnoch.trial.TrialDefinition;

/**
 * Loads every {@link ContentType} from data packs on server start and on {@code /reload}
 * ({@code /polnoch reload}).
 *
 * <p>A broken file never breaks the reload: it is skipped, and the log gets one ERROR line per
 * problem with the file path and the field, e.g.
 * {@code [balance] polnoch:default (data/polnoch/polnoch/balance/default.json): stamina: missing field 'sprint_seconds'}.
 */
public final class ContentManager {
	private static final List<ContentType<?>> TYPES = new ArrayList<>();
	private static final AtomicInteger RELOADS = new AtomicInteger();

	/** Starting balance numbers from docs/BIBLE.md. */
	public static final ContentType<BalanceDefinition> BALANCE = register(new ContentType<>("balance", BalanceDefinition.CODEC, BalanceDefinition::validate));

	/** Trials: maps, stages and tasks, scripts (stage 1). */
	public static final ContentType<TrialDefinition> TRIAL = register(new ContentType<>("trial", TrialDefinition.CODEC, TrialDefinition::validate));

	/** Enemies: senses, speeds, suspicion, memory, doors, attacks (stage 4). */
	public static final ContentType<EnemyDefinition> ENEMY = register(new ContentType<>("enemy", EnemyDefinition.CODEC, EnemyDefinition::validate));

	/** Behavior trees of enemies: what an enemy does, node by node (stage 22). */
	public static final ContentType<BehaviorTree> BEHAVIOR_TREE = register(new ContentType<>("behavior_tree", BehaviorTree.CODEC, BehaviorTree::validate));

	/** Habits: modifiers of a player's numbers (stage 5). */
	public static final ContentType<HabitDefinition> HABIT = register(new ContentType<>("habit", HabitDefinition.CODEC, HabitDefinition::validate));

	/** Consumables: what each one does and its numbers; the id is the item's (stage 5). */
	public static final ContentType<ConsumableDefinition> CONSUMABLE = register(new ContentType<>("consumable", ConsumableDefinition.CODEC,
			ConsumableDefinition::validate));

	/** Modules: the active abilities with their levels (stage 5). */
	public static final ContentType<ModuleDefinition> MODULE = register(new ContentType<>("module", ModuleDefinition.CODEC, ModuleDefinition::validate));

	/** Loot tables by zone and kind of container, with a pool for each difficulty (stage 5). */
	public static final ContentType<LootTable> LOOT = register(new ContentType<>("loot", LootTable.CODEC, LootTable::validate));

	/** The numbers of each kind of trap (stage 7): bear trap, gas, signal doll, door bell, firecracker. */
	public static final ContentType<TrapDefinition> TRAP = register(new ContentType<>("trap", TrapDefinition.CODEC, TrapDefinition::validate));

	/** Difficulties of a round (stage 7): easy, normal, hard. */
	public static final ContentType<DifficultyDefinition> DIFFICULTY = register(new ContentType<>("difficulty", DifficultyDefinition.CODEC,
			DifficultyDefinition::validate));

	/** The sets of blocks the maps of a zone are built of (stage 23): the palette of the editor. */
	public static final ContentType<ZoneSet> ZONE_SET = register(new ContentType<>("zone_set", ZoneSet.CODEC, ZoneSet::validate));

	private static volatile ContentReport lastReport = ContentReport.EMPTY;

	private ContentManager() {
	}

	private static <T> ContentType<T> register(ContentType<T> type) {
		TYPES.add(type);
		return type;
	}

	public static void init() {
		DataResourceLoader.get().registerReloadListener(Polnoch.id("content"), new Listener());
	}

	public static List<ContentType<?>> types() {
		return Collections.unmodifiableList(TYPES);
	}

	public static ContentReport lastReport() {
		return lastReport;
	}

	/** How many reloads have finished since the game started. */
	public static int reloadCount() {
		return RELOADS.get();
	}

	/** Parses {@code text} as JSON and decodes it as {@code type}. Never throws; used by tests and tools. */
	public static <T> ContentType.Decoded<T> decodeText(ContentType<T> type, String text) {
		JsonElement json;

		try (Reader reader = new StringReader(text)) {
			json = StrictJsonParser.parse(reader);
		} catch (IOException | RuntimeException e) {
			return ContentType.Decoded.failed(List.of("invalid JSON: " + e.getMessage()));
		}

		return type.decode(json);
	}

	private static <T> Loaded<T> load(ContentType<T> type, ResourceManager manager, List<ContentProblem> problems) {
		FileToIdConverter lister = type.lister();
		Map<Identifier, T> entries = new TreeMap<>();

		for (Map.Entry<Identifier, Resource> entry : lister.listMatchingResources(manager).entrySet()) {
			Identifier file = entry.getKey();
			Identifier id = lister.fileToId(file);
			ContentType.Decoded<T> decoded;

			try (Reader reader = entry.getValue().openAsReader()) {
				decoded = type.decode(StrictJsonParser.parse(reader));
			} catch (IOException | RuntimeException e) {
				decoded = ContentType.Decoded.failed(List.of("invalid JSON: " + e.getMessage()));
			}

			if (decoded.value().isPresent()) {
				entries.put(id, decoded.value().get());
			} else {
				for (String message : decoded.problems()) {
					problems.add(new ContentProblem(type.name(), id, file, message));
				}
			}
		}

		return new Loaded<>(type, entries);
	}

	/**
	 * Links between the loaded types (stage 22): the behavior tree an enemy names must be loaded. An enemy whose tree is
	 * not is a broken file, skipped like one, and its problem names the field.
	 */
	private static void link(List<Loaded<?>> loaded, List<ContentProblem> problems) {
		Map<Identifier, BehaviorTree> trees = entries(loaded, BEHAVIOR_TREE);
		Map<Identifier, EnemyDefinition> enemies = entries(loaded, ENEMY);
		FileToIdConverter lister = ENEMY.lister();

		enemies.entrySet().removeIf(entry -> {
			Identifier tree = entry.getValue().tree();

			if (trees.containsKey(tree)) {
				return false;
			}

			problems.add(new ContentProblem(ENEMY.name(), entry.getKey(), lister.idToFile(entry.getKey()),
					"tree: behavior tree '" + tree + "' is not loaded (trees: " + trees.keySet() + ")"));
			return true;
		});
	}

	@SuppressWarnings("unchecked")
	private static <T> Map<Identifier, T> entries(List<Loaded<?>> loaded, ContentType<T> type) {
		for (Loaded<?> entry : loaded) {
			if (entry.type() == type) {
				return (Map<Identifier, T>) entry.entries();
			}
		}

		throw new IllegalStateException("content type " + type.name() + " was not loaded");
	}

	private record Prepared(List<Loaded<?>> loaded, List<ContentProblem> problems) {
	}

	private record Loaded<T>(ContentType<T> type, Map<Identifier, T> entries) {
		void apply() {
			this.type.replace(this.entries);
		}
	}

	private static final class Listener extends SimpleReloadListener<Prepared> {
		@Override
		protected Prepared prepare(SharedState state) {
			ResourceManager manager = state.resourceManager();
			List<ContentProblem> problems = new ArrayList<>();
			List<Loaded<?>> loaded = new ArrayList<>();

			for (ContentType<?> type : TYPES) {
				loaded.add(load(type, manager, problems));
			}

			link(loaded, problems);
			return new Prepared(loaded, problems);
		}

		@Override
		protected void apply(Prepared prepared, SharedState state) {
			Map<String, Integer> counts = new LinkedHashMap<>();

			for (Loaded<?> loaded : prepared.loaded()) {
				loaded.apply();
				counts.put(loaded.type().name(), loaded.entries().size());
			}

			ContentReport report = new ContentReport(Collections.unmodifiableMap(counts), List.copyOf(prepared.problems()));
			lastReport = report;
			RELOADS.incrementAndGet();

			for (ContentProblem problem : report.problems()) {
				Polnoch.LOGGER.error("Content error {}", problem.describe());
			}

			Polnoch.LOGGER.info("Content loaded: {} ({} errors)", report.summary(), report.problems().size());
		}
	}
}
