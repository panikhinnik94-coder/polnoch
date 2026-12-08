package dev.polnoch.client.enemy;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.monster.spider.SpiderModel;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyEntity;

/**
 * «Ползун» as a dummy (stage 7): a long pale body low on many thin limbs — the game's spider body, smaller, with our own
 * texture ({@code tools/gen_textures.py}). On a ceiling it hangs upside down (the game turns a body over the same way);
 * on a wall it clings as the game's spiders do. Its own model comes at stage 8.
 */
public final class CrawlerRenderer extends MobRenderer<EnemyEntity, LivingEntityRenderState, SpiderModel> {
	public static final Identifier TEXTURE = Polnoch.id("textures/entity/crawler.png");
	/** The spider's body is twice as big as the crawler's box. */
	private static final float SCALE = 0.55F;

	public CrawlerRenderer(EntityRendererProvider.Context context) {
		super(context, new SpiderModel(context.bakeLayer(ModelLayers.SPIDER)), 0.45F);
	}

	@Override
	public LivingEntityRenderState createRenderState() {
		return new LivingEntityRenderState();
	}

	@Override
	public void extractRenderState(EnemyEntity entity, LivingEntityRenderState state, float partialTick) {
		super.extractRenderState(entity, state, partialTick);
		state.isUpsideDown = entity.climb() == EnemyEntity.CEILING;
	}

	@Override
	protected void scale(LivingEntityRenderState state, PoseStack poseStack) {
		super.scale(state, poseStack);
		poseStack.scale(SCALE, SCALE, SCALE);
	}

	@Override
	public Identifier getTextureLocation(LivingEntityRenderState state) {
		return TEXTURE;
	}
}
