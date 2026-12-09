package dev.polnoch.client.enemy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.polnoch.enemy.model.AnimationSet;
import dev.polnoch.enemy.model.Clip;
import dev.polnoch.enemy.model.EntityModels;

/**
 * An animation set made quick to play: its bones numbered (every bone a clip moves, and the bones the game turns
 * itself), and every clip's tracks by bone number. Poses ({@link Pose}) and the render state keep three numbers a bone
 * in this order; a model of the body binds its parts to it ({@link EnemyModel#bind}).
 */
final class SetIndex {
	final AnimationSet set;
	final List<String> bones;
	final int head;
	final int body;
	final int torso;
	/** The bones a gait moves (the legs): a gesture leaves them to the walk while the body is moving. */
	final boolean[] legs;
	private final Map<String, Indexed> clips = new HashMap<>();

	/** A clip with its tracks by bone number. */
	record Indexed(Clip clip, int[] bones, Clip.Track[] tracks) {
	}

	SetIndex(AnimationSet set) {
		this.set = set;
		Set<String> names = new LinkedHashSet<>(EntityModels.REQUIRED_BONES);
		names.add("torso");

		for (Clip clip : set.clips().values()) {
			names.addAll(clip.tracks().keySet());
		}

		this.bones = List.copyOf(names);
		this.head = this.bones.indexOf("head");
		this.body = this.bones.indexOf("body");
		this.torso = this.bones.indexOf("torso");
		this.legs = new boolean[this.bones.size()];

		for (int i = 0; i < this.legs.length; i++) {
			String name = this.bones.get(i);
			this.legs[i] = name.contains("leg") || name.contains("shin");
		}

		for (Clip clip : set.clips().values()) {
			List<Integer> numbers = new ArrayList<>();
			List<Clip.Track> tracks = new ArrayList<>();

			for (Map.Entry<String, Clip.Track> entry : clip.tracks().entrySet()) {
				numbers.add(this.bones.indexOf(entry.getKey()));
				tracks.add(entry.getValue());
			}

			this.clips.put(clip.name(), new Indexed(clip, numbers.stream().mapToInt(Integer::intValue).toArray(), tracks.toArray(Clip.Track[]::new)));
		}
	}

	/** The first of the named clips the set has, or null. */
	Indexed pick(String... names) {
		for (String name : names) {
			Indexed found = this.clips.get(name);

			if (found != null) {
				return found;
			}
		}

		return null;
	}

	int size() {
		return this.bones.size();
	}
}
