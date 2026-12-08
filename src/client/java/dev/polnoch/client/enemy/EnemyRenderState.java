package dev.polnoch.client.enemy;

import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;

/**
 * What the renderer of an enemy needs for one frame (stage 8): its look, its textures, and the pose of every bone of
 * its animation set as the animator made it — an added rotation (degrees), offset (pixels, y up) and scale, three
 * numbers each, bone after bone.
 */
public final class EnemyRenderState extends LivingEntityRenderState {
	public String look = "";
	public Identifier texture;
	/** What glows, drawn at full brightness; null when nothing does. */
	public Identifier glow;
	public float[] rotation = new float[0];
	public float[] position = new float[0];
	public float[] scale = new float[0];

	/** Room for the bones of a set. */
	void size(int bones) {
		if (this.rotation.length != bones * 3) {
			this.rotation = new float[bones * 3];
			this.position = new float[bones * 3];
			this.scale = new float[bones * 3];
		}
	}
}
