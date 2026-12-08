package dev.polnoch.client.enemy;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffects;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.enemy.model.BodyDefinition;
import dev.polnoch.enemy.model.EntityModels;
import dev.polnoch.enemy.model.GeoModel;

/**
 * Draws an enemy body (stage 8): its own model, made in Blockbench ({@code tools/gen_entities.py} writes it), with the
 * model and textures of its look (the orderly of every zone wears his own), animated by its {@link EnemyAnimator}, and
 * what glows on it — eyes, lamps, the fire in a chest — at full brightness over the model, so it shows in the dark.
 *
 * <ul>
 * <li>«Ползун» clings to a ceiling upside down (the game turns a body over the same way).</li>
 * <li>«Шептун» is seen only through a night vision device ({@code MobEffects.NIGHT_VISION} on the player who looks):
 *     without it, nothing, not even a shadow.</li>
 * </ul>
 *
 * <p>A body whose files did not load is drawn as nothing (the log names the problem, the server's tests fail on it).
 */
public final class EnemyRenderer extends MobRenderer<EnemyEntity, EnemyRenderState, EnemyModel> {
	private static final int FULL_BRIGHT = 15728640;

	private final BodyDefinition body;
	private final SetIndex index;
	private final Map<String, EnemyModel> looks = new HashMap<>();
	private final EnemyModel base;

	private EnemyRenderer(EntityRendererProvider.Context context, BodyDefinition body, SetIndex index, EnemyModel base) {
		super(context, base, body.shadow());
		this.body = body;
		this.index = index;
		this.base = base;
		EntityModels.Library library = EntityModels.get();

		for (Map.Entry<String, BodyDefinition.Look> look : body.looks().entrySet()) {
			GeoModel geo = library.models().get(look.getValue().model());

			if (geo != null) {
				this.looks.put(look.getKey(), new EnemyModel(geo).bind(index.bones));
			}
		}

		addLayer(new GlowLayer(this));
	}

	/** The renderer of the body {@code id} ({@code polnoch:orderly} ...), or one that draws nothing if its files are broken. */
	public static net.minecraft.client.renderer.entity.EntityRenderer<EnemyEntity, ?> of(EntityRendererProvider.Context context, Identifier id) {
		EntityModels.Library library = EntityModels.get();
		BodyDefinition body = library.bodies().get(id);
		GeoModel geo = body == null ? null : library.models().get(body.base().model());
		var set = library.animationsOf(id);

		if (body == null || geo == null || set.isEmpty()) {
			Polnoch.LOGGER.error("Enemy body {} has no model to draw (see the problems of «Enemy models» above)", id);
			return new net.minecraft.client.renderer.entity.NoopRenderer<>(context);
		}

		SetIndex index = EnemyAnimations.index(set.get());
		return new EnemyRenderer(context, body, index, new EnemyModel(geo).bind(index.bones));
	}

	@Override
	public EnemyRenderState createRenderState() {
		EnemyRenderState state = new EnemyRenderState();
		state.size(this.index.size());
		return state;
	}

	@Override
	public void extractRenderState(EnemyEntity entity, EnemyRenderState state, float partialTick) {
		super.extractRenderState(entity, state, partialTick);
		state.look = entity.look();
		BodyDefinition.Look look = this.body.look(state.look);
		state.texture = look.texture();
		state.glow = look.glow();
		state.isUpsideDown = entity.climb() == EnemyEntity.CEILING;

		if (this.body.nightVisionOnly() && !throughNightVision()) {
			state.isInvisible = true;
			state.isInvisibleToPlayer = true;
		}

		EnemyAnimator animator = EnemyAnimations.animator(entity);

		if (animator != null) {
			animator.sample(partialTick, state, state.isUpsideDown);
		}
	}

	/** Whether the player who looks sees through the night vision device now. */
	private static boolean throughNightVision() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.player != null && minecraft.player.hasEffect(MobEffects.NIGHT_VISION);
	}

	@Override
	public void submit(EnemyRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
		// The model of the look; the submission keeps it, so the next enemy may wear another.
		this.model = this.looks.getOrDefault(state.look, this.base);
		super.submit(state, poseStack, collector, camera);
	}

	@Override
	protected boolean isBodyVisible(EnemyRenderState state) {
		return !state.isInvisible;
	}

	@Override
	protected float getShadowRadius(EnemyRenderState state) {
		return state.isInvisible ? 0.0F : super.getShadowRadius(state);
	}

	@Override
	public Identifier getTextureLocation(EnemyRenderState state) {
		return state.texture != null ? state.texture : this.body.base().texture();
	}

	/** What glows on the model (eyes, lamps), at full brightness whatever the light — the first thing seen in the dark. */
	private static final class GlowLayer extends RenderLayer<EnemyRenderState, EnemyModel> {
		GlowLayer(EnemyRenderer renderer) {
			super(renderer);
		}

		@Override
		public void submit(PoseStack poseStack, SubmitNodeCollector collector, int light, EnemyRenderState state, float yRot, float xRot) {
			if (state.glow == null || state.isInvisible) {
				return;
			}

			collector.order(1).submitModel(getParentModel(), state, poseStack, RenderTypes.eyes(state.glow), FULL_BRIGHT, OverlayTexture.NO_OVERLAY,
					state.outlineColor);
		}
	}
}
