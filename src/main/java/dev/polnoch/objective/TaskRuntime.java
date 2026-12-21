package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * A task of a running round. Subclasses implement one {@link TaskType}; the {@link ObjectiveTracker}
 * decides when a task starts and what its completion unlocks.
 */
public abstract class TaskRuntime {
	protected final TaskDefinition definition;
	protected final RoundContext round;
	protected final StageRuntime stage;
	private ObjectiveTracker tracker;
	private Status status = Status.LOCKED;

	protected TaskRuntime(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		this.definition = definition;
		this.round = round;
		this.stage = stage;
	}

	static TaskRuntime create(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		return switch (definition.type()) {
			case INTERACT -> new InteractTask(definition, round, stage);
			case COLLECT -> new CollectTask(definition, round, stage);
			case DELIVER -> new DeliverTask(definition, round, stage);
			case CARRY_TOGETHER -> new CarryTask(definition, round, stage);
			case HOLD_ZONE -> new HoldZoneTask(definition, round, stage);
			case PUZZLE -> new PuzzleTask(definition, round, stage);
			case ESCAPE -> new EscapeTask(definition, round, stage);
			case CRANK -> new CrankTask(definition, round, stage);
			case HAUL -> new HaulTask(definition, round, stage);
			case CRANE -> new CraneTask(definition, round, stage);
			case SIGNAL -> new SignalTask(definition, round, stage);
			case CATALOG -> new CatalogTask(definition, round, stage);
			case SHELVES -> new ShelvesTask(definition, round, stage);
			case POST -> new PostTask(definition, round, stage);
		};
	}

	void attach(ObjectiveTracker tracker) {
		this.tracker = tracker;
	}

	public TaskDefinition definition() {
		return this.definition;
	}

	public String id() {
		return this.definition.id();
	}

	public StageRuntime stage() {
		return this.stage;
	}

	public Status status() {
		return this.status;
	}

	public boolean isDone() {
		return this.status == Status.DONE;
	}

	/** Progress shown in the HUD: {@code progress()/target()}. */
	public abstract int progress();

	public abstract int target();

	/** Whether this task reacts to the object (to explain why a locked object does nothing). */
	public abstract boolean ownsObject(String objectId);

	/**
	 * The things that glow for the task while it is active ({@code trial.RoundMarks}), besides the items it has laid out:
	 * by default every object of its definition (stage 17: a catalogue keeps its drawers to itself).
	 */
	public List<String> markedObjects() {
		List<String> objects = new ArrayList<>(this.definition.objects());
		this.definition.object().ifPresent(objects::add);
		this.definition.hint().ifPresent(objects::add);
		return objects;
	}

	/** Where the things of the task a player may pick up lie now, in the world (they glow, the bots go there). */
	public List<BlockPos> pickups() {
		return List.of();
	}

	/** A task done by several players at once (counted for teamwork in the results). */
	public boolean cooperative() {
		return false;
	}

	final void activate() {
		if (this.status != Status.LOCKED) {
			return;
		}

		this.status = Status.ACTIVE;
		onActivate();
		this.round.post(TrialEvent.of(EventKind.TASK_ACTIVATED, id()));
	}

	/** Marks the task done; the tracker unlocks what depends on it. */
	protected final void complete(ServerPlayer by) {
		if (this.status == Status.DONE) {
			return;
		}

		this.status = Status.DONE;
		onComplete();
		this.tracker.taskCompleted(this, by == null ? null : by.getUUID());
	}

	/** Completion forced by a command or an action; skips the task's own conditions. */
	final void forceComplete() {
		if (this.status == Status.LOCKED) {
			this.status = Status.ACTIVE;
			onActivate();
		}

		complete(null);
	}

	protected void onActivate() {
	}

	protected void onComplete() {
	}

	protected void tick() {
	}

	/** A player used one of the task's objects while the task is active. */
	protected UseResult use(ServerPlayer player, RoundObject object) {
		return UseResult.IGNORED;
	}

	/** A player used one of the task's objects after the task was done. */
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		return UseResult.CONSUME;
	}

	/** A player disconnected, dropped out or escaped. */
	protected void playerGone(UUID player) {
	}

	protected List<ServerPlayer> playersInPlay() {
		return this.round.playersInPlay();
	}

	/** Players a task needs: what it asks for, but never more than the players on their feet (and at least one). */
	protected int playersNeeded() {
		return Math.max(1, Math.min(this.definition.playersNeeded(), this.round.playersAble().size()));
	}

	protected Component title() {
		return Component.translatable(this.definition.title());
	}

	/** The hint a player sees aiming at one of the task's objects while the task is active. */
	public Component hint(ServerPlayer player, RoundObject object) {
		return Component.translatable(holdTicks(player, object) > 0 ? "hud.polnoch.hint.hold" : "hud.polnoch.hint.click", title());
	}

	/** What a player does while holding the button on the object (next to the ring). */
	public Component holdLabel(ServerPlayer player, RoundObject object) {
		return title();
	}

	/** Ticks a player holds the use button on the object to use it; 0 — a click is enough. */
	public int holdTicks(ServerPlayer player, RoundObject object) {
		return isDone() ? 0 : this.definition.holdTicks();
	}

	/** The hint after the task is done; empty — the object has nothing more to offer. */
	public Optional<Component> hintAfterDone(ServerPlayer player, RoundObject object) {
		return Optional.empty();
	}

	public enum Status {
		LOCKED,
		ACTIVE,
		DONE
	}
}
