package dev.polnoch.objective;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.map.MapTemplate;

/**
 * A stage of a trial: a group of tasks shown together. Stages form a graph: a stage starts when every
 * stage in {@code requires} is done (by default, the stage before it in the list). The trial is won when
 * every stage is done.
 *
 * @param id            id unique within the trial
 * @param title         lang key of the stage title
 * @param tasks         the tasks; inside a stage they form a graph through {@link TaskDefinition#requires()}
 * @param requires      stages that must be done first; absent = the previous stage, empty list = none
 * @param requiredTasks how many non-optional tasks finish the stage; absent = all of them
 */
public record StageDefinition(String id, String title, List<TaskDefinition> tasks, Optional<List<String>> requires, Optional<Integer> requiredTasks) {
	public static final Codec<StageDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<StageDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("id", Codec.STRING).forGetter(StageDefinition::id),
			PolnochCodecs.field("title", Codec.STRING).forGetter(StageDefinition::title),
			PolnochCodecs.field("tasks", TaskDefinition.CODEC.listOf()).forGetter(StageDefinition::tasks),
			PolnochCodecs.optional("requires", Codec.STRING.listOf()).forGetter(StageDefinition::requires),
			PolnochCodecs.optional("required_tasks", Codec.INT).forGetter(StageDefinition::requiredTasks)
	).apply(instance, StageDefinition::new)));

	/** Non-optional tasks needed to finish the stage. */
	public int tasksToFinish() {
		int mandatory = (int) this.tasks.stream().filter(task -> !task.optional()).count();
		return this.requiredTasks.map(count -> Math.min(count, mandatory)).orElse(mandatory);
	}

	public void validate(String path, MapTemplate map, Checks checks) {
		checks.require(TaskDefinition.ID.matcher(this.id).matches(), path + ".id", "must match [a-z0-9_]+, got '" + this.id + "'");
		checks.require(!this.title.isBlank(), path + ".title", "must not be empty");
		checks.require(!this.tasks.isEmpty(), path + ".tasks", "a stage needs at least one task");

		Set<String> ids = new HashSet<>();

		for (TaskDefinition task : this.tasks) {
			ids.add(task.id());
		}

		long mandatory = this.tasks.stream().filter(task -> !task.optional()).count();
		checks.require(mandatory >= 1, path + ".tasks", "a stage needs at least one task that is not optional");
		this.requiredTasks.ifPresent(count -> checks.require(count >= 1 && count <= mandatory, path + ".required_tasks",
				"must be between 1 and the " + mandatory + " non-optional tasks, got " + count));

		for (int i = 0; i < this.tasks.size(); i++) {
			TaskDefinition task = this.tasks.get(i);
			String taskPath = path + ".tasks[" + i + "] (" + task.id() + ")";
			task.validate(taskPath, map, checks);

			for (String required : task.requires()) {
				checks.require(ids.contains(required), taskPath + ".requires",
						"task '" + required + "' is not in stage '" + this.id + "' (tasks: " + String.join(", ", ids) + ")");
				checks.require(!required.equals(task.id()), taskPath + ".requires", "a task cannot require itself");
			}
		}

		Map<String, List<String>> graph = new HashMap<>();

		for (TaskDefinition task : this.tasks) {
			graph.put(task.id(), task.requires());
		}

		Graphs.findCycle(graph).ifPresent(cycle -> checks.problem(path + ".tasks", "tasks require each other in a loop: " + String.join(" -> ", cycle)));
	}
}
