package dev.polnoch.player;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A habit («привычка»): content type {@code habit}, files {@code data/<namespace>/polnoch/habit/<name>.json}. A passive
 * card that changes the player's numbers (docs/BIBLE.md, «Привычки»); the twelve of the Bible are
 * {@code data/polnoch/polnoch/habit/*.json} and their ids are in {@link Habit}.
 *
 * <pre>
 * {"name": "trial.polnoch.habit.light_step", "description": "trial.polnoch.habit.light_step.description",
 *  "modifiers": [{"stat": "step_noise", "multiply": 0.7}]}
 * </pre>
 *
 * @param name        lang key of the name
 * @param description lang key of what it does
 * @param modifiers   what it changes
 */
public record HabitDefinition(String name, String description, List<Modifier> modifiers) {
	public static final Codec<HabitDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<HabitDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("name", Codec.STRING).forGetter(HabitDefinition::name),
			PolnochCodecs.field("description", Codec.STRING).forGetter(HabitDefinition::description),
			PolnochCodecs.field("modifiers", Modifier.CODEC.listOf()).forGetter(HabitDefinition::modifiers)
	).apply(instance, HabitDefinition::new)));

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.require(!this.name.isBlank(), "name", "must not be empty")
				.require(!this.description.isBlank(), "description", "must not be empty")
				.require(!this.modifiers.isEmpty(), "modifiers", "a habit changes at least one number");

		for (int i = 0; i < this.modifiers.size(); i++) {
			this.modifiers.get(i).validate("modifiers[" + i + "]", checks);
		}

		return checks.problems();
	}

	/**
	 * One change: a multiplied stat gets {@code multiply}, an added stat gets {@code add}.
	 *
	 * @param stat     which number
	 * @param multiply factor for a multiplied stat
	 * @param add      amount for an added stat
	 */
	public record Modifier(Stat stat, Optional<Double> multiply, Optional<Double> add) {
		public static final Codec<Modifier> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Modifier>mapCodec(instance -> instance.group(
				PolnochCodecs.field("stat", Stat.CODEC).forGetter(Modifier::stat),
				PolnochCodecs.optional("multiply", Codec.DOUBLE).forGetter(Modifier::multiply),
				PolnochCodecs.optional("add", Codec.DOUBLE).forGetter(Modifier::add)
		).apply(instance, Modifier::new)));

		public static Modifier times(Stat stat, double factor) {
			return new Modifier(stat, Optional.of(factor), Optional.empty());
		}

		public static Modifier plus(Stat stat, double amount) {
			return new Modifier(stat, Optional.empty(), Optional.of(amount));
		}

		void validate(String path, Checks checks) {
			if (this.stat.added()) {
				checks.require(this.multiply.isEmpty(), path + ".multiply", "stat '" + this.stat.id() + "' is added to, use \"add\"");
				checks.require(this.add.isPresent(), path, "stat '" + this.stat.id() + "' needs field 'add'");
				this.add.ifPresent(value -> checks.range(path + ".add", value, -10, 10));
			} else {
				checks.require(this.add.isEmpty(), path + ".add", "stat '" + this.stat.id() + "' is multiplied, use \"multiply\"");
				checks.require(this.multiply.isPresent(), path, "stat '" + this.stat.id() + "' needs field 'multiply'");
				this.multiply.ifPresent(value -> checks.range(path + ".multiply", value, 0.01, 10));
			}
		}
	}
}
