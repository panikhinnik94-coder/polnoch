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

	private static String describe(ServerboundUseItemOnPacket packet) {
		StringBuilder text = new StringBuilder(packet.toString());

		for (java.lang.reflect.Method method : packet.getClass().getMethods()) {
			if (method.getParameterCount() == 0 && BlockHitResult.class.isAssignableFrom(method.getReturnType())) {
				try {
					BlockHitResult hit = (BlockHitResult) method.invoke(packet);
					text.append(" hit ").append(hit.getType()).append(" pos ").append(hit.getBlockPos().toShortString()).append(" face ")
							.append(hit.getDirection()).append(" inside ").append(hit.isInside()).append(" at ").append(hit.getLocation());
				} catch (ReflectiveOperationException e) {
					text.append(" (no hit)");
				}
			}
		}

		return text.toString();
	}

	@Inject(method = "handleUseItemOn", at = @At("HEAD"), require = 0)
	private void polnoch$traceUse(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
		if (!this.player.level().isClientSide() && this.player.level().getServer().isSameThread()) {
			Polnoch.LOGGER.info("Use trace: {} {} main hand {} player at {}", this.player.getName().getString(), describe(packet),
					this.player.getMainHandItem(), this.player.position());
		}
	}
}
