package dev.polnoch.trial.script;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.RoundState;

/**
 * "When this happens and these conditions hold, do that."
 *
 * <pre>
 * {"event": "zone_entered", "id": "storage", "once": true,
 *  "conditions": [{"type": "task_completed", "task": "fuses", "value": false}],
 *  "actions": [{"type": "message", "text": "trial.polnoch.polygon_0.msg.storage", "display": "actionbar"}]}
 * </pre>
 *
 * @param event      the event kind to react to
 * @param id         only events with this id (stage, task, zone, timer...); absent = any
 * @param conditions all must hold
 * @param actions    run in order
 * @param once       fire at most once per round (default) or every time
 */
public record TriggerDefinition(EventKind event, Optional<String> id, List<ConditionDefinition> conditions, List<ActionDefinition> actions, boolean once) {
	public static final Codec<TriggerDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<TriggerDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("event", EventKind.CODEC).forGetter(TriggerDefinition::event),
			PolnochCodecs.optional("id", Codec.STRING).forGetter(TriggerDefinition::id),
			PolnochCodecs.optional("conditions", ConditionDefinition.CODEC.listOf(), List.of()).forGetter(TriggerDefinition::conditions),
			PolnochCodecs.field("actions", ActionDefinition.CODEC.listOf()).forGetter(TriggerDefinition::actions),
			PolnochCodecs.optional("once", Codec.BOOL, true).forGetter(TriggerDefinition::once)
	).apply(instance, TriggerDefinition::new)));

	public boolean matches(TrialEvent event) {
		return event.kind() == this.event && this.id.map(expected -> expected.equals(event.id())).orElse(true);
	}

	public void validate(String path, ScriptRefs refs, Checks checks) {
		checks.require(!this.actions.isEmpty(), path + ".actions", "a trigger needs at least one action");
		this.id.ifPresent(value -> validateId(path + ".id", value, refs, checks));

		for (int i = 0; i < this.conditions.size(); i++) {
			this.conditions.get(i).validate(path + ".conditions[" + i + "]", refs, checks);
		}

		for (int i = 0; i < this.actions.size(); i++) {
			this.actions.get(i).validate(path + ".actions[" + i + "]", refs, checks);
		}
	}

	private void validateId(String path, String value, ScriptRefs refs, Checks checks) {
		switch (this.event) {
			case STATE_CHANGED -> checks.require(RoundState.byId(value).isPresent(), path,
					PolnochCodecs.unknownValue(value, RoundState.ids()) + " for event 'state_changed'");
			case STAGE_STARTED, STAGE_COMPLETED -> refs.stage(path, value, checks);
			case TASK_ACTIVATED, TASK_COMPLETED -> refs.task(path, value, checks);
			case OBJECT_USED -> checks.require(refs.map().object(value).isPresent() || refs.tasks().stream().anyMatch(task -> value.startsWith(task + "#")),
					path, "object '" + value + "' is not on map " + refs.map().id());
			case ZONE_ENTERED, ZONE_LEFT -> refs.zone(path, value, checks);
			case TIMER_FIRED -> refs.timer(path, value, checks);
			case ROLE_CHANGED -> checks.require(PlayerRole.byId(value).isPresent(), path,
					PolnochCodecs.unknownValue(value, PlayerRole.ids()) + " for event 'role_changed'");
			case SCENE_FINISHED -> refs.scene(path, value, checks);
			case PLAYER_LEFT, PLAYER_REJOINED -> {
				// Player names are not known in advance.
			}
			case NOISE -> checks.require(Arrays.stream(NoiseKind.values()).anyMatch(kind -> kind.id().equals(value)), path,
					PolnochCodecs.unknownValue(value, Arrays.stream(NoiseKind.values()).map(NoiseKind::id).toList()) + " for event 'noise'");
			case POWER_ON, POWER_OFF -> refs.section(path, value, checks);
			default -> {
				// The events of what players and enemies do (stage 22) have ids that are not known in advance.
			}
		}
	}
}
