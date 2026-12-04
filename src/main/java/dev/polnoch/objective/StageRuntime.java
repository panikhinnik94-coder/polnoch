package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.List;

/** A stage of a running round and its tasks. */
public final class StageRuntime {
	private final StageDefinition definition;
	private final int index;
	private final List<String> requires;
	private final List<TaskRuntime> tasks = new ArrayList<>();
	private TaskRuntime.Status status = TaskRuntime.Status.LOCKED;

	StageRuntime(StageDefinition definition, int index, List<String> requires) {
		this.definition = definition;
		this.index = index;
		this.requires = List.copyOf(requires);
	}

	public StageDefinition definition() {
		return this.definition;
	}

	public String id() {
		return this.definition.id();
	}

	/** Position in the trial, from 0. */
	public int index() {
		return this.index;
	}

	public List<String> requires() {
		return this.requires;
	}

	public List<TaskRuntime> tasks() {
		return List.copyOf(this.tasks);
	}

	public TaskRuntime.Status status() {
		return this.status;
	}

	public boolean isDone() {
		return this.status == TaskRuntime.Status.DONE;
	}

	void add(TaskRuntime task) {
		this.tasks.add(task);
	}

	void setStatus(TaskRuntime.Status status) {
		this.status = status;
	}

	/** Whether enough non-optional tasks are done to finish the stage. */
	boolean finished() {
		long done = this.tasks.stream().filter(task -> !task.definition().optional() && task.isDone()).count();
		return done >= this.definition.tasksToFinish();
	}
}
