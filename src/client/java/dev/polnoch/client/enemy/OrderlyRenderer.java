package dev.polnoch.client.enemy;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyEntity;

/**
 * «Санитар» as a dummy («модель-манекен», stage 4): the plain humanoid body of the game with our own texture — a
 * faceless grey head with dark eye slits, a white coat, dark trousers ({@code tools/gen_textures.py}). Its own model
 * and animations come at stage 8.
 */
public final class OrderlyRenderer extends HumanoidMobRenderer<EnemyEntity, HumanoidRenderState, HumanoidModel<HumanoidRenderState>> {
	public static final Identifier TEXTURE = Polnoch.id("textures/entity/orderly.png");

	public OrderlyRenderer(EntityRendererProvider.Context context) {
		super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.ZOMBIE)), 0.5F);
	}

	@Override
	public HumanoidRenderState createRenderState() {
		return new HumanoidRenderState();
	}

	@Override
	public Identifier getTextureLocation(HumanoidRenderState state) {
		return TEXTURE;
	}
}
