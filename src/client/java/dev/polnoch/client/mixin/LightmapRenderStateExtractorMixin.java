package dev.polnoch.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;

import dev.polnoch.client.atmosphere.ClientZone;

/**
 * Stage 9, «гамма ограничена»: inside a trial the lightmap keeps the darkest brightness whatever the option says, and
 * takes the zone's colours of lamp light and of the dark ({@link ClientZone#lightmap}).
 */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapRenderStateExtractorMixin {
	@Inject(method = "extract", at = @At("TAIL"))
	private void polnoch$zoneLight(LightmapRenderState state, float partialTick, CallbackInfo ci) {
		ClientZone.lightmap(state);
	}
}
