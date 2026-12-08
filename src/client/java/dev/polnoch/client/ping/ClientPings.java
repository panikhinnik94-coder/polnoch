package dev.polnoch.client.ping;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.net.PingPayload;
import dev.polnoch.net.PingRequestPayload;
import dev.polnoch.ping.PingKind;

/**
 * Team marks on the client: the mark key ({@value #KEY_NAME}, Z by default) asks the server for a mark where the
 * player looks; marks the server sends ({@link PingPayload}) are kept until their time runs out.
 */
public final class ClientPings {
	public static final String KEY_NAME = "key.polnoch.ping";
	/** How far the mark key reaches (the server has the final word: {@code pings.range}). */
	public static final double REACH = 64.0;

	private static final Map<Integer, Mark> MARKS = new LinkedHashMap<>();
	private static KeyMapping key;
	private static KeyMapping.Category category;
	private static long ticks;

	private ClientPings() {
	}

	/**
	 * A mark on the client.
	 *
	 * @param kind    point, enemy or item
	 * @param pos     where it was put
	 * @param entity  the entity it follows, or -1
	 * @param owner   who put it
	 * @param expires client tick when it goes away
	 */
	public record Mark(PingKind kind, Vec3 pos, int entity, String owner, long expires) {
		/** Where to show the mark now: over the entity it follows, or where it was put. */
		public Vec3 position(Minecraft client, float partialTick) {
			if (this.entity >= 0 && client.level != null) {
				Entity followed = client.level.getEntity(this.entity);

				if (followed != null) {
					return followed.getPosition(partialTick).add(0, followed.getBbHeight() + 0.5, 0);
				}
			}

			return this.pos.add(0, 0.2, 0);
		}
	}

	public static void init() {
		category = KeyMapping.Category.register(Polnoch.id("polnoch"));
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping(KEY_NAME, InputConstants.Type.KEYBOARD, InputConstants.KEY_Z, category));
		ClientPlayNetworking.registerGlobalReceiver(PingPayload.TYPE, (payload, context) -> receive(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> MARKS.clear());
		ClientTickEvents.END_CLIENT_TICK.register(ClientPings::tick);
	}

	/** Marks shown now. */
	public static List<Mark> marks() {
		return new ArrayList<>(MARKS.values());
	}

	public static KeyMapping key() {
		return key;
	}

	/** The mod's category in the controls screen («Протокол «Полночь»»), for the mod's other keys. */
	public static KeyMapping.Category category() {
		return category;
	}

	private static void receive(PingPayload payload) {
		if (payload.ticks() <= 0) {
			MARKS.remove(payload.id());
		} else {
			MARKS.put(payload.id(), new Mark(payload.kind(), payload.pos(), payload.entity(), payload.owner(), ticks + payload.ticks()));
		}
	}

	private static void tick(Minecraft client) {
		ticks++;
		MARKS.values().removeIf(mark -> mark.expires() <= ticks);

		while (key.consumeClick()) {
			request(client);
		}
	}

	/** Asks for a mark at what the player looks at: a creature or item first, otherwise the block. */
	private static void request(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || !ClientTrialState.inRound() || !ClientPlayNetworking.canSend(PingRequestPayload.TYPE)) {
			return;
		}

		// Stage 7: a player watching a camera marks what the camera sees.
		Entity viewer = client.getCameraEntity() != null ? client.getCameraEntity() : player;
		Vec3 eye = viewer.getEyePosition();
		Vec3 look = viewer.getViewVector(1.0F);
		Vec3 end = eye.add(look.scale(REACH));
		BlockHitResult block = client.level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		double blockDistance = block.getType() == HitResult.Type.MISS ? REACH : block.getLocation().distanceTo(eye);
		AABB search = viewer.getBoundingBox().expandTowards(look.scale(blockDistance)).inflate(1.0);
		EntityHitResult entity = ProjectileUtil.getEntityHitResult(viewer, eye, eye.add(look.scale(blockDistance)), search,
				candidate -> candidate != player && candidate != viewer && !candidate.isSpectator() && (candidate.isPickable() || candidate instanceof ItemEntity),
				blockDistance * blockDistance);

		if (entity != null) {
			ClientPlayNetworking.send(new PingRequestPayload(entity.getLocation(), entity.getEntity().getId()));
		} else if (block.getType() != HitResult.Type.MISS) {
			ClientPlayNetworking.send(new PingRequestPayload(block.getLocation(), -1));
		}
	}
}
