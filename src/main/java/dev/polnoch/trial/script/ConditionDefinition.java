package dev.polnoch.trial.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A condition of a trigger. All conditions of a trigger must hold for its actions to run.
 *
 * <pre>
 * {"type": "task_completed", "task": "fuses"}            the task is done ("value": false = not done)
 * {"type": "stage_completed", "stage": "power"}
 * {"type": "flag", "flag": "alarm"}                      a flag set by an action ("value": false = not set)
 * {"type": "players_in_zone", "zone": "dock", "count": 2} at least count players in play are in the zone
 * {"type": "elapsed", "seconds": 120}                    at least that long since the round started playing
 * {"type": "active_players", "count": 2}                 at least count players still in play
 * </pre>
 */
public record ConditionDefinition(Type type, Optional<String> task, Optional<String> stage, Optional<String> flag, boolean value,
		Optional<String> zone, int count, double seconds) {
	public static final Codec<ConditionDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<ConditionDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("type", Type.CODEC).forGetter(ConditionDefinition::type),
			PolnochCodecs.optional("task", Codec.STRING).forGetter(ConditionDefinition::task),
			PolnochCodecs.optional("stage", Codec.STRING).forGetter(ConditionDefinition::stage),
			PolnochCodecs.optional("flag", Codec.STRING).forGetter(ConditionDefinition::flag),
			PolnochCodecs.optional("value", Codec.BOOL, true).forGetter(ConditionDefinition::value),
			PolnochCodecs.optional("zone", Codec.STRING).forGetter(ConditionDefinition::zone),
			PolnochCodecs.optional("count", Codec.INT, 1).forGetter(ConditionDefinition::count),
			PolnochCodecs.optional("seconds", Codec.DOUBLE, 0.0).forGetter(ConditionDefinition::seconds)
	).apply(instance, ConditionDefinition::new)));

	void validate(String path, ScriptRefs refs, Checks checks) {
		List<String> used = new ArrayList<>(List.of("type"));

		switch (this.type) {
			case TASK_COMPLETED -> {
				used.addAll(List.of("task", "value"));
				required(path, "task", this.task, checks).ifPresent(id -> refs.task(path + ".task", id, checks));
			}
			case STAGE_COMPLETED -> {
				used.addAll(List.of("stage", "value"));
				required(path, "stage", this.stage, checks).ifPresent(id -> refs.stage(path + ".stage", id, checks));
			}
			case FLAG -> {
				used.addAll(List.of("flag", "value"));
				required(path, "flag", this.flag, checks);
			}
			case PLAYERS_IN_ZONE -> {
				used.addAll(List.of("zone", "count"));
				required(path, "zone", this.zone, checks).ifPresent(id -> refs.zone(path + ".zone", id, checks));
				checks.require(this.count >= 0, path + ".count", "must not be negative, got " + this.count);
			}
			case ELAPSED -> {
				used.add("seconds");
				checks.require(this.seconds > 0, path + ".seconds", "must be greater than 0, got " + Checks.format(this.seconds));
			}
			case ACTIVE_PLAYERS -> {
				used.add("count");
				checks.require(this.count >= 0, path + ".count", "must not be negative, got " + this.count);
			}
		}

		unused(path, "task", this.task.isPresent(), used, checks);
		unused(path, "stage", this.stage.isPresent(), used, checks);
		unused(path, "flag", this.flag.isPresent(), used, checks);
		unused(path, "value", !this.value, used, checks);
		unused(path, "zone", this.zone.isPresent(), used, checks);
		unused(path, "count", this.count != 1, used, checks);
		unused(path, "seconds", this.seconds != 0, used, checks);
	}

	private Optional<String> required(String path, String field, Optional<String> value, Checks checks) {
		if (value.isEmpty()) {
			checks.problem(path, "condition '" + this.type.id() + "' needs field '" + field + "'");
		}

		return value;
	}

	private void unused(String path, String field, boolean present, List<String> used, Checks checks) {
		if (present && !used.contains(field)) {
			checks.problem(path + "." + field, "is not used by condition '" + this.type.id() + "'");
		}
	}

	public enum Type {
		TASK_COMPLETED,
		STAGE_COMPLETED,
		FLAG,
		PLAYERS_IN_ZONE,
		ELAPSED,
		ACTIVE_PLAYERS;

		public static final Codec<Type> CODEC = PolnochCodecs.enumCodec(Type.class, Type::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}
}
