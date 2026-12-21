package dev.polnoch.client.foundry;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.foundry.ConveyorBlock;

/**
 * Stage 16, «конвейеры как движущиеся дорожки»: a running belt carries the player who stands on it towards its facing —
 * the client moves its own player, as the game moves it on ice, so the ride is smooth; the server only says the belt
 * runs (the block's {@code running}, {@code dev.polnoch.trial.RoundFoundry}) and carries the things lying on it.
 */
public final class ConveyorClient {
	/** What the belt adds to the player's motion every tick, in blocks (a walk is some 0.22). */
	public static final double PUSH = 0.045;

	private ConveyorClient() {
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(ConveyorClient::tick);
	}

	private static void tick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.isPaused() || !player.onGround() || player.isSpectator()) {
			return;
		}

		BlockState under = client.level.getBlockState(player.blockPosition().below());

		if (!(under.getBlock() instanceof ConveyorBlock) || !under.getValue(ConveyorBlock.RUNNING)) {
			return;
		}

		Direction facing = under.getValue(ConveyorBlock.FACING);
		Vec3 motion = player.getDeltaMovement();
		player.setDeltaMovement(motion.x + facing.getStepX() * PUSH, motion.y, motion.z + facing.getStepZ() * PUSH);
	}
}
