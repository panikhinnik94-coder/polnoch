package dev.polnoch.gear;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A module («модуль»): content type {@code module}, files {@code data/<namespace>/polnoch/module/<name>.json}. The active
 * ability a player takes into a round, one per player, with three upgrade levels (docs/BIBLE.md, «Модули» and «Числа
 * снаряжения»). {@code levels} has exactly four entries: the base module and each upgrade, every one complete.
 *
 * <pre>
 * {"name": "module.polnoch.spark", "description": "module.polnoch.spark.description", "effect": "spark",
 *  "levels": [{"cooldown_seconds": 45, "range": 5, "angle": 70, "seconds": 4, "noise": 10}, ...]}
 * </pre>
 *
 * @param name        lang key of the name
 * @param description lang key of what it does
 * @param effect      what it does
 * @param levels      the base and the three upgrades
 */
public record ModuleDefinition(String name, String description, Effect effect, List<Level> levels) {
	/** Levels a module has: the base and three upgrades. */
	public static final int LEVELS = 4;

	public static final Codec<ModuleDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<ModuleDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("name", Codec.STRING).forGetter(ModuleDefinition::name),
			PolnochCodecs.field("description", Codec.STRING).forGetter(ModuleDefinition::description),
			PolnochCodecs.field("effect", Effect.CODEC).forGetter(ModuleDefinition::effect),
			PolnochCodecs.field("levels", Level.CODEC.listOf()).forGetter(ModuleDefinition::levels)
	).apply(instance, ModuleDefinition::new)));

	/** The numbers of a level, 0 (base) to 3; out of range is clamped. */
	public Level level(int level) {
		return this.levels.get(Math.clamp(level, 0, this.levels.size() - 1));
	}

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.require(!this.name.isBlank(), "name", "must not be empty")
				.require(!this.description.isBlank(), "description", "must not be empty")
				.require(this.levels.size() == LEVELS, "levels", "a module has exactly " + LEVELS + " levels (the base and three upgrades), got "
						+ this.levels.size());

		for (int i = 0; i < this.levels.size(); i++) {
			this.levels.get(i).validate("levels[" + i + "]", this.effect, checks);
		}

		return checks.problems();
	}

	/**
	 * The numbers of one level. Which fields an effect uses — at {@link Effect}; the others must stay at 0.
	 *
	 * @param cooldownSeconds a used charge comes back after this long
	 * @param charges         uses before the cooldown must run
	 * @param range           reach: of the spark's cone, of putting a snare down
	 * @param radius          size: of the area «Бодрость» and «Эхо» cover, of the smoke cloud
	 * @param angle           full angle of the spark's cone, degrees
	 * @param seconds         how long: a stun, a speed-up, the echo, the cloud, the decoy, a snare's hold
	 * @param noise           radius of its noise: the spark's crack, the canister landing, each chirp of the decoy
	 * @param healStages      wound stages «Бодрость» heals
	 * @param speedPercent    how much faster «Бодрость» makes allies
	 * @param slowPercent     how much slower the smoke makes enemies in it
	 * @param throwSpeed      how fast the canister or the decoy is thrown, blocks per tick
	 * @param intervalSeconds how often the decoy chirps
	 * @param perks           what an upgrade adds that is not a number
	 */
	public record Level(double cooldownSeconds, int charges, double range, double radius, double angle, double seconds, double noise, int healStages,
			int speedPercent, int slowPercent, double throwSpeed, double intervalSeconds, List<Perk> perks) {
		public static final Codec<Level> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Level>mapCodec(instance -> instance.group(
				PolnochCodecs.field("cooldown_seconds", Codec.DOUBLE).forGetter(Level::cooldownSeconds),
				PolnochCodecs.optional("charges", Codec.INT, 1).forGetter(Level::charges),
				PolnochCodecs.optional("range", Codec.DOUBLE, 0.0).forGetter(Level::range),
				PolnochCodecs.optional("radius", Codec.DOUBLE, 0.0).forGetter(Level::radius),
				PolnochCodecs.optional("angle", Codec.DOUBLE, 0.0).forGetter(Level::angle),
				PolnochCodecs.optional("seconds", Codec.DOUBLE, 0.0).forGetter(Level::seconds),
				PolnochCodecs.optional("noise", Codec.DOUBLE, 0.0).forGetter(Level::noise),
				PolnochCodecs.optional("heal_stages", Codec.INT, 0).forGetter(Level::healStages),
				PolnochCodecs.optional("speed_percent", Codec.INT, 0).forGetter(Level::speedPercent),
				PolnochCodecs.optional("slow_percent", Codec.INT, 0).forGetter(Level::slowPercent),
				PolnochCodecs.optional("throw_speed", Codec.DOUBLE, 0.0).forGetter(Level::throwSpeed),
				PolnochCodecs.optional("interval_seconds", Codec.DOUBLE, 0.0).forGetter(Level::intervalSeconds),
				PolnochCodecs.optional("perks", Perk.CODEC.listOf(), List.of()).forGetter(Level::perks)
		).apply(instance, Level::new)));

		public boolean has(Perk perk) {
			return this.perks.contains(perk);
		}

		public int cooldownTicks() {
			return Math.max(1, (int) Math.round(this.cooldownSeconds * 20));
		}

		public int ticks() {
			return Math.max(1, (int) Math.round(this.seconds * 20));
		}

		void validate(String path, Effect effect, Checks checks) {
			checks.range(path + ".cooldown_seconds", this.cooldownSeconds, 1, 600)
					.range(path + ".charges", this.charges, 1, 3)
					.range(path + ".range", this.range, 0, 32)
					.range(path + ".radius", this.radius, 0, 64)
					.range(path + ".angle", this.angle, 0, 360)
					.range(path + ".seconds", this.seconds, 0, 120)
					.range(path + ".noise", this.noise, 0, 64)
					.range(path + ".heal_stages", this.healStages, 0, 3)
					.range(path + ".speed_percent", this.speedPercent, 0, 200)
					.range(path + ".slow_percent", this.slowPercent, 0, 90)
					.range(path + ".throw_speed", this.throwSpeed, 0, 4)
					.range(path + ".interval_seconds", this.intervalSeconds, 0, 30);

			for (String field : effect.required()) {
				checks.require(value(field) > 0, path + "." + field, "effect '" + effect.id() + "' needs it greater than 0");
			}

			for (String field : List.of("range", "radius", "angle", "seconds", "noise", "heal_stages", "speed_percent", "slow_percent", "throw_speed",
					"interval_seconds")) {
				if (value(field) != 0 && !effect.required().contains(field) && !effect.optional().contains(field)) {
					checks.problem(path + "." + field, "is not used by effect '" + effect.id() + "'");
				}
			}

			for (Perk perk : this.perks) {
				checks.require(effect.perks().contains(perk), path + ".perks", "perk '" + perk.id() + "' is not one of effect '" + effect.id() + "' "
						+ effect.perks().stream().map(Perk::id).toList());
			}
		}

		private double value(String field) {
			return switch (field) {
				case "range" -> this.range;
				case "radius" -> this.radius;
				case "angle" -> this.angle;
				case "seconds" -> this.seconds;
				case "noise" -> this.noise;
				case "heal_stages" -> this.healStages;
				case "speed_percent" -> this.speedPercent;
				case "slow_percent" -> this.slowPercent;
				case "throw_speed" -> this.throwSpeed;
				case "interval_seconds" -> this.intervalSeconds;
				default -> throw new IllegalArgumentException(field);
			};
		}
	}

	/** What a module does; the fields of a {@link Level} it needs and may use, and its perks. */
	public enum Effect {
		/** «Искра»: stuns the enemies in a cone in front of the player. */
		SPARK(List.of("range", "angle", "seconds"), List.of("noise"), Set.of()),
		/** «Бодрость»: heals and speeds up the allies around (the player too). */
		VIGOR(List.of("radius"), List.of("heal_stages", "speed_percent", "seconds"), Set.of(Perk.REVIVE, Perk.CURE_CLOUDING)),
		/** «Эхо»: shows enemies and things through walls for a while. */
		ECHO(List.of("radius", "seconds"), List.of(), Set.of(Perk.SHOW_TRAPS, Perk.TEAM)),
		/** «Туман»: a thrown canister makes a smoke cloud; enemies in it lose their target and see nothing through it. */
		FOG(List.of("radius", "seconds", "throw_speed"), List.of("noise", "slow_percent"), Set.of(Perk.SILENT)),
		/** «Сверчок»: a thrown decoy chirps and draws enemies. */
		CRICKET(List.of("seconds", "interval_seconds", "throw_speed", "noise"), List.of(), Set.of(Perk.VOICE)),
		/** «Капкан»: a snare on the floor holds the first enemy that steps in. */
		SNARE(List.of("range", "seconds"), List.of("noise"), Set.of(Perk.HIDDEN));

		public static final Codec<Effect> CODEC = PolnochCodecs.enumCodec(Effect.class, Effect::id);

		private final List<String> required;
		private final List<String> optional;
		private final Set<Perk> perks;

		Effect(List<String> required, List<String> optional, Set<Perk> perks) {
			this.required = required;
			this.optional = optional;
			this.perks = perks;
		}

		public List<String> required() {
			return this.required;
		}

		public List<String> optional() {
			return this.optional;
		}

		public Set<Perk> perks() {
			return this.perks;
		}

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	/** What an upgrade adds besides numbers. */
	public enum Perk {
		/** «Бодрость»: helps unconscious allies in the radius up. */
		REVIVE,
		/** «Бодрость»: ends the clouding of allies. */
		CURE_CLOUDING,
		/** «Эхо»: shows traps and loud floors too. */
		SHOW_TRAPS,
		/** «Эхо»: the marks are shown to the whole team. */
		TEAM,
		/** «Туман»: the canister lands without a sound. */
		SILENT,
		/** «Сверчок»: the decoy speaks with the player's voice (until Simple Voice Chat, stage 10, a voice-like noise). */
		VOICE,
		/** «Капкан»: enemies do not see the snare and do not step around it. */
		HIDDEN;

		public static final Codec<Perk> CODEC = PolnochCodecs.enumCodec(Perk.class, Perk::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}
}
