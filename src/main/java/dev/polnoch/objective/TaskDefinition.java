package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.map.MapTemplate;

/**
 * One task of a trial stage, from the trial JSON. Which fields a task uses depends on its {@link TaskType};
 * a field that the type does not use is an error, so a typo in a type never goes unnoticed.
 *
 * @param id       id unique within the trial ({@code [a-z0-9_]+})
 * @param type     what the players have to do
 * @param title    lang key of the task line in the HUD
 * @param requires tasks of the same stage that must be done before this one starts
 * @param optional an optional task does not hold back the stage
 * @param object   map object: the switch (interact), the receiver (deliver, haul), the load (carry_together), the console
 *                 (crane), the lever (signal)
 * @param objects  map objects: the buttons (puzzle), the heaps (haul), the places of the loads (crane), the lamps (signal),
 *                 the drawers (catalog), the stations (post)
 * @param slots    slot group of the map where the items appear (collect, catalog)
 * @param count    how many items (collect, deliver) or how long the code is (puzzle; 0 = every button)
 * @param item     the key item (collect gives it, deliver takes it)
 * @param block    block that shows an item lying at its slot (collect); by default (v0.5.1) the task item
 *                 ({@code polnoch:task_item}) of the key item — its picture, a tag and a frame of red paint — and a
 *                 waxed lightning rod for a task without an item
 * @param zone     map zone: where to carry (carry_together), to stay (hold_zone), the exit (escape)
 * @param seconds  how long to hold the zone (hold_zone)
 * @param players  players needed: carriers (carry_together, 2 by default) or in the zone (hold_zone, 1 by default);
 *                 never more than the players still in play
 * @param hint     map object with the note that shows the code (puzzle)
 * @param holdSeconds how long a player holds the use button on the task's object (interact, collect, deliver,
 *                 carry_together); 0 (default) — a click is enough
 */
public record TaskDefinition(
		String id,
		TaskType type,
		String title,
		List<String> requires,
		boolean optional,
		Optional<String> object,
		List<String> objects,
		Optional<String> slots,
		int count,
		Optional<Identifier> item,
		Optional<BlockState> block,
		Optional<String> zone,
		double seconds,
		Optional<Integer> players,
		Optional<String> hint,
		double holdSeconds
) {
	public static final Pattern ID = Pattern.compile("[a-z0-9_]+");
	public static final BlockState DEFAULT_PICKUP_BLOCK = Blocks.LIGHTNING_ROD.waxed().unaffected().defaultBlockState();

	public static final Codec<TaskDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<TaskDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("id", Codec.STRING).forGetter(TaskDefinition::id),
			PolnochCodecs.field("type", TaskType.CODEC).forGetter(TaskDefinition::type),
			PolnochCodecs.field("title", Codec.STRING).forGetter(TaskDefinition::title),
			PolnochCodecs.optional("requires", Codec.STRING.listOf(), List.of()).forGetter(TaskDefinition::requires),
			PolnochCodecs.optional("optional", Codec.BOOL, false).forGetter(TaskDefinition::optional),
			PolnochCodecs.optional("object", Codec.STRING).forGetter(TaskDefinition::object),
			PolnochCodecs.optional("objects", Codec.STRING.listOf(), List.of()).forGetter(TaskDefinition::objects),
			PolnochCodecs.optional("slots", Codec.STRING).forGetter(TaskDefinition::slots),
			PolnochCodecs.optional("count", Codec.INT, 1).forGetter(TaskDefinition::count),
			PolnochCodecs.optional("item", Identifier.CODEC).forGetter(TaskDefinition::item),
			PolnochCodecs.optional("block", PolnochCodecs.BLOCK_STATE).forGetter(TaskDefinition::block),
			PolnochCodecs.optional("zone", Codec.STRING).forGetter(TaskDefinition::zone),
			PolnochCodecs.optional("seconds", Codec.DOUBLE, 0.0).forGetter(TaskDefinition::seconds),
			PolnochCodecs.optional("players", Codec.INT).forGetter(TaskDefinition::players),
			PolnochCodecs.optional("hint", Codec.STRING).forGetter(TaskDefinition::hint),
			PolnochCodecs.optional("hold_seconds", Codec.DOUBLE, 0.0).forGetter(TaskDefinition::holdSeconds)
	).apply(instance, TaskDefinition::new)));

	/** Players the task needs (before limiting to the players still in play). */
	public int playersNeeded() {
		return this.players.orElse(this.type == TaskType.CARRY_TOGETHER || this.type == TaskType.CRANK || this.type == TaskType.CRANE ? 2 : 1);
	}

	/** Length of the puzzle code. */
	public int codeLength() {
		return this.count > 1 ? this.count : this.objects.size();
	}

	public BlockState pickupBlock() {
		return this.block.orElseGet(() -> this.item.map(TaskItemBlock::forItem).orElse(DEFAULT_PICKUP_BLOCK));
	}

	/** Ticks of holding the use button on the task's object; 0 — a click. */
	public int holdTicks() {
		return (int) Math.round(this.holdSeconds * 20);
	}

	/** Checks the fields against the task type and the map. Problems are added under {@code path}. */
	void validate(String path, MapTemplate map, Checks checks) {
		checks.require(ID.matcher(this.id).matches(), path + ".id", "must match [a-z0-9_]+, got '" + this.id + "'");
		checks.require(!this.title.isBlank(), path + ".title", "must not be empty");
		List<String> used = new ArrayList<>(List.of("id", "type", "title", "requires", "optional"));
		checks.range(path + ".hold_seconds", this.holdSeconds, 0, 30);

		if (this.holdSeconds > 0) {
			used.add("hold_seconds");
		}

		switch (this.type) {
			case INTERACT -> {
				requireObject(path, "object", this.object, map, checks);
				used.add("object");
			}
			case COLLECT -> {
				used.addAll(List.of("slots", "count", "item", "block"));

				requireSlots(path, map, checks);
				requireItem(path, checks);
			}
			case DELIVER -> {
				used.addAll(List.of("object", "count", "item"));
				requireObject(path, "object", this.object, map, checks);
				requireItem(path, checks);
				checks.require(this.count >= 1 && this.count <= 64, path + ".count", "must be between 1 and 64, got " + this.count);
			}
			case CARRY_TOGETHER -> {
				used.addAll(List.of("object", "zone", "players"));
				requireObject(path, "object", this.object, map, checks);
				requireZone(path, map, checks);
				checks.require(playersNeeded() >= 1 && playersNeeded() <= 4, path + ".players", "must be between 1 and 4, got " + playersNeeded());
			}
			case HOLD_ZONE -> {
				used.addAll(List.of("zone", "seconds", "players"));
				requireZone(path, map, checks);
				checks.require(this.seconds > 0 && this.seconds <= 600, path + ".seconds", "must be between 0 and 600 (exclusive of 0), got " + Checks.format(this.seconds));
				checks.require(playersNeeded() >= 1 && playersNeeded() <= 16, path + ".players", "must be between 1 and 16, got " + playersNeeded());
			}
			case PUZZLE -> {
				used.addAll(List.of("objects", "hint", "count"));
				checks.require(this.objects.size() >= 2, path + ".objects", "a puzzle needs at least 2 buttons, got " + this.objects.size());

				for (int i = 0; i < this.objects.size(); i++) {
					requireObject(path, "objects[" + i + "]", Optional.of(this.objects.get(i)), map, checks);
				}

				checks.require(this.objects.stream().distinct().count() == this.objects.size(), path + ".objects", "buttons must not repeat");
				checks.require(this.count == 1 || this.count == 0 || (this.count >= 2 && this.count <= this.objects.size()),
						path + ".count", "code length must be between 2 and the " + this.objects.size() + " buttons (or 0 for all), got " + this.count);
				requireObject(path, "hint", this.hint, map, checks);
			}
			case ESCAPE -> {
				used.add("zone");
				requireZone(path, map, checks);
			}
			case CRANK -> {
				used.addAll(List.of("object", "zone", "seconds", "players"));
				requireObject(path, "object", this.object, map, checks);
				requireZone(path, map, checks);
				checks.require(this.seconds > 0 && this.seconds <= 600, path + ".seconds", "must be between 0 and 600 (exclusive of 0), got " + Checks.format(this.seconds));
				checks.require(playersNeeded() >= 1 && playersNeeded() <= 4, path + ".players", "must be between 1 and 4, got " + playersNeeded());
			}
			case HAUL -> {
				used.addAll(List.of("object", "objects", "item", "count"));
				requireObject(path, "object", this.object, map, checks);
				requireObjects(path, 1, map, checks);
				requireItem(path, checks);
				checks.require(this.count >= 1 && this.count <= 64, path + ".count", "must be between 1 and 64, got " + this.count);
			}
			case CRANE -> {
				used.addAll(List.of("slots", "count", "object", "objects", "block", "seconds", "players"));
				requireObject(path, "object", this.object, map, checks);
				requireSlots(path, map, checks);
				requireObjects(path, 1, map, checks);
				checks.require(this.objects.size() == this.count, path + ".objects", "one place for every load: " + this.count + " loads, "
						+ this.objects.size() + " places");
				checks.require(this.seconds > 0 && this.seconds <= 600, path + ".seconds", "must be between 0 and 600 (exclusive of 0), got " + Checks.format(this.seconds));
				checks.require(playersNeeded() >= 1 && playersNeeded() <= 4, path + ".players", "must be between 1 and 4, got " + playersNeeded());
			}
			case SIGNAL -> {
				used.addAll(List.of("object", "objects", "seconds", "count"));
				requireObject(path, "object", this.object, map, checks);
				requireObjects(path, 1, map, checks);
				checks.require(this.seconds > 0 && this.seconds <= 10, path + ".seconds", "must be between 0 and 10 (exclusive of 0), got " + Checks.format(this.seconds));
				checks.require(this.count >= 1 && this.count <= 10, path + ".count", "must be between 1 and 10, got " + this.count);
			}
			case CATALOG -> {
				used.addAll(List.of("slots", "count", "item", "objects"));
				requireSlots(path, map, checks);
				requireItem(path, checks);
				requireObjects(path, 1, map, checks);

				for (String drawer : this.objects) {
					checks.require(CaseFile.DRAWER.matcher(drawer).matches(), path + ".objects",
							"a drawer is called drawer_<cabinet 1-3>_<letters 1-5>, got '" + drawer + "'");
				}

				checks.require(this.count <= this.objects.size(), path + ".count", "a card in a drawer of its own: " + this.count + " cards, "
						+ this.objects.size() + " drawers");
				requireStacks(path, map, checks);
			}
			case SHELVES -> {
				used.addAll(List.of("item", "count"));
				requireItem(path, checks);
				requireStacks(path, map, checks);
			}
			case POST -> {
				used.addAll(List.of("objects", "item", "count", "seconds"));
				requireObjects(path, 1, map, checks);
				requireItem(path, checks);
				checks.require(this.count >= 1 && this.count <= 16, path + ".count", "must be between 1 and 16, got " + this.count);
				checks.require(this.seconds > 0 && this.seconds <= 120, path + ".seconds", "must be between 0 and 120 (exclusive of 0), got " + Checks.format(this.seconds));
			}
		}

		reportUnused(path, used, checks);
	}

	private void reportUnused(String path, List<String> used, Checks checks) {
		List<String> present = new ArrayList<>();

		if (this.object.isPresent()) {
			present.add("object");
		}

		if (!this.objects.isEmpty()) {
			present.add("objects");
		}

		if (this.slots.isPresent()) {
			present.add("slots");
		}

		if (this.count != 1) {
			present.add("count");
		}

		if (this.item.isPresent()) {
			present.add("item");
		}

		if (this.block.isPresent()) {
			present.add("block");
		}

		if (this.zone.isPresent()) {
			present.add("zone");
		}

		if (this.seconds != 0) {
			present.add("seconds");
		}

		if (this.players.isPresent()) {
			present.add("players");
		}

		if (this.hint.isPresent()) {
			present.add("hint");
		}

		if (this.holdSeconds != 0 && !List.of(TaskType.INTERACT, TaskType.COLLECT, TaskType.DELIVER, TaskType.CARRY_TOGETHER, TaskType.HAUL, TaskType.CRANE,
				TaskType.CATALOG, TaskType.SHELVES, TaskType.POST).contains(this.type)) {
			present.add("hold_seconds");
			used.remove("hold_seconds");
		}

		for (String field : present) {
			if (!used.contains(field)) {
				checks.problem(path + "." + field, "is not used by type '" + this.type.id() + "'");
			}
		}
	}

	private void requireObject(String path, String field, Optional<String> objectId, MapTemplate map, Checks checks) {
		if (objectId.isEmpty()) {
			checks.problem(path, "type '" + this.type.id() + "' needs field '" + field + "'");
		} else if (map.object(objectId.get()).isEmpty()) {
			checks.problem(path + "." + field, "object '" + objectId.get() + "' is not on map " + map.id()
					+ " (objects: " + String.join(", ", map.objects().keySet()) + ")");
		}
	}

	/** A slot group of the map with a place for each of {@code count} things. */
	private void requireSlots(String path, MapTemplate map, Checks checks) {
		if (this.slots.isEmpty()) {
			checks.problem(path, "type '" + this.type.id() + "' needs field 'slots'");
			return;
		}

		List<?> group = map.slots().get(this.slots.get());

		if (group == null) {
			checks.problem(path + ".slots", "slot group '" + this.slots.get() + "' is not on map " + map.id()
					+ " (groups: " + String.join(", ", map.slots().keySet()) + ")");
			return;
		}

		checks.require(this.count >= 1 && this.count <= group.size(), path + ".count",
				"must be between 1 and the " + group.size() + " slots of group '" + this.slots.get() + "', got " + this.count);
	}

	/** Stage 17: the mobile stacks of the map (zones {@code bay_<n>}) have an aisle for each of {@code count} files. */
	private void requireStacks(String path, MapTemplate map, Checks checks) {
		int aisles = CaseFile.aisles(map).size();
		checks.require(aisles > 0, path, "type '" + this.type.id() + "' needs mobile stacks on map " + map.id() + " (zones bay_<n>)");
		checks.require(aisles == 0 || this.count >= 1 && this.count <= aisles, path + ".count", "must be between 1 and the " + aisles
				+ " inner aisles of the mobile stacks, got " + this.count);
	}

	/** At least {@code least} objects in {@code objects}, each on the map, none twice. */
	private void requireObjects(String path, int least, MapTemplate map, Checks checks) {
		checks.require(this.objects.size() >= least, path + ".objects", "type '" + this.type.id() + "' needs at least " + least + " object(s) in 'objects'");

		for (int i = 0; i < this.objects.size(); i++) {
			requireObject(path, "objects[" + i + "]", Optional.of(this.objects.get(i)), map, checks);
		}

		checks.require(this.objects.stream().distinct().count() == this.objects.size(), path + ".objects", "objects must not repeat");
	}

	private void requireZone(String path, MapTemplate map, Checks checks) {
		if (this.zone.isEmpty()) {
			checks.problem(path, "type '" + this.type.id() + "' needs field 'zone'");
		} else if (map.zone(this.zone.get()).isEmpty()) {
			checks.problem(path + ".zone", "zone '" + this.zone.get() + "' is not on map " + map.id()
					+ " (zones: " + String.join(", ", map.zones().keySet()) + ")");
		}
	}

	private void requireItem(String path, Checks checks) {
		if (this.item.isEmpty()) {
			checks.problem(path, "type '" + this.type.id() + "' needs field 'item'");
		} else if (!BuiltInRegistries.ITEM.containsKey(this.item.get())) {
			checks.problem(path + ".item", "item " + this.item.get() + " is not registered");
		}
	}
}
