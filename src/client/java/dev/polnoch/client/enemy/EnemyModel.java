package dev.polnoch.client.enemy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.util.Mth;

import dev.polnoch.enemy.model.GeoModel;

/**
 * A model of an enemy (stage 8), built from its Blockbench file ({@link GeoModel}) into the game's model parts: a part
 * for every bone, offset from its parent's pivot, turned by its rest rotation; a cube that turns by itself gets a part of
 * its own ({@code <bone>_r<index>}). The same math as the previews of {@code tools/entitylib.py} ({@code build_parts}).
 *
 * <p>Every frame it takes the pose the animator made ({@link EnemyRenderState}): for each bone of the animation set an
 * added rotation (degrees), offset (pixels, y up) and scale.
 */
public final class EnemyModel extends EntityModel<EnemyRenderState> {
	/** The pivot of the model's root: the ground is 24 pixels below the origin of the game's model space. */
	private static final float[] ROOT_PIVOT = {0.0F, 24.0F, 0.0F};

	private final Map<String, ModelPart> parts;
	/** The part of each bone of the animation set ({@link #bind}), null where this model has no such bone. */
	private ModelPart[] bound = new ModelPart[0];

	public EnemyModel(GeoModel geo) {
		this(layer(geo).bakeRoot(), geo);
	}

	private EnemyModel(ModelPart root, GeoModel geo) {
		super(root, RenderTypes::entityCutout);
		Map<String, ModelPart> found = new HashMap<>();
		Map<String, GeoModel.Bone> bones = geo.byName();

		for (GeoModel.Bone bone : geo.bones()) {
			ModelPart parent = bone.parent() == null ? root : found.get(bone.parent());
			found.put(bone.name(), parent.getChild(bone.name()));
		}

		this.parts = Map.copyOf(found);

		if (!bones.keySet().equals(found.keySet())) {
			throw new IllegalStateException("model " + geo.name() + ": parts " + found.keySet() + " do not match bones " + bones.keySet());
		}
	}

	/** Points the bones of an animation set at this model's parts. */
	public EnemyModel bind(List<String> bones) {
		this.bound = new ModelPart[bones.size()];

		for (int i = 0; i < bones.size(); i++) {
			this.bound[i] = this.parts.get(bones.get(i));
		}

		return this;
	}

	public boolean has(String bone) {
		return this.parts.containsKey(bone);
	}

	@Override
	public void setupAnim(EnemyRenderState state) {
		// The parts go back to their rest pose first: the pose of the last frame must not add up.
		resetPose();
		float[] rotation = state.rotation;
		float[] position = state.position;
		float[] scale = state.scale;
		int count = Math.min(this.bound.length, rotation.length / 3);

		for (int i = 0; i < count; i++) {
			ModelPart part = this.bound[i];

			if (part == null) {
				continue;
			}

			int k = i * 3;
			part.xRot += rotation[k] * Mth.DEG_TO_RAD;
			part.yRot += rotation[k + 1] * Mth.DEG_TO_RAD;
			part.zRot += rotation[k + 2] * Mth.DEG_TO_RAD;
			part.x += position[k];
			part.y -= position[k + 1];
			part.z += position[k + 2];
			part.xScale *= scale[k];
			part.yScale *= scale[k + 1];
			part.zScale *= scale[k + 2];
		}
	}

	/** The game's parts of a Blockbench model (see the class comment). */
	static LayerDefinition layer(GeoModel geo) {
		MeshDefinition mesh = new MeshDefinition();
		Map<String, PartDefinition> parts = new HashMap<>();
		Map<String, GeoModel.Bone> bones = geo.byName();

		for (GeoModel.Bone bone : geo.bones()) {
			PartDefinition parent = bone.parent() == null ? mesh.getRoot() : parts.get(bone.parent());
			float[] parentPivot = bone.parent() == null ? ROOT_PIVOT : bones.get(bone.parent()).pivot();
			float[] p = bone.pivot();
			float[] r = bone.rotation();
			CubeListBuilder cubes = CubeListBuilder.create();

			for (GeoModel.Cube cube : bone.cubes()) {
				if (cube.rotation() == null) {
					box(cubes, cube, p);
				}
			}

			PartDefinition part = parent.addOrReplaceChild(bone.name(), cubes, PartPose.offsetAndRotation(p[0] - parentPivot[0],
					-(p[1] - parentPivot[1]), p[2] - parentPivot[2], r[0] * Mth.DEG_TO_RAD, r[1] * Mth.DEG_TO_RAD, r[2] * Mth.DEG_TO_RAD));

			for (int index = 0; index < bone.cubes().size(); index++) {
				GeoModel.Cube cube = bone.cubes().get(index);

				if (cube.rotation() == null) {
					continue;
				}

				float[] c = cube.pivot();
				float[] cr = cube.rotation();
				part.addOrReplaceChild(bone.name() + "_r" + index, box(CubeListBuilder.create(), cube, c), PartPose.offsetAndRotation(c[0] - p[0],
						-(c[1] - p[1]), c[2] - p[2], cr[0] * Mth.DEG_TO_RAD, cr[1] * Mth.DEG_TO_RAD, cr[2] * Mth.DEG_TO_RAD));
			}

			parts.put(bone.name(), part);
		}

		return LayerDefinition.create(mesh, geo.textureWidth(), geo.textureHeight());
	}

	/** A cube relative to the pivot of its part: Blockbench's min corner (y up) becomes the game's (y down). */
	private static CubeListBuilder box(CubeListBuilder cubes, GeoModel.Cube cube, float[] pivot) {
		float[] o = cube.origin();
		float[] s = cube.size();
		return cubes.texOffs(cube.uv()[0], cube.uv()[1]).mirror(cube.mirror()).addBox(o[0] - pivot[0], pivot[1] - o[1] - s[1], o[2] - pivot[2], s[0],
				s[1], s[2], cube.inflate() == 0.0F ? CubeDeformation.NONE : new CubeDeformation(cube.inflate()));
	}
}
