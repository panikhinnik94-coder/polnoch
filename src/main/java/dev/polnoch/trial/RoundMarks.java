package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.net.ObjectiveMarksPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.objective.StageRuntime;
import dev.polnoch.objective.TaskDefinition;
import dev.polnoch.objective.TaskRuntime;

/**
 * The marks of the things the current tasks want (v0.5.1, the playtest of v0.5.0: they did not stand out of the
 * clutter): every {@value #EVERY} ticks the round looks at the active tasks of its stage — the items of a collect task
 * still lying at their slots, the objects of the others (a fuse box, the analyzer, the winch, the buttons of a code lock
 * and its note) — and tells its players' clients when that changes ({@link ObjectiveMarksPayload}). The clients draw a
 * soft glow round them near the player and through the night vision device, as strong as the difficulty's
 * {@code objective_glow} and the player's own setting allow. A task done, its marks go.
 */
public final class RoundMarks {
	/** The marks are looked at this often, ticks. */
	static final int EVERY = 10;

	private final Round round;
	private final Set<UUID> told = new HashSet<>();
	private List<ObjectiveMarksPayload.Mark> sent = List.of();
	private int ticks;

	RoundMarks(Round round) {
		this.round = round;
	}

	void tick() {
		if (++this.ticks % EVERY != 0) {
			return;
		}

		List<ObjectiveMarksPayload.Mark> marks = marks();
		boolean changed = !marks.equals(this.sent);
		this.sent = marks;
		ObjectiveMarksPayload payload = payload();

		for (ServerPlayer player : this.round.connectedPlayers()) {
			if (changed | this.told.add(player.getUUID())) {
				PolnochNetwork.send(player, payload);
			}
		}
	}

	/** What a client is told now. */
	public ObjectiveMarksPayload payload() {
		return new ObjectiveMarksPayload((float) this.round.difficulty().objectiveGlow(), this.sent);
	}

	/** The marks as they were last sent (tests). */
	public List<ObjectiveMarksPayload.Mark> sent() {
		return this.sent;
	}

	/** The things the active tasks of the current stage want now. */
	List<ObjectiveMarksPayload.Mark> marks() {
		List<ObjectiveMarksPayload.Mark> marks = new ArrayList<>();
		StageRuntime stage = this.round.objectives().currentStage().orElse(null);

		if (stage == null) {
			return marks;
		}

		for (TaskRuntime task : stage.tasks()) {
			if (task.status() != TaskRuntime.Status.ACTIVE) {
				continue;
			}

			TaskDefinition definition = task.definition();

			for (BlockPos pos : this.round.objectives().pickupPositions(task.id())) {
				marks.add(new ObjectiveMarksPayload.Mark(pos, ObjectiveMarksPayload.ITEM));
			}

			List<String> objects = new ArrayList<>(definition.objects());
			definition.object().ifPresent(objects::add);
			definition.hint().ifPresent(objects::add);

			for (String name : objects) {
				for (RoundObject object : this.round.objectsNamed(name)) {
					marks.add(new ObjectiveMarksPayload.Mark(object.pos(), ObjectiveMarksPayload.OBJECT));
				}
			}
		}

		return marks.size() > ObjectiveMarksPayload.MAX ? List.copyOf(marks.subList(0, ObjectiveMarksPayload.MAX)) : List.copyOf(marks);
	}

	/** A player came into the pavilion (or back): the marks again. */
	void enter(ServerPlayer player) {
		this.told.add(player.getUUID());
		PolnochNetwork.send(player, payload());
	}

	/** The round is over: the clients forget the marks. */
	void clear() {
		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, ObjectiveMarksPayload.NONE);
		}

		this.told.clear();
		this.sent = List.of();
	}
}
