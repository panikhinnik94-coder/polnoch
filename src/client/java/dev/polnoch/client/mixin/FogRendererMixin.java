package dev.polnoch.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;

import dev.polnoch.client.atmosphere.ClientZone;

/** Stage 9: the fog of the zone — its distance and colour ({@link ClientZone#fog}). */
@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
	@Inject(method = "setupFog", at = @At("RETURN"))
	private void polnoch$zoneFog(Camera camera, int renderDistance, DeltaTracker deltaTracker, float darkness, ClientLevel level,
			CallbackInfoReturnable<FogData> cir) {
		ClientZone.fog(cir.getReturnValue());
	}
}
