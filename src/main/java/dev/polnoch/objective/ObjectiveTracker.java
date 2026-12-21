package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * Runs the stage and task graph of a round. A stage starts when the stages it requires are done; inside an
 * active stage a task starts when the tasks it requires are done. A stage is done when enough of its
 * non-optional tasks are; the trial is won when every stage is done.
 */
public final class ObjectiveTracker {
	private final RoundContext round;
	private final List<StageRuntime> stages = new ArrayList<>();
	private final Map<String, TaskRuntime> tasks = new LinkedHashMap<>();
	private boolean started;

	public ObjectiveTracker(RoundContext round, TrialDefinition definition) {
		this.round = round;

		for (int i = 0; i < definition.stages().size(); i++) {
			StageRuntime stage = new StageRuntime(definition.stages().get(i), i, definition.stageRequires(i));
			this.stages.add(stage);

			for (TaskDefinition taskDefinition : stage.definition().tasks()) {
				TaskRuntime task = TaskRuntime.create(taskDefinition, round, stage);
				task.attach(this);
				stage.add(task);
				this.tasks.put(task.id(), task);
			}
		}
	}

	/** Starts the stages that require nothing. */
	public void start() {
		if (!this.started) {
			this.started = true;
			activateReadyStages();
		}
	}

	public void tick() {
		for (StageRuntime stage : this.stages) {
			if (stage.status() == TaskRuntime.Status.ACTIVE) {
				for (TaskRuntime task : stage.tasks()) {
					if (task.status() == TaskRuntime.Status.ACTIVE) {
						task.tick();
					}
				}
			}
		}
	}

	/** A player in play used an object of the round. */
	public UseResult use(ServerPlayer player, RoundObject object) {
		UseResult result = UseResult.IGNORED;

		for (TaskRuntime task : List.copyOf(this.tasks.values())) {
			if (!task.ownsObject(object.id())) {
				continue;
			}

			UseResult taskResult = switch (task.status()) {
				case ACTIVE -> task.use(player, object);
				case DONE -> task.useAfterDone(player, object);
				case LOCKED -> {
					explainLocked(player, task);
					yield UseResult.CONSUME;
				}
			};

			if (taskResult.ordinal() > result.ordinal()) {
				result = taskResult;
			}
		}

		return result;
	}

	/**
	 * What a player sees aiming at an object of the round and how they use it: the hint of the first task that owns
	 * the object. Empty when no task uses the object (or none has anything more to offer).
	 */
	public Optional<ObjectUse> describe(ServerPlayer player, RoundObject object) {
		for (TaskRuntime task : this.tasks.values()) {
			if (!task.ownsObject(object.id())) {
				continue;
			}

			switch (task.status()) {
				case ACTIVE -> {
					return Optional.of(new ObjectUse(task.hint(player, object), task.holdLabel(player, object), task.holdTicks(player, object)));
				}
				case LOCKED -> {
					return Optional.of(new ObjectUse(Component.translatable("hud.polnoch.hint.locked"), Component.empty(), 0));
				}
				case DONE -> {
					Optional<Component> after = task.hintAfterDone(player, object);

					if (after.isPresent()) {
						return Optional.of(new ObjectUse(after.get(), Component.empty(), 0));
					}
				}
			}
		}

		return Optional.empty();
	}

	/**
	 * How an object of the round is used now.
	 *
	 * @param hint      the hint under the crosshair
	 * @param label     what holding does (next to the ring)
	 * @param holdTicks ticks to hold the use button; 0 — a click
	 */
	public record ObjectUse(Component hint, Component label, int holdTicks) {
	}

	/** The winch task (stage 15) that is active and turns with this object, if any. */
	public Optional<CrankTask> crank(String objectId) {
		for (TaskRuntime task : this.tasks.values()) {
			if (task instanceof CrankTask crank && task.status() == TaskRuntime.Status.ACTIVE && task.ownsObject(objectId)) {
				return Optional.of(crank);
			}
		}

		return Optional.empty();
	}

	/** Stage 16: the crane task that is active and driven from this console, if any. */
	public Optional<CraneTask> crane(String objectId) {
		for (TaskRuntime task : this.tasks.values()) {
			if (task instanceof CraneTask crane && task.status() == TaskRuntime.Status.ACTIVE && crane.definition().object().map(objectId::equals).orElse(false)) {
				return Optional.of(crane);
			}
		}

		return Optional.empty();
	}

	private void explainLocked(ServerPlayer player, TaskRuntime task) {
		Component message;

		if (task.stage().status() == TaskRuntime.Status.LOCKED) {
			message = Component.translatable("message.polnoch.trial.locked.stage", Component.translatable(task.stage().definition().title()));
		} else {
			String first = task.definition().requires().stream().filter(id -> !isTaskDone(id)).findFirst().orElse(task.id());
			message = Component.translatable("message.polnoch.trial.locked.task", Component.translatable(this.tasks.get(first).definition().title()));
		}

		this.round.actionBar(player, message);
	}

	void taskCompleted(TaskRuntime task, UUID player) {
		if (player != null) {
			this.round.creditTask(player);
			this.round.post(TrialEvent.of(EventKind.TASK_COMPLETED, task.id(), player));
		} else {
			this.round.post(TrialEvent.of(EventKind.TASK_COMPLETED, task.id()));
		}

		StageRuntime stage = task.stage();

		if (stage.status() == TaskRuntime.Status.ACTIVE) {
			activateReadyTasks(stage);

			if (stage.status() == TaskRuntime.Status.ACTIVE && stage.finished()) {
				completeStage(stage);
			}
		}
	}

	private void completeStage(StageRuntime stage) {
		stage.setStatus(TaskRuntime.Status.DONE);
		this.round.post(TrialEvent.of(EventKind.STAGE_COMPLETED, stage.id()));
		activateReadyStages();
	}

	private void activateReadyStages() {
		for (StageRuntime stage : this.stages) {
			if (stage.status() == TaskRuntime.Status.LOCKED && stage.requires().stream().allMatch(this::isStageDone)) {
				stage.setStatus(TaskRuntime.Status.ACTIVE);
				this.round.post(TrialEvent.of(EventKind.STAGE_STARTED, stage.id()));
				activateReadyTasks(stage);

				if (stage.status() == TaskRuntime.Status.ACTIVE && stage.finished()) {
					completeStage(stage);
				}
			}
		}
	}

	private void activateReadyTasks(StageRuntime stage) {
		for (TaskRuntime task : stage.tasks()) {
			if (task.status() == TaskRuntime.Status.LOCKED && task.definition().requires().stream().allMatch(this::isTaskDone)) {
				task.activate();
			}
		}
	}

	/**
	 * Completes a task without its conditions (command, trigger action). Only tasks of a started stage can
	 * be completed this way.
	 *
	 * @return false when there is no such task, it is done already, or its stage has not started
	 */
	public boolean completeTask(String id) {
		TaskRuntime task = this.tasks.get(id);

		if (task == null || task.isDone() || task.stage().status() == TaskRuntime.Status.LOCKED) {
			return false;
		}

		task.forceComplete();
		return true;
	}

	/** Completes every remaining task, stage by stage (debug). Returns how many tasks were completed. */
	public int completeAll() {
		int completed = 0;

		for (int guard = 0; guard < 1000 && !allDone(); guard++) {
			Optional<StageRuntime> stage = this.stages.stream().filter(s -> s.status() == TaskRuntime.Status.ACTIVE).findFirst();

			if (stage.isEmpty()) {
				break;
			}

			for (TaskRuntime task : stage.get().tasks()) {
				if (!task.isDone() && stage.get().status() == TaskRuntime.Status.ACTIVE) {
					task.forceComplete();
					completed++;
				}
			}
		}

		return completed;
	}

	/** Completes the tasks of the current stage (debug). */
	public int completeCurrentStage() {
		Optional<StageRuntime> stage = this.stages.stream().filter(s -> s.status() == TaskRuntime.Status.ACTIVE).findFirst();
		int completed = 0;

		if (stage.isPresent()) {
			for (TaskRuntime task : stage.get().tasks()) {
				if (!task.isDone() && stage.get().status() == TaskRuntime.Status.ACTIVE) {
					task.forceComplete();
					completed++;
				}
			}
		}

		return completed;
	}

	public void playerGone(UUID player) {
		for (TaskRuntime task : this.tasks.values()) {
			if (task.status() == TaskRuntime.Status.ACTIVE) {
				task.playerGone(player);
			}
		}
	}

	public boolean allDone() {
		return this.stages.stream().allMatch(StageRuntime::isDone);
	}

	public boolean isTaskDone(String id) {
		TaskRuntime task = this.tasks.get(id);
		return task != null && task.isDone();
	}

	public boolean isStageDone(String id) {
		return this.stages.stream().anyMatch(stage -> stage.id().equals(id) && stage.isDone());
	}

	/** The stage shown in the HUD: the first active one, or the last stage when everything is done. */
	public Optional<StageRuntime> currentStage() {
		Optional<StageRuntime> active = this.stages.stream().filter(stage -> stage.status() == TaskRuntime.Status.ACTIVE).findFirst();
		return active.isPresent() || this.stages.isEmpty() || !allDone() ? active : Optional.of(this.stages.getLast());
	}

	public List<StageRuntime> stages() {
		return List.copyOf(this.stages);
	}

	public Collection<TaskRuntime> tasks() {
		return List.copyOf(this.tasks.values());
	}

	public Optional<TaskRuntime> task(String id) {
		return Optional.ofNullable(this.tasks.get(id));
	}

	public int stagesDone() {
		return (int) this.stages.stream().filter(StageRuntime::isDone).count();
	}

	public int tasksDone() {
		return (int) this.tasks.values().stream().filter(TaskRuntime::isDone).count();
	}

	public int cooperativeDone() {
		return (int) this.tasks.values().stream().filter(task -> task.isDone() && task.cooperative()).count();
	}

	/** Where the things of a task a player may pick up lie now: the items of a collect task, the slips, the files (stage 17). */
	public List<BlockPos> pickupPositions(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task == null ? List.of() : task.pickups();
	}

	/** Stage 17: the files of a catalogue task or a task of the stacks, as the seed laid them out (tests, the bots). */
	public List<CaseFile> caseFiles(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof CatalogTask catalog ? catalog.files() : task instanceof ShelvesTask shelves ? shelves.files() : List.of();
	}

	/** Stage 17: the files whose slip has been read but whose card is not found (the wheel's hint, tests, the bots). */
	public List<CaseFile> wantedCards(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof CatalogTask catalog ? catalog.wanted() : List.of();
	}

	/** Stage 17: the files still in the stacks whose cards the team has found. */
	public List<CaseFile> filesInStacks() {
		for (TaskRuntime task : this.tasks.values()) {
			if (task instanceof ShelvesTask shelves && !shelves.isDone()) {
				return shelves.left();
			}
		}

		return List.of();
	}

	/** Stage 17: whether a post task has pressure in the line — a capsule can go now (tests, the bots). */
	public boolean postReady(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof PostTask post && post.ready();
	}

	/** Stage 16: where the loads of a crane task still lie (tests, the bots). */
	public List<BlockPos> loadPositions(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof CraneTask crane ? crane.loadPositions() : List.of();
	}

	/** Stage 16: whether a load hangs on the hook of a crane task (tests, the bots). */
	public boolean craneHooked(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof CraneTask crane && crane.hooked();
	}

	/** Stage 16: whether the lamp of a signal task is lit now — the moment to pull (tests, the bots). */
	public boolean signalLit(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof SignalTask signal && signal.lit();
	}

	/** Stage 16: loads a haul task has had so far (tests, the bots). */
	public int hauled(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof HaulTask haul ? haul.hauled() : 0;
	}

	/** The button order of a puzzle task (tests, debug). */
	public List<String> puzzleCode(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof PuzzleTask puzzle ? puzzle.code() : List.of();
	}

	/** Players carrying the load of a carry task (tests, HUD). */
	public List<UUID> carriers(String taskId) {
		TaskRuntime task = this.tasks.get(taskId);
		return task instanceof CarryTask carry ? carry.carriers() : List.of();
	}

	/** Whether the player carries a load of any task now: the round keeps such a player at a walk. */
	public boolean carrying(UUID player) {
		for (TaskRuntime task : this.tasks.values()) {
			if (task instanceof CarryTask carry && carry.carries(player)) {
				return true;
			}
		}

		return false;
	}
}
