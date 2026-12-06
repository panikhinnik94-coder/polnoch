package dev.polnoch.test.mixin;

import java.util.Arrays;
import java.util.stream.Collectors;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.Polnoch;

/**
 * Diagnostics of the tests (not shipped): logs where the game's «height limit for building» message to a player comes
 * from, in one line, so that a stray message in a test run can be traced.
 */
@Mixin(ServerPlayer.class)
public abstract class MessageTraceMixin {
	@Inject(method = "sendOverlayMessage", at = @At("HEAD"), require = 0)
	private void polnoch$traceOverlay(Component message, CallbackInfo ci) {
		trace(message);
	}

	@Inject(method = "sendSystemMessage(Lnet/minecraft/network/chat/Component;Z)V", at = @At("HEAD"), require = 0)
	private void polnoch$traceSystem(Component message, boolean overlay, CallbackInfo ci) {
		trace(message);
	}

	private static void trace(Component message) {
		if (message.getContents() instanceof TranslatableContents translatable && translatable.getKey().startsWith("build.")) {
			String frames = Arrays.stream(new Throwable().getStackTrace()).limit(14).map(frame -> frame.getClassName() + "." + frame.getMethodName() + ":"
					+ frame.getLineNumber()).collect(Collectors.joining(" < "));
			Polnoch.LOGGER.info("Message trace {}: {}", translatable.getKey(), frames);
		}
	}
}
