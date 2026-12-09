package dev.polnoch.client.enemy;

import java.util.Arrays;

import dev.polnoch.enemy.model.Channel;
import dev.polnoch.enemy.model.Clip;

/**
 * A pose of every bone of a set: rotation (degrees), offset (pixels, y up) and scale, three numbers each, and which of
 * them a clip set ({@link #ROTATION} ...). A bone a clip does not move keeps its rest pose (0, 0, 1), so two poses blend
 * by weight bone for bone; a gesture lays itself over a pose only where it moves something ({@link #overlay}).
 */
final class Pose {
	static final byte ROTATION = 1;
	static final byte POSITION = 2;
	static final byte SCALE = 4;

	final float[] rotation;
	final float[] position;
	final float[] scale;
	final byte[] mask;
	private final float[] value = new float[3];

	Pose(int bones) {
		this.rotation = new float[bones * 3];
		this.position = new float[bones * 3];
		this.scale = new float[bones * 3];
		this.mask = new byte[bones];
		reset();
	}

	void reset() {
		Arrays.fill(this.rotation, 0.0F);
		Arrays.fill(this.position, 0.0F);
		Arrays.fill(this.scale, 1.0F);
		Arrays.fill(this.mask, (byte) 0);
	}

	void copy(Pose from) {
		System.arraycopy(from.rotation, 0, this.rotation, 0, this.rotation.length);
		System.arraycopy(from.position, 0, this.position, 0, this.position.length);
		System.arraycopy(from.scale, 0, this.scale, 0, this.scale.length);
		System.arraycopy(from.mask, 0, this.mask, 0, this.mask.length);
	}

	/** The clip at {@code time} (its own time: seconds, or blocks for a walk) over the rest pose. */
	void sample(SetIndex.Indexed clip, float time) {
		for (int i = 0; i < clip.bones().length; i++) {
			int bone = clip.bones()[i];

			if (bone < 0) {
				continue;
			}

			Clip.Track track = clip.tracks()[i];
			int k = bone * 3;

			if (track.rotation() != null) {
				put(track.rotation(), time, this.rotation, k);
				this.mask[bone] |= ROTATION;
			}

			if (track.position() != null) {
				put(track.position(), time, this.position, k);
				this.mask[bone] |= POSITION;
			}

			if (track.scale() != null) {
				put(track.scale(), time, this.scale, k);
				this.mask[bone] |= SCALE;
			}
		}
	}

	private void put(Channel channel, float time, float[] into, int k) {
		channel.sample(time, this.value);
		into[k] = this.value[0];
		into[k + 1] = this.value[1];
		into[k + 2] = this.value[2];
	}

	/** This pose moved {@code weight} of the way to {@code other}, every bone. */
	void blend(Pose other, float weight) {
		if (weight <= 0.0F) {
			return;
		}

		if (weight >= 1.0F) {
			copy(other);
			return;
		}

		for (int i = 0; i < this.rotation.length; i++) {
			this.rotation[i] += (other.rotation[i] - this.rotation[i]) * weight;
			this.position[i] += (other.position[i] - this.position[i]) * weight;
			this.scale[i] += (other.scale[i] - this.scale[i]) * weight;
		}

		for (int i = 0; i < this.mask.length; i++) {
			this.mask[i] |= other.mask[i];
		}
	}

	/**
	 * {@code other} laid over this pose with {@code weight}, but only what it moves (the rest stays as it is); the bones
	 * marked in {@code legs} and the position of {@code root} only as much as the body stands ({@code 1 - stride}): a
	 * blow or a shout while running keeps the legs running and the body bobbing.
	 */
	void overlay(Pose other, float weight, boolean[] legs, int root, float stride) {
		if (weight <= 0.0F) {
			return;
		}

		float standing = weight * (1.0F - Math.clamp(stride, 0.0F, 1.0F));

		for (int bone = 0; bone < this.mask.length; bone++) {
			byte moved = other.mask[bone];

			if (moved == 0) {
				continue;
			}

			int k = bone * 3;
			float turn = legs[bone] ? standing : weight;
			float shift = legs[bone] || bone == root ? standing : weight;

			for (int j = k; j < k + 3; j++) {
				if ((moved & ROTATION) != 0) {
					this.rotation[j] += (other.rotation[j] - this.rotation[j]) * turn;
				}

				if ((moved & POSITION) != 0) {
					this.position[j] += (other.position[j] - this.position[j]) * shift;
				}

				if ((moved & SCALE) != 0) {
					this.scale[j] += (other.scale[j] - this.scale[j]) * weight;
				}
			}

			this.mask[bone] |= moved;
		}
	}

	void writeTo(EnemyRenderState state) {
		state.size(this.mask.length);
		System.arraycopy(this.rotation, 0, state.rotation, 0, this.rotation.length);
		System.arraycopy(this.position, 0, state.position, 0, this.position.length);
		System.arraycopy(this.scale, 0, state.scale, 0, this.scale.length);
	}
}
