package dev.polnoch.trial.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.polnoch.Polnoch;
import dev.polnoch.trial.Round;

/**
 * The «режиссёр» of staged scenes. At stage 1 it plays the scenes of the trial JSON: actions at given
 * seconds (messages, sounds, doors, blocks), several scenes at once, and posts {@code scene_finished}
 * at the end. The hosts' scenes of stages 15–20 (camera paths, appearances) are built on top of it.
 */
public final class Director {
	private final Round round;
	private final Map<String, SceneDefinition> scenes;
	private final List<Running> running = new ArrayList<>();

	public Director(Round round, Map<String, SceneDefinition> scenes) {
		this.round = round;
		this.scenes = scenes;
	}

	/** Starts a scene; false if the trial has no such scene. */
	public boolean play(String id) {
		SceneDefinition scene = this.scenes.get(id);

		if (scene == null) {
			Polnoch.LOGGER.warn("Round #{}: no scene '{}'", this.round.id(), id);
			return false;
		}

		this.running.add(new Running(id, scene, this.round.ticks()));
		return true;
	}

	public void tick() {
		List<Running> finished = new ArrayList<>();

		// A step may start or stop scenes, so iterate over a copy.
		for (Running scene : List.copyOf(this.running)) {
			int elapsed = this.round.ticks() - scene.startTick;
			List<SceneDefinition.Step> steps = scene.definition.steps();

			while (scene.next < steps.size() && steps.get(scene.next).tick() <= elapsed && this.running.contains(scene)) {
				SceneDefinition.Step step = steps.get(scene.next++);

				for (ActionDefinition action : step.actions()) {
					this.round.script().run(action);
				}
			}

			if (scene.next >= steps.size()) {
				finished.add(scene);
			}
		}

		for (Running scene : finished) {
			if (this.running.remove(scene)) {
				this.round.post(TrialEvent.of(EventKind.SCENE_FINISHED, scene.id));
			}
		}
	}

	public boolean isPlaying(String id) {
		return this.running.stream().anyMatch(scene -> scene.id.equals(id));
	}

	public List<String> playing() {
		return this.running.stream().map(scene -> scene.id).toList();
	}

	public void stopAll() {
		this.running.clear();
	}

	private static final class Running {
		private final String id;
		private final SceneDefinition definition;
		private final int startTick;
		private int next;

		private Running(String id, SceneDefinition definition, int startTick) {
			this.id = id;
			this.definition = definition;
			this.startTick = startTick;
		}
	}
}
