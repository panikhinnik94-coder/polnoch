package dev.polnoch.test.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.server.WorldLoader;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;

/**
 * Gives the GameTest server the dimensions of data packs.
 *
 * <p>Vanilla builds the GameTest world from the flat preset and an empty dimension registry, so
 * {@code polnoch:instance_0..7} exist in singleplayer and on a dedicated server but not in the server GameTests.
 * This mixin bakes the world with the data pack dimensions, as a dedicated server does, so trial tests run in the
 * real instance dimensions. It lives in the test mod, which is never shipped to players.
 */
@Mixin(GameTestServer.class)
public abstract class GameTestServerMixin {
	@WrapOperation(
			method = "lambda$create$1",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/level/levelgen/WorldDimensions;bake(Lnet/minecraft/core/Registry;)Lnet/minecraft/world/level/levelgen/WorldDimensions$Complete;"
			)
	)
	private static WorldDimensions.Complete polnoch$bakeWithDataPackDimensions(
			WorldDimensions dimensions,
			Registry<LevelStem> emptyRegistry,
			Operation<WorldDimensions.Complete> original,
			@Local(argsOnly = true) WorldLoader.DataLoadContext context
	) {
		return original.call(dimensions, context.datapackDimensions().lookupOrThrow(Registries.LEVEL_STEM));
	}
}
