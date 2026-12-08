package dev.polnoch.client.enemy;

import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffects;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyEntity;

/**
 * The humanoid enemies as dummies («модель-манекен», stage 4): the plain humanoid body of the game with our own textures
 * ({@code tools/gen_textures.py}); their own models and animations come at stage 8.
 *
 * <ul>
 * <li>«Санитар»: a faceless grey head with dark eye slits, a white coat, dark trousers. Stage 7 dresses him for every
 *     zone ({@code look}): the worker of «Ржавчина», the archivist of «Тишина», the track walker of «Глубина», the
 *     forester of «Сосны».</li>
 * <li>Доктор Шелест (stage 15): the same head with a surgeon's cap, a mask and a head mirror, a sea-green gown, latex
 *     gloves; he holds his operating lamp (the item in his hand).</li>
 * <li>«Громила» (stage 7): the dummy a third wider, in a leather apron and a muzzle.</li>
 * <li>«Слухач» (stage 7): bandages over where the eyes would be, a hospital gown, bare feet.</li>
 * <li>«Шептун» (stage 7): thin, in a long black coat, a face without features; the body is seen only through a night
 *     vision device ({@code MobEffects.NIGHT_VISION} on the player who looks) — without it, nothing, not even a
 *     shadow.</li>
 * </ul>
 */
public final class OrderlyRenderer extends HumanoidMobRenderer<EnemyEntity, OrderlyRenderer.State, HumanoidModel<OrderlyRenderer.State>> {
	public static final Identifier TEXTURE = Polnoch.id("textures/entity/orderly.png");
	public static final Identifier SHELEST_TEXTURE = Polnoch.id("textures/entity/shelest.png");
	public static final Identifier BRUTE_TEXTURE = Polnoch.id("textures/entity/brute.png");
	public static final Identifier LISTENER_TEXTURE = Polnoch.id("textures/entity/listener.png");
	public static final Identifier WHISPERER_TEXTURE = Polnoch.id("textures/entity/whisperer.png");
	/** The orderly's dress in each zone ({@code look}); the hospital's white is {@link #TEXTURE}. */
	public static final Map<String, Identifier> LOOKS = Map.of(
			"rust", Polnoch.id("textures/entity/orderly_rust.png"),
			"silence", Polnoch.id("textures/entity/orderly_silence.png"),
			"depth", Polnoch.id("textures/entity/orderly_depth.png"),
			"pines", Polnoch.id("textures/entity/orderly_pines.png"));

	private final Identifier texture;
	private final boolean looks;
	private final float width;
	private final float height;
	private final boolean nightVisionOnly;

	public OrderlyRenderer(EntityRendererProvider.Context context) {
		this(context, TEXTURE, true, 1.0F, 1.0F, false);
	}

	private OrderlyRenderer(EntityRendererProvider.Context context, Identifier texture, boolean looks, float width, float height, boolean nightVisionOnly) {
		super(context, new HumanoidModel<>(context.bakeLayer(ModelLayers.ZOMBIE)), 0.5F * width);
		this.texture = texture;
		this.looks = looks;
		this.width = width;
		this.height = height;
		this.nightVisionOnly = nightVisionOnly;
	}

	/** Доктор Шелест: the dummy in his gown. */
	public static OrderlyRenderer shelest(EntityRendererProvider.Context context) {
		return new OrderlyRenderer(context, SHELEST_TEXTURE, false, 1.0F, 1.0F, false);
	}

	/** «Громила»: a third wider, a little taller. */
	public static OrderlyRenderer brute(EntityRendererProvider.Context context) {
		return new OrderlyRenderer(context, BRUTE_TEXTURE, false, 1.35F, 1.02F, false);
	}

	/** «Слухач». */
	public static OrderlyRenderer listener(EntityRendererProvider.Context context) {
		return new OrderlyRenderer(context, LISTENER_TEXTURE, false, 0.95F, 1.0F, false);
	}

	/** «Шептун»: thin, and only through night vision. */
	public static OrderlyRenderer whisperer(EntityRendererProvider.Context context) {
		return new OrderlyRenderer(context, WHISPERER_TEXTURE, false, 0.8F, 0.94F, true);
	}

	@Override
	public State createRenderState() {
		return new State();
	}

	@Override
	public void extractRenderState(EnemyEntity entity, State state, float partialTick) {
		super.extractRenderState(entity, state, partialTick);
		state.look = entity.look();

		if (this.nightVisionOnly && !throughNightVision()) {
			state.isInvisible = true;
			state.isInvisibleToPlayer = true;
		}
	}

	/** Whether the player who looks sees through the night vision device now. */
	private static boolean throughNightVision() {
		Minecraft minecraft = Minecraft.getInstance();
		return minecraft.player != null && minecraft.player.hasEffect(MobEffects.NIGHT_VISION);
	}

	@Override
	protected boolean isBodyVisible(State state) {
		return !state.isInvisible;
	}

	@Override
	protected float getShadowRadius(State state) {
		return state.isInvisible ? 0.0F : super.getShadowRadius(state);
	}

	@Override
	protected void scale(State state, PoseStack poseStack) {
		super.scale(state, poseStack);

		if (this.width != 1.0F || this.height != 1.0F) {
			poseStack.scale(this.width, this.height, this.width);
		}
	}

	@Override
	public Identifier getTextureLocation(State state) {
		return this.looks ? LOOKS.getOrDefault(state.look, this.texture) : this.texture;
	}

	/** The humanoid's state and the dress it wears. */
	public static final class State extends HumanoidRenderState {
		public String look = "";
	}
}
