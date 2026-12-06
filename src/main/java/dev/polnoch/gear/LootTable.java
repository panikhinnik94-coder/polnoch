package dev.polnoch.gear;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A loot table: content type {@code loot}, files {@code data/<namespace>/polnoch/loot/<zone>/<container>.json} — one per
 * zone of the game and kind of container ({@code loot/polygon/supply_box.json} is {@code polnoch:polygon/supply_box}).
 * A trial names the table of each kind of container on its map ({@code loot} of the trial file). A table has a pool for
 * each difficulty; searching a container rolls its pool with the round's seed and the container's place, so the same
 * seed always fills the same containers the same way.
 *
 * <pre>
 * {"search_seconds": 2, "noise": 5,
 *  "pools": {"easy": {"rolls": {"min": 1, "max": 2}, "empty_weight": 1, "entries": [{"item": "polnoch:bandage", "weight": 4}]},
 *            "normal": {...}, "hard": {...}}}
 * </pre>
 *
 * @param searchSeconds how long searching a container of this table takes (holding the use button)
 * @param noise         radius of the rummaging noise, made twice a second while searching
 * @param pools         what is inside, by difficulty
 */
public record LootTable(double searchSeconds, double noise, Map<Difficulty, Pool> pools) {
	public static final Codec<LootTable> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<LootTable>mapCodec(instance -> instance.group(
			PolnochCodecs.field("search_seconds", Codec.DOUBLE).forGetter(LootTable::searchSeconds),
			PolnochCodecs.field("noise", Codec.DOUBLE).forGetter(LootTable::noise),
			PolnochCodecs.field("pools", Codec.unboundedMap(Difficulty.CODEC, Pool.CODEC)).forGetter(LootTable::pools)
	).apply(instance, LootTable::new)));

	/** What a container holds: the pool of the difficulty rolled with {@code random}. */
	public List<ItemStack> roll(Difficulty difficulty, RandomSource random) {
		Pool pool = this.pools.get(difficulty);
		return pool == null ? List.of() : pool.roll(random);
	}

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.range("search_seconds", this.searchSeconds, 0.1, 30).range("noise", this.noise, 0, 64);

		for (Difficulty difficulty : Difficulty.values()) {
			Pool pool = this.pools.get(difficulty);

			if (pool == null) {
				checks.problem("pools", "missing pool '" + difficulty.id() + "' (a table has one for each difficulty: easy, normal, hard)");
			} else {
				pool.validate("pools." + difficulty.id(), checks);
			}
		}

		return checks.problems();
	}

	/**
	 * What one container of a difficulty holds: {@code rolls} draws, each an entry by weight or nothing
	 * ({@code empty_weight}).
	 */
	public record Pool(Rolls rolls, int emptyWeight, List<Entry> entries) {
		public static final Codec<Pool> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Pool>mapCodec(instance -> instance.group(
				PolnochCodecs.field("rolls", Rolls.CODEC).forGetter(Pool::rolls),
				PolnochCodecs.optional("empty_weight", Codec.INT, 0).forGetter(Pool::emptyWeight),
				PolnochCodecs.field("entries", Entry.CODEC.listOf()).forGetter(Pool::entries)
		).apply(instance, Pool::new)));

		List<ItemStack> roll(RandomSource random) {
			int draws = this.rolls.min() + random.nextInt(this.rolls.max() - this.rolls.min() + 1);
			int total = this.emptyWeight + this.entries.stream().mapToInt(Entry::weight).sum();
			List<ItemStack> found = new ArrayList<>();

			for (int i = 0; i < draws && total > 0; i++) {
				int pick = random.nextInt(total) - this.emptyWeight;

				if (pick < 0) {
					continue;
				}

				for (Entry entry : this.entries) {
					pick -= entry.weight();

					if (pick < 0) {
						BuiltInRegistries.ITEM.getOptional(entry.item()).ifPresent(item -> merge(found, new ItemStack(item, entry.count())));
						break;
					}
				}
			}

			return found;
		}

		private static void merge(List<ItemStack> found, ItemStack stack) {
			for (ItemStack existing : found) {
				if (ItemStack.isSameItemSameComponents(existing, stack)) {
					existing.grow(stack.getCount());
					return;
				}
			}

			found.add(stack);
		}

		void validate(String path, Checks checks) {
			checks.range(path + ".rolls.min", this.rolls.min(), 0, 8)
					.range(path + ".rolls.max", this.rolls.max(), 0, 8)
					.atMost(path + ".rolls.min", this.rolls.min(), path + ".rolls.max", this.rolls.max())
					.range(path + ".empty_weight", this.emptyWeight, 0, 1000)
					.require(!this.entries.isEmpty() || this.rolls.max() == 0, path + ".entries", "a pool that rolls needs entries");

			for (int i = 0; i < this.entries.size(); i++) {
				Entry entry = this.entries.get(i);
				String at = path + ".entries[" + i + "]";
				checks.require(BuiltInRegistries.ITEM.containsKey(entry.item()), at + ".item", "item " + entry.item() + " is not registered")
						.range(at + ".weight", entry.weight(), 1, 1000)
						.range(at + ".count", entry.count(), 1, 16);
			}
		}
	}

	/** How many draws: from {@code min} to {@code max}, evenly. */
	public record Rolls(int min, int max) {
		public static final Codec<Rolls> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Rolls>mapCodec(instance -> instance.group(
				PolnochCodecs.field("min", Codec.INT).forGetter(Rolls::min),
				PolnochCodecs.field("max", Codec.INT).forGetter(Rolls::max)
		).apply(instance, Rolls::new)));
	}

	/** One thing a draw may give. */
	public record Entry(Identifier item, int weight, int count) {
		public static final Codec<Entry> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Entry>mapCodec(instance -> instance.group(
				PolnochCodecs.field("item", Identifier.CODEC).forGetter(Entry::item),
				PolnochCodecs.field("weight", Codec.INT).forGetter(Entry::weight),
				PolnochCodecs.optional("count", Codec.INT, 1).forGetter(Entry::count)
		).apply(instance, Entry::new)));
	}

	/** How hard a trial is played; loot tables have a pool for each. */
	public enum Difficulty {
		EASY,
		NORMAL,
		HARD;

		public static final Codec<Difficulty> CODEC = PolnochCodecs.enumCodec(Difficulty.class, Difficulty::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}
}
