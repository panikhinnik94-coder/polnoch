package dev.polnoch.trial.script;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A staged scene for the {@code Director}: actions at given seconds from the start of the scene.
 * At stage 1 a scene is messages, sounds and changes of the map; camera paths and the hosts'
 * appearances hang on the same steps later (stages 15–20).
 */
public record SceneDefinition(List<Step> steps) {
	public static final Codec<SceneDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<SceneDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("steps", Step.CODEC.listOf()).forGetter(SceneDefinition::steps)
	).apply(instance, SceneDefinition::new)));

	/** Length of the scene in ticks (time of its last step). */
	public int lengthTicks() {
		return this.steps.stream().mapToInt(Step::tick).max().orElse(0);
	}

	public void validate(String path, ScriptRefs refs, Checks checks) {
		checks.require(!this.steps.isEmpty(), path + ".steps", "a scene needs at least one step");
		double previous = -1;

		for (int i = 0; i < this.steps.size(); i++) {
			Step step = this.steps.get(i);
			String stepPath = path + ".steps[" + i + "]";
			checks.require(step.at() >= 0 && step.at() <= 600, stepPath + ".at", "must be between 0 and 600, got " + Checks.format(step.at()));
			checks.require(step.at() >= previous, stepPath + ".at", "steps must be in time order, got " + Checks.format(step.at()) + " after " + Checks.format(previous));
			checks.require(!step.actions().isEmpty(), stepPath + ".actions", "a step needs at least one action");
			previous = step.at();

			for (int j = 0; j < step.actions().size(); j++) {
				step.actions().get(j).validate(stepPath + ".actions[" + j + "]", refs, checks);
			}
		}
	}

	/**
	 * @param at      seconds from the start of the scene
	 * @param actions run in order
	 */
	public record Step(double at, List<ActionDefinition> actions) {
		public static final Codec<Step> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Step>mapCodec(instance -> instance.group(
				PolnochCodecs.field("at", Codec.DOUBLE).forGetter(Step::at),
				PolnochCodecs.field("actions", ActionDefinition.CODEC.listOf()).forGetter(Step::actions)
		).apply(instance, Step::new)));

		public int tick() {
			return (int) Math.round(this.at * 20);
		}
	}
}
