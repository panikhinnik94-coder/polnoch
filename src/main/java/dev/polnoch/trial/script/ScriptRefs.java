package dev.polnoch.trial.script;

import java.util.Set;

import dev.polnoch.data.Checks;
import dev.polnoch.map.MapTemplate;

/**
 * What a trial script may refer to; used to validate triggers, timers and scenes against the trial
 * and its map.
 */
public record ScriptRefs(Set<String> tasks, Set<String> stages, Set<String> timers, Set<String> scenes, MapTemplate map, Set<String> sections,
		Set<String> lifts) {
	/** v0.5.1: a cabin of a lift of the trial (the script sends the lift from it). */
	void lift(String path, String zone, Checks checks) {
		checks.require(this.lifts.contains(zone), path, "zone '" + zone + "' is not the cabin of a lift of the trial (cabins: "
				+ String.join(", ", this.lifts) + ")");
	}

	/** A power section of the trial (stage 15); {@code *} is every one. */
	void section(String path, String id, Checks checks) {
		checks.require(id.equals("*") && !this.sections.isEmpty() || this.sections.contains(id), path,
				"power section '" + id + "' is not in the trial (sections: " + String.join(", ", this.sections) + ")");
	}

	/** A patrol route of the map (stage 15: the script sends an enemy along it). */
	void route(String path, String id, Checks checks) {
		checks.require(this.map.route(id).isPresent(), path, "route '" + id + "' is not on map " + this.map.id()
				+ " (routes: " + String.join(", ", this.map.routes().keySet()) + ")");
	}

	void task(String path, String id, Checks checks) {
		checks.require(this.tasks.contains(id), path, "task '" + id + "' is not in the trial (tasks: " + String.join(", ", this.tasks) + ")");
	}

	void stage(String path, String id, Checks checks) {
		checks.require(this.stages.contains(id), path, "stage '" + id + "' is not in the trial (stages: " + String.join(", ", this.stages) + ")");
	}

	void timer(String path, String id, Checks checks) {
		checks.require(this.timers.contains(id), path, "timer '" + id + "' is not in the trial (timers: " + String.join(", ", this.timers) + ")");
	}

	void scene(String path, String id, Checks checks) {
		checks.require(this.scenes.contains(id), path, "scene '" + id + "' is not in the trial (scenes: " + String.join(", ", this.scenes) + ")");
	}

	void zone(String path, String id, Checks checks) {
		checks.require(this.map.zone(id).isPresent(), path, "zone '" + id + "' is not on map " + this.map.id()
				+ " (zones: " + String.join(", ", this.map.zones().keySet()) + ")");
	}

	void object(String path, String id, Checks checks) {
		if (id.endsWith(MapTemplate.GROUP_SUFFIX)) {
			// A group: every object whose id starts so (see Round#objectsNamed).
			String prefix = id.substring(0, id.length() - MapTemplate.GROUP_SUFFIX.length());
			checks.require(!prefix.isEmpty() && this.map.objects().keySet().stream().anyMatch(name -> name.startsWith(prefix)), path,
					"no object of map " + this.map.id() + " starts with '" + prefix + "'");
			return;
		}

		checks.require(this.map.object(id).isPresent(), path, "object '" + id + "' is not on map " + this.map.id()
				+ " (objects: " + String.join(", ", this.map.objects().keySet()) + ")");
	}
}
