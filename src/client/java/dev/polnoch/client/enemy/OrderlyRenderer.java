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
 * The enemies as dummies («модель-манекен», stage 4): the plain humanoid body of the game with our own texture
 * ({@code tools/gen_textures.py}). «Санитар»: a faceless grey head with dark eye slits, a white coat, dark trousers.
 * Доктор Шелест (stage 15): the same head with a surgeon's cap, a mask and a head mirror, a sea-green gown, latex gloves;
 * he holds his operating lamp (the item in his hand). Their own models and animations come at stage 8.
 */
public final class OrderlyRenderer extends HumanoidMobRenderer<EnemyEntity, HumanoidRenderState, HumanoidModel<HumanoidRenderState>> {
	public static final Identifier TEXTURE = Polnoch.id("textures/entity/orderly.png");
	public static final Identifier SHELEST_TEXTURE = Polnoch.id("textures/entity/shelest.png");

	private final Identifier texture;

	public OrderlyRenderer(EntityRendererProvider.Context context) {
		this(context, TEXTURE);
	}

	private OrderlyRenderer(EntityRendererProvider.Context context, Identifier texture) {
		super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.ZOMBIE)), 0.5F);
		this.texture = texture;
	}

	/** Доктор Шелест: the dummy in his gown. */
	public static OrderlyRenderer shelest(EntityRendererProvider.Context context) {
		return new OrderlyRenderer(context, SHELEST_TEXTURE);
	}

	@Override
	public HumanoidRenderState createRenderState() {
		return new HumanoidRenderState();
	}

	@Override
	public Identifier getTextureLocation(HumanoidRenderState state) {
		return this.texture;
	}
}
