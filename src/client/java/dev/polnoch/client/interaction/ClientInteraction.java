package dev.polnoch.client.interaction;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;

import dev.polnoch.net.InteractionHudPayload;
import dev.polnoch.net.UseReleasedPayload;

/**
 * The client side of interactions: keeps what the server last said about the target under the crosshair
 * ({@link InteractionHudPayload}), tells the server when the use button is let go, and keeps the game from doing its
 * own thing with a click the server handles (using the item in hand, the off hand).
 */
public final class ClientInteraction {
	private static volatile InteractionHudPayload hud = InteractionHudPayload.EMPTY;
	private static long receivedAt;
	private static long ticks;
	private static boolean useWasDown;
	private static boolean usedThisTick;
	private static boolean wasHolding;
	private static boolean spent;

	private ClientInteraction() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(InteractionHudPayload.TYPE, (payload, context) -> {
			hud = payload;
			receivedAt = ticks;
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> hud = InteractionHudPayload.EMPTY);
		ClientTickEvents.END_CLIENT_TICK.register(ClientInteraction::tick);

		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (!level.isClientSide()) {
				return InteractionResult.PASS;
			}

			usedThisTick = true;

			if (spent) {
				// The hold this press started is over: the game's repeats of the held button are not sent at all.
				return InteractionResult.FAIL;
			}

			return holding() || claims(hit.getBlockPos()) ? InteractionResult.CONSUME : InteractionResult.PASS;
		});
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
			if (!level.isClientSide()) {
				return InteractionResult.PASS;
			}

			usedThisTick = true;

			if (spent) {
				return InteractionResult.FAIL;
			}

			return holding() || claims(entity.getId()) ? InteractionResult.CONSUME : InteractionResult.PASS;
		});
		UseItemCallback.EVENT.register((player, level, hand) -> {
			if (!level.isClientSide()) {
				return InteractionResult.PASS;
			}

			usedThisTick = true;
			return spent ? InteractionResult.FAIL : InteractionResult.PASS;
		});
	}

	/** What the server last showed. */
	public static InteractionHudPayload hud() {
		return hud;
	}

	/** Ticks of the running hold now, with the ticks passed since the server sent it. */
	public static float elapsed(float partialTick) {
		InteractionHudPayload shown = hud;
		return shown.holding() ? Math.min(shown.duration(), shown.elapsed() + (ticks - receivedAt) + partialTick) : 0.0F;
	}

	/** A hold is running and the button is still down. */
	public static boolean holding() {
		return hud.holding() && Minecraft.getInstance().options.keyUse.isDown();
	}

	private static boolean claims(BlockPos pos) {
		InteractionHudPayload shown = hud;
		return shown.targetKind() == InteractionHudPayload.BLOCK && shown.block().equals(pos);
	}

	private static boolean claims(int entity) {
		InteractionHudPayload shown = hud;
		return shown.targetKind() == InteractionHudPayload.ENTITY && shown.entity() == entity;
	}

	/**
	 * Tells the server when the button goes up. A click shorter than a tick (pressed and let go between two ticks) is
	 * never seen held, so a use in this tick counts as a press too.
	 */
	private static void tick(Minecraft client) {
		ticks++;
		boolean down = client.player != null && client.options.keyUse.isDown();
		boolean holdingNow = hud.holding();

		if (wasHolding && !holdingNow && down) {
			// A hold ended (done or interrupted) with the button still down: the server ignores the button until it is let
			// go, so its repeats stay here. Clicks sent from a new place right after a hold teleported the player (into a
			// locker) used to get the game's own answer about the build height.
			spent = true;
		}

		if (!down) {
			spent = false;
		}

		wasHolding = holdingNow;

		if ((useWasDown || usedThisTick) && !down && client.player != null && ClientPlayNetworking.canSend(UseReleasedPayload.TYPE)) {
			ClientPlayNetworking.send(UseReleasedPayload.INSTANCE);
		}

		useWasDown = down;
		usedThisTick = false;
	}
}
