package dev.polnoch.trial;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.gear.ContainerKind;
import dev.polnoch.gear.LootTable;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.TrialMaps;
import dev.polnoch.objective.Graphs;
import dev.polnoch.objective.StageDefinition;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.trial.script.SceneDefinition;
import dev.polnoch.trial.script.ScriptRefs;
import dev.polnoch.trial.script.TimerDefinition;
import dev.polnoch.trial.script.TriggerDefinition;
import dev.polnoch.trap.TrapKind;

/**
 * A trial: content type {@code trial}, files {@code data/<namespace>/polnoch/trial/<name>.json}.
 * The file {@code data/polnoch/polnoch/trial/polygon_0.json} is the trial {@code polnoch:polygon_0}.
 *
 * @param map      the map ({@link TrialMaps})
 * @param name     lang key of the trial name
 * @param briefing lang keys of the briefing lines, shown before the round
 * @param balance  balance entry the round uses (players, time limit, rating)
 * @param timings  how long the service states of the round last
 * @param stages   the objectives
 * @param timers   named timers for triggers
 * @param triggers reactions to round events
 * @param scenes   staged scenes for the director, by id
 * @param enemies  who hunts the players (stage 4): kinds of enemy and the map's patrol route of each; a round takes the
 *                 first {@code enemies.base + enemies.per_player × players} of them (the balance)
 * @param loot     what the containers of the map hold (stage 5): the difficulty and the loot table of each kind of container
 * @param enemyCount how many of {@code enemies} a round takes, when the trial sets its own rule instead of the balance
 *                 (stage 6): {@code base + per_player × players}, at most {@code max}
 * @param tripwires how many tripwires hang on the map (stage 6), by the same rule; the places are the map's
 *                 ({@link MapTemplate#tripwires()}), the round picks them by its seed. Absent: none
 * @param debug    a trial for developers (the test polygon): the lobby lists it only in debug mode; commands start it
 *                 as any other
 * @param power    power sections (stage 15): groups of the map's lamps with a breaker each, which the script lights
 *                 ({@code power}), players push up and Доктор Шелест pulls down
 * @param threat   stage 7: the traps of stage 7 that hang (by kind) and the threat director of the round
 * @param atmosphere stage 9: how the zone looks — fog, sky, the colour of its lamps, its darkness, faulty lamps and the
 *                 emergency lights of a dark section ({@link Atmosphere}); absent — {@link Atmosphere#DEFAULT}
 * @param lifts    v0.5.1: the lifts of the trial — two cabins of one size with a door each; the script sends one
 *                 ({@code lift}), the cabins are out of the enemies' way ({@link Lift})
 * @param doors    v0.6.4 (stage 24, «варианты по сиду»): how many of the map's doors of the seed ({@code door_variant_<n>})
 *                 a round boards up and locks, so that the way changes from round to round ({@link DoorVariants})
 */
public record TrialDefinition(
		Identifier map,
		String name,
		List<String> briefing,
		Identifier balance,
		Timings timings,
		List<StageDefinition> stages,
		List<TimerDefinition> timers,
		List<TriggerDefinition> triggers,
		Map<String, SceneDefinition> scenes,
		List<EnemySpawn> enemies,
		Loot loot,
		Optional<Count> enemyCount,
		Optional<Count> tripwires,
		boolean debug,
		List<PowerSection> power,
		Threat threat,
		Atmosphere atmosphere,
		List<Lift> lifts,
		DoorVariants doors
) {
	public static final Codec<TrialDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<TrialDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("map", Identifier.CODEC).forGetter(TrialDefinition::map),
			PolnochCodecs.field("name", Codec.STRING).forGetter(TrialDefinition::name),
			PolnochCodecs.optional("briefing", Codec.STRING.listOf(), List.of()).forGetter(TrialDefinition::briefing),
			PolnochCodecs.optional("balance", Identifier.CODEC, BalanceDefinition.DEFAULT_ID).forGetter(TrialDefinition::balance),
			PolnochCodecs.optional("timings", Timings.CODEC, Timings.DEFAULT).forGetter(TrialDefinition::timings),
			PolnochCodecs.field("stages", StageDefinition.CODEC.listOf()).forGetter(TrialDefinition::stages),
			PolnochCodecs.optional("timers", TimerDefinition.CODEC.listOf(), List.of()).forGetter(TrialDefinition::timers),
			PolnochCodecs.optional("triggers", TriggerDefinition.CODEC.listOf(), List.of()).forGetter(TrialDefinition::triggers),
			PolnochCodecs.optional("scenes", Codec.unboundedMap(Codec.STRING, SceneDefinition.CODEC), Map.of()).forGetter(TrialDefinition::scenes),
			PolnochCodecs.optional("enemies", EnemySpawn.CODEC.listOf(), List.of()).forGetter(TrialDefinition::enemies),
			PolnochCodecs.optional("loot", Loot.CODEC, Loot.NONE).forGetter(TrialDefinition::loot),
			PolnochCodecs.optional("enemy_count", Count.CODEC).forGetter(TrialDefinition::enemyCount),
			PolnochCodecs.optional("tripwires", Count.CODEC).forGetter(TrialDefinition::tripwires),
			PolnochCodecs.optional("debug", Codec.BOOL, false).forGetter(TrialDefinition::debug),
			// A record codec takes at most 16 fields: the staging of the trial (stage 15, 7 and 9) is one flat group of them.
			Staging.MAP_CODEC.forGetter(TrialDefinition::staging)
	).apply(instance, (map, name, briefing, balance, timings, stages, timers, triggers, scenes, enemies, loot, enemyCount, tripwires, debug, staging) ->
			new TrialDefinition(map, name, briefing, balance, timings, stages, timers, triggers, scenes, enemies, loot, enemyCount, tripwires, debug,
					staging.power(), staging.threat(), staging.atmosphere(), staging.lifts(), staging.doors()))));

	/** The fields of the trial that stage it, read and written at the same level of its file as the others. */
	private record Staging(List<PowerSection> power, Threat threat, Atmosphere atmosphere, List<Lift> lifts, DoorVariants doors) {
		static final MapCodec<Staging> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
				PolnochCodecs.optional("power", PowerSection.CODEC.listOf(), List.of()).forGetter(Staging::power),
				PolnochCodecs.optional("threat", Threat.CODEC, Threat.NONE).forGetter(Staging::threat),
				PolnochCodecs.optional("atmosphere", Atmosphere.CODEC, Atmosphere.DEFAULT).forGetter(Staging::atmosphere),
				PolnochCodecs.optional("lifts", Lift.CODEC.listOf(), List.of()).forGetter(Staging::lifts),
				PolnochCodecs.optional("doors", DoorVariants.CODEC, DoorVariants.NONE).forGetter(Staging::doors)
		).apply(instance, Staging::new));
	}

	private Staging staging() {
		return new Staging(this.power, this.threat, this.atmosphere, this.lifts, this.doors);
	}

	/**
	 * v0.6.4 (stage 24, «часть дверей заперта или заколочена по-разному, поэтому маршрут меняется от раунда к раунду»): how
	 * many doors of the seed of the map (objects {@code door_variant_<n>} on plain doors) a round boards up and how many it
	 * locks, picked by its seed. The map makes sure there is a way round every one of them all at once (tools/maplib.py,
	 * the plan's check), so no task is ever out of reach: a boarded door is torn open by hand (long and loud), a locked one
	 * picked with a lock pick — both short cuts, never the only way.
	 */
	public record DoorVariants(Count boarded, Count locked) {
		public static final DoorVariants NONE = new DoorVariants(new Count(0, 0, Optional.empty()), new Count(0, 0, Optional.empty()));

		public static final Codec<DoorVariants> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<DoorVariants>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("boarded", Count.CODEC, NONE.boarded()).forGetter(DoorVariants::boarded),
				PolnochCodecs.optional("locked", Count.CODEC, NONE.locked()).forGetter(DoorVariants::locked)
		).apply(instance, DoorVariants::new)));

		public List<String> validate() {
			Checks checks = new Checks();
			checks.nested("boarded", this.boarded.validate());
			checks.nested("locked", this.locked.validate());
			return checks.problems();
		}
	}

	/** Every task of every stage, in order. */
	public List<TaskDefinition> allTasks() {
		return this.stages.stream().flatMap(stage -> stage.tasks().stream()).toList();
	}

	/** Required stages of a stage: its own list, or the stage before it. */
	public List<String> stageRequires(int index) {
		StageDefinition stage = this.stages.get(index);
		return stage.requires().orElseGet(() -> index == 0 ? List.of() : List.of(this.stages.get(index - 1).id()));
	}

	public MapTemplate mapTemplate() {
		return TrialMaps.get(this.map).orElseThrow(() -> new IllegalStateException("unknown map " + this.map));
	}

	/** Rules a codec cannot express, including every reference to the map. Messages start with the JSON path. */
	public List<String> validate() {
		Checks checks = new Checks();
		Optional<MapTemplate> template = TrialMaps.get(this.map);

		if (template.isEmpty()) {
			checks.problem("map", "map " + this.map + " is not known (maps: " + String.join(", ", TrialMaps.ids().stream().map(Identifier::toString).toList()) + ")");
			return checks.problems();
		}

		MapTemplate mapTemplate = template.get();
		checks.require(!this.name.isBlank(), "name", "must not be empty");
		checks.require(!this.stages.isEmpty(), "stages", "a trial needs at least one stage");
		checks.nested("timings", this.timings.validate());

		Set<String> stageIds = new LinkedHashSet<>();
		Set<String> taskIds = new LinkedHashSet<>();

		for (int i = 0; i < this.stages.size(); i++) {
			StageDefinition stage = this.stages.get(i);
			checks.require(stageIds.add(stage.id()), "stages[" + i + "].id", "stage '" + stage.id() + "' is defined twice");

			for (TaskDefinition task : stage.tasks()) {
				checks.require(taskIds.add(task.id()), "stages[" + i + "] (" + stage.id() + ")", "task '" + task.id() + "' is defined twice in the trial");
			}
		}

		Map<String, List<String>> stageGraph = new LinkedHashMap<>();

		for (int i = 0; i < this.stages.size(); i++) {
			StageDefinition stage = this.stages.get(i);
			String path = "stages[" + i + "] (" + stage.id() + ")";
			stage.validate(path, mapTemplate, checks);
			List<String> requires = stageRequires(i);
			stageGraph.put(stage.id(), requires);

			for (String required : requires) {
				checks.require(stageIds.contains(required), path + ".requires", "stage '" + required + "' is not in the trial (stages: " + String.join(", ", stageIds) + ")");
			}
		}

		Graphs.findCycle(stageGraph).ifPresent(cycle -> checks.problem("stages", "stages require each other in a loop: " + String.join(" -> ", cycle)));
		checks.require(this.stages.isEmpty() || stageRequires(0).isEmpty() || this.stages.stream().anyMatch(stage -> stage.requires().map(List::isEmpty).orElse(false)),
				"stages", "no stage can start: every stage requires another one");

		Set<String> timerIds = new HashSet<>();

		for (int i = 0; i < this.timers.size(); i++) {
			TimerDefinition timer = this.timers.get(i);
			checks.require(timerIds.add(timer.id()), "timers[" + i + "].id", "timer '" + timer.id() + "' is defined twice");
			timer.validate("timers[" + i + "] (" + timer.id() + ")", checks);
		}

		Set<String> sectionIds = new LinkedHashSet<>();

		for (int i = 0; i < this.power.size(); i++) {
			PowerSection section = this.power.get(i);
			String path = "power[" + i + "] (" + section.id() + ")";
			checks.require(sectionIds.add(section.id()), path + ".id", "power section '" + section.id() + "' is defined twice");
			checks.require(TaskDefinition.ID.matcher(section.id()).matches(), path + ".id", "must match [a-z0-9_]+, got '" + section.id() + "'");
			checks.require(!section.name().isBlank(), path + ".name", "must not be empty");
			checks.require(mapTemplate.object(section.breaker()).isPresent(), path + ".breaker",
					"object '" + section.breaker() + "' is not on map " + this.map);
			String prefix = section.lamps().endsWith(MapTemplate.GROUP_SUFFIX)
					? section.lamps().substring(0, section.lamps().length() - MapTemplate.GROUP_SUFFIX.length()) : null;
			checks.require(prefix == null ? mapTemplate.object(section.lamps()).isPresent()
							: !prefix.isEmpty() && mapTemplate.objects().keySet().stream().anyMatch(name -> name.startsWith(prefix)),
					path + ".lamps", "no lamp object of map " + this.map + " is named '" + section.lamps() + "'");
		}

		Set<String> liftZones = new LinkedHashSet<>();

		for (int i = 0; i < this.lifts.size(); i++) {
			Lift lift = this.lifts.get(i);
			String path = "lifts[" + i + "]";
			lift.validate(path, mapTemplate, checks);
			checks.require(liftZones.add(lift.cabin()), path + ".cabin", "zone '" + lift.cabin() + "' is the cabin of another lift");
			checks.require(liftZones.add(lift.to()), path + ".to", "zone '" + lift.to() + "' is the cabin of another lift");
		}

		ScriptRefs refs = new ScriptRefs(taskIds, stageIds, timerIds, this.scenes.keySet(), mapTemplate, sectionIds, liftZones);

		for (int i = 0; i < this.triggers.size(); i++) {
			this.triggers.get(i).validate("triggers[" + i + "]", refs, checks);
		}

		this.scenes.forEach((id, scene) -> scene.validate("scenes." + id, refs, checks));

		for (int i = 0; i < this.enemies.size(); i++) {
			this.enemies.get(i).validate("enemies[" + i + "]", mapTemplate, checks);
		}

		this.threat.traps().forEach((kind, count) -> checks.nested("threat.traps." + kind.id(), count.validate()));
		this.threat.director().ifPresent(director -> {
			for (int i = 0; i < director.enemies().size(); i++) {
				director.enemies().get(i).validate("threat.director.enemies[" + i + "]", mapTemplate, checks);
			}

			checks.nested("threat.director", director.validate());
		});

		checks.nested("atmosphere", this.atmosphere.validate());
		this.enemyCount.ifPresent(count -> checks.nested("enemy_count", count.validate()));
		this.tripwires.ifPresent(count -> {
			checks.nested("tripwires", count.validate());
			checks.require(!mapTemplate.tripwires().isEmpty(), "tripwires", "map " + this.map + " has no places for tripwires");
		});
		checks.nested("doors", this.doors.validate());

		if (this.doors.boarded().of(4) + this.doors.locked().of(4) > 0) {
			checks.require(mapTemplate.objects().keySet().stream().anyMatch(name -> name.startsWith(RoundDoors.PLACE_PREFIX)), "doors",
					"map " + this.map + " has no doors of the seed (objects " + RoundDoors.PLACE_PREFIX + "<n>)");
		}

		return checks.problems();
	}

	/** Enemies of a round with this many players: the trial's own rule, or the balance's. Never more than the trial lists. */
	public int enemiesFor(int players, BalanceDefinition balance) {
		int wanted = this.enemyCount.map(count -> count.of(players)).orElseGet(() -> balance.enemiesFor(players));
		return Math.max(0, Math.min(this.enemies.size(), wanted));
	}

	/** Stage 7: traps of a kind for this many players, before the difficulty scales them (the places are counted by the round). */
	public int trapsFor(TrapKind kind, int players) {
		Count count = this.threat.traps().get(kind);
		return count == null ? 0 : Math.max(0, count.of(players));
	}

	/** Tripwires of a round with this many players; never more than the map has places for. */
	public int tripwiresFor(int players) {
		int wanted = this.tripwires.map(count -> count.of(players)).orElse(0);
		return Math.max(0, Math.min(mapTemplate().tripwires().size(), wanted));
	}

	/**
	 * A number that grows with the team (stage 6): {@code base + per_player × players}, at most {@code max}.
	 */
	public record Count(int base, int perPlayer, Optional<Integer> max) {
		public static final Codec<Count> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Count>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("base", Codec.INT, 0).forGetter(Count::base),
				PolnochCodecs.optional("per_player", Codec.INT, 0).forGetter(Count::perPlayer),
				PolnochCodecs.optional("max", Codec.INT).forGetter(Count::max)
		).apply(instance, Count::new)));

		public int of(int players) {
			int value = this.base + this.perPlayer * players;
			return this.max.map(limit -> Math.min(limit, value)).orElse(value);
		}

		public List<String> validate() {
			Checks checks = new Checks();
			checks.range("base", this.base, 0, 64).range("per_player", this.perPlayer, 0, 16);
			this.max.ifPresent(limit -> checks.range("max", limit, 0, 64));
			return checks.problems();
		}
	}

	/**
	 * A power section (stage 15): lamps of the map that come on and go out together, and the breaker on a wall that
	 * switches them. The light is on when the section has its fuse (the script's action {@code power}) and the breaker
	 * is up.
	 *
	 * @param id      what the script calls it
	 * @param breaker the map object of its breaker (a lever on a wall)
	 * @param lamps   its lamps: a map object or a group of them ({@code lamp_g_*})
	 * @param name    lang key of its name for the players («свет 3 этажа»)
	 */
	public record PowerSection(String id, String breaker, String lamps, String name) {
		public static final Codec<PowerSection> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<PowerSection>mapCodec(instance -> instance.group(
				PolnochCodecs.field("id", Codec.STRING).forGetter(PowerSection::id),
				PolnochCodecs.field("breaker", Codec.STRING).forGetter(PowerSection::breaker),
				PolnochCodecs.field("lamps", Codec.STRING).forGetter(PowerSection::lamps),
				PolnochCodecs.field("name", Codec.STRING).forGetter(PowerSection::name)
		).apply(instance, PowerSection::new)));
	}

	/**
	 * v0.5.1 (the playtest of v0.5.0: an orderly followed the players into the cabin, and from a cabin three blocks wide there
	 * was nowhere to go): a lift of the trial — two cabins of one size, zones of the map, each with its door, an object of
	 * the map. The script sends it from one cabin to the other ({@code {"type": "lift", "zone": "lift_top"}}); then the
	 * door shuts — but not on anybody: a body in the doorway holds it, and after {@code jam_seconds} the mechanism resets
	 * itself (whoever is in the doorway is put out and the door shuts); the shut cabin rides {@code ride_seconds}, and
	 * whoever is in it can be neither seen nor touched by an enemy; whoever is in it comes out of the other cabin, whose
	 * landing is cleared of enemies before its door opens (event {@code lift_arrived}). Both cabins and their doorways are
	 * out of the enemies' way at all times: no path goes in, and an enemy that finds itself there is put back outside.
	 *
	 * @param cabin       the zone it leaves from
	 * @param door        the door of that cabin
	 * @param to          the zone it comes to (the same size)
	 * @param arrivalDoor the door of that cabin
	 * @param rideSeconds how long the shut cabin rides
	 * @param jamSeconds  how long something in the doorway may hold the doors before the mechanism resets itself
	 */
	public record Lift(String cabin, String door, String to, String arrivalDoor, double rideSeconds, double jamSeconds, List<String> dials) {
		public static final Codec<Lift> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Lift>mapCodec(instance -> instance.group(
				PolnochCodecs.field("cabin", Codec.STRING).forGetter(Lift::cabin),
				PolnochCodecs.field("door", Codec.STRING).forGetter(Lift::door),
				PolnochCodecs.field("to", Codec.STRING).forGetter(Lift::to),
				PolnochCodecs.field("arrival_door", Codec.STRING).forGetter(Lift::arrivalDoor),
				PolnochCodecs.optional("ride_seconds", Codec.DOUBLE, 2.0).forGetter(Lift::rideSeconds),
				PolnochCodecs.optional("jam_seconds", Codec.DOUBLE, 4.0).forGetter(Lift::jamSeconds),
				PolnochCodecs.optional("dials", Codec.STRING.listOf(), List.of()).forGetter(Lift::dials)
		).apply(instance, Lift::new)));

		public Lift(String cabin, String door, String to, String arrivalDoor, double rideSeconds, double jamSeconds) {
			this(cabin, door, to, arrivalDoor, rideSeconds, jamSeconds, List.of());
		}

		/** The ride in ticks. */
		public int rideTicks() {
			return Math.max(1, (int) Math.round(this.rideSeconds * 20));
		}

		/** How long the doors may be held, ticks. */
		public int jamTicks() {
			return Math.max(1, (int) Math.round(this.jamSeconds * 20));
		}

		void validate(String path, MapTemplate map, Checks checks) {
			for (String[] zone : new String[][] {{"cabin", this.cabin}, {"to", this.to}}) {
				checks.require(map.zone(zone[1]).isPresent(), path + "." + zone[0], "zone '" + zone[1] + "' is not on map " + map.id());
			}

			for (String[] door : new String[][] {{"door", this.door}, {"arrival_door", this.arrivalDoor}}) {
				checks.require(map.object(door[1]).isPresent(), path + "." + door[0], "object '" + door[1] + "' is not on map " + map.id());
			}

			map.zone(this.cabin).ifPresent(from -> map.zone(this.to).ifPresent(into -> checks.require(
					from.max().subtract(from.min()).equals(into.max().subtract(into.min())), path + ".to",
					"zone '" + this.to + "' is not of the size of zone '" + this.cabin + "'")));
			checks.require(!this.cabin.equals(this.to), path + ".to", "a lift goes from one cabin to another");
			checks.range(path + ".ride_seconds", this.rideSeconds, 0.5, 60).range(path + ".jam_seconds", this.jamSeconds, 1, 60);

			// v0.6.1: the dials whose needles follow the cabin (the left block of each, an object of the map).
			for (int i = 0; i < this.dials.size(); i++) {
				String dial = this.dials.get(i);
				checks.require(map.object(dial).isPresent(), path + ".dials[" + i + "]", "object '" + dial + "' is not on map " + map.id());
			}
		}
	}

	/**
	 * An enemy of the trial (stage 4).
	 *
	 * @param type  the enemy (content type {@code enemy}, e.g. {@code polnoch:orderly})
	 * @param route the map's patrol route; the enemy appears at its first point
	 * @param look  stage 7: how it looks here ({@code EnemyDefinition.LOOKS}: the orderly of each zone has its dress);
	 *              empty — as its file says
	 */
	public record EnemySpawn(Identifier type, String route, Optional<String> look) {
		public static final Codec<EnemySpawn> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<EnemySpawn>mapCodec(instance -> instance.group(
				PolnochCodecs.field("type", Identifier.CODEC).forGetter(EnemySpawn::type),
				PolnochCodecs.field("route", Codec.STRING).forGetter(EnemySpawn::route),
				PolnochCodecs.optional("look", Codec.STRING).forGetter(EnemySpawn::look)
		).apply(instance, EnemySpawn::new)));

		public EnemySpawn(Identifier type, String route) {
			this(type, route, Optional.empty());
		}

		void validate(String path, MapTemplate map, Checks checks) {
			checks.require(map.route(this.route).isPresent(), path + ".route",
					"route '" + this.route + "' is not on map " + map.id() + " (routes: " + String.join(", ", map.routes().keySet()) + ")");
			this.look.ifPresent(look -> checks.require(EnemyDefinition.LOOKS.contains(look), path + ".look",
					"must be one of " + EnemyDefinition.LOOKS + ", got '" + look + "'"));
		}
	}

	/**
	 * Stage 7: what threatens the players besides the trial's enemies.
	 *
	 * @param traps    how many traps of each kind hang ({@code base + per_player × players}, the round's difficulty scales
	 *                 it); the places are the map's: named objects {@code trap_<kind>_*}, or else the tripwire places (bear
	 *                 traps, firecrackers, gas valves), the doors (bells), the search points (dolls)
	 * @param director the threat director (empty: none) — see {@link Director}
	 */
	public record Threat(Map<TrapKind, Count> traps, Optional<Director> director) {
		public static final Threat NONE = new Threat(Map.of(), Optional.empty());

		public static final Codec<Threat> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Threat>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("traps", Codec.unboundedMap(TrapKind.CODEC, Count.CODEC), Map.of()).forGetter(Threat::traps),
				PolnochCodecs.optional("director", Director.CODEC).forGetter(Threat::director)
		).apply(instance, Threat::new)));
	}

	/**
	 * «Режиссёр угрозы» (stage 7): it watches how tense the team is and keeps peaks and lulls coming in turns. When nothing
	 * happens for {@code lull_seconds}, «Диктор» speaks and the director brings one of {@code enemies} in (out of the
	 * players' sight, at least {@code spawn_distance} blocks away; at most {@code max_extra} of them at a time) or sends an
	 * enemy to where the team is; after a peak it holds off for {@code relax_seconds} and takes its extra enemies away
	 * when nobody sees them.
	 */
	public record Director(List<EnemySpawn> enemies, Count maxExtra, double lullSeconds, double peakSeconds, double relaxSeconds, double spawnDistance) {
		public static final Codec<Director> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Director>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("enemies", EnemySpawn.CODEC.listOf(), List.of()).forGetter(Director::enemies),
				PolnochCodecs.optional("max_extra", Count.CODEC, new Count(1, 0, Optional.empty())).forGetter(Director::maxExtra),
				PolnochCodecs.optional("lull_seconds", Codec.DOUBLE, 60.0).forGetter(Director::lullSeconds),
				PolnochCodecs.optional("peak_seconds", Codec.DOUBLE, 20.0).forGetter(Director::peakSeconds),
				PolnochCodecs.optional("relax_seconds", Codec.DOUBLE, 40.0).forGetter(Director::relaxSeconds),
				PolnochCodecs.optional("spawn_distance", Codec.DOUBLE, 20.0).forGetter(Director::spawnDistance)
		).apply(instance, Director::new)));

		List<String> validate() {
			Checks checks = new Checks();
			checks.nested("max_extra", this.maxExtra.validate());
			checks.range("lull_seconds", this.lullSeconds, 5, 1200)
					.range("peak_seconds", this.peakSeconds, 1, 600)
					.range("relax_seconds", this.relaxSeconds, 1, 1200)
					.range("spawn_distance", this.spawnDistance, 4, 128);
			return checks.problems();
		}
	}

	/**
	 * Durations of the service states of a round, in seconds. The time limit of the playing state comes
	 * from the balance ({@code trial_minutes.limit}) unless the trial sets its own; so do the minutes a won round may take
	 * for the ratings S and A ({@code rating_s.max_minutes}, {@code trial_minutes.target_max}) — a map several times the
	 * size of another is not walked in the same time.
	 */
	public record Timings(double waitingSeconds, double briefingSeconds, double finaleSeconds, double resultsSeconds,
			Optional<Double> timeLimitMinutes, double rejoinGraceSeconds, Optional<Double> ratingSMinutes, Optional<Double> ratingAMinutes) {
		public static final Timings DEFAULT = new Timings(10, 8, 5, 15, Optional.empty(), 60, Optional.empty(), Optional.empty());
		/** For tests and the debug command: every service state lasts one tick. */
		public static final Timings INSTANT = new Timings(0, 0, 0, 0, Optional.empty(), 60, Optional.empty(), Optional.empty());

		public static final Codec<Timings> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Timings>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("waiting_seconds", Codec.DOUBLE, DEFAULT.waitingSeconds()).forGetter(Timings::waitingSeconds),
				PolnochCodecs.optional("briefing_seconds", Codec.DOUBLE, DEFAULT.briefingSeconds()).forGetter(Timings::briefingSeconds),
				PolnochCodecs.optional("finale_seconds", Codec.DOUBLE, DEFAULT.finaleSeconds()).forGetter(Timings::finaleSeconds),
				PolnochCodecs.optional("results_seconds", Codec.DOUBLE, DEFAULT.resultsSeconds()).forGetter(Timings::resultsSeconds),
				PolnochCodecs.optional("time_limit_minutes", Codec.DOUBLE).forGetter(Timings::timeLimitMinutes),
				PolnochCodecs.optional("rejoin_grace_seconds", Codec.DOUBLE, DEFAULT.rejoinGraceSeconds()).forGetter(Timings::rejoinGraceSeconds),
				PolnochCodecs.optional("rating_s_minutes", Codec.DOUBLE).forGetter(Timings::ratingSMinutes),
				PolnochCodecs.optional("rating_a_minutes", Codec.DOUBLE).forGetter(Timings::ratingAMinutes)
		).apply(instance, Timings::new)));

		/** The same timings with every service state shortened to one tick; the time limit is kept. */
		public Timings instant() {
			return new Timings(0, 0, 0, 0, this.timeLimitMinutes, this.rejoinGraceSeconds, this.ratingSMinutes, this.ratingAMinutes);
		}

		List<String> validate() {
			Checks checks = new Checks();
			checks.range("waiting_seconds", this.waitingSeconds, 0, 600)
					.range("briefing_seconds", this.briefingSeconds, 0, 600)
					.range("finale_seconds", this.finaleSeconds, 0, 600)
					.range("results_seconds", this.resultsSeconds, 0, 600)
					.range("rejoin_grace_seconds", this.rejoinGraceSeconds, 0, 3600);
			this.timeLimitMinutes.ifPresent(minutes -> checks.range("time_limit_minutes", minutes, 0.1, 600));
			this.ratingSMinutes.ifPresent(minutes -> checks.range("rating_s_minutes", minutes, 0.1, 600));
			this.ratingAMinutes.ifPresent(minutes -> checks.range("rating_a_minutes", minutes, 0.1, 600));
			checks.require(this.ratingSMinutes.isEmpty() || this.ratingAMinutes.isEmpty() || this.ratingSMinutes.get() <= this.ratingAMinutes.get(),
					"rating_s_minutes", "must not be more than rating_a_minutes");
			return checks.problems();
		}
	}

	/**
	 * Loot of a trial (stage 5): the difficulty whose pools the tables roll, and the table of each kind of container on
	 * the map ({@code polnoch:polygon/supply_box}). A container without a table is empty.
	 */
	public record Loot(LootTable.Difficulty difficulty, Map<ContainerKind, Identifier> tables) {
		public static final Loot NONE = new Loot(LootTable.Difficulty.NORMAL, Map.of());

		public static final Codec<Loot> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Loot>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("difficulty", LootTable.Difficulty.CODEC, LootTable.Difficulty.NORMAL).forGetter(Loot::difficulty),
				PolnochCodecs.optional("tables", Codec.unboundedMap(ContainerKind.CODEC, Identifier.CODEC), Map.of()).forGetter(Loot::tables)
		).apply(instance, Loot::new)));
	}
}
