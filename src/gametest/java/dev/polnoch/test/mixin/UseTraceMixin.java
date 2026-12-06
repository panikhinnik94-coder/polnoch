package dev.polnoch.test.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.BlockHitResult;

import dev.polnoch.Polnoch;

/** Diagnostics of the tests (not shipped): every block use a client sends, in one line. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class UseTraceMixin {
	@Shadow
	public ServerPlayer player;

	@Inject(method = "handleUseItemOn", at = @At("HEAD"), require = 0)
	private void polnoch$traceUse(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
		if (!this.player.level().isClientSide() && this.player.level().getServer().isSameThread()) {
			BlockHitResult hit = packet.getHitResult();
			Polnoch.LOGGER.info("Use trace: {} {} pos {} face {} inside {} at {} hand {} item {} player at {}", this.player.getName().getString(),
					hit.getType(), hit.getBlockPos().toShortString(), hit.getDirection(), hit.isInside(), hit.getLocation(), packet.getHand(),
					this.player.getItemInHand(packet.getHand()), this.player.position());
		}
	}
}
