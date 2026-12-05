package dev.polnoch.stealth;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.world.phys.Vec3;

/**
 * A noise in a round: where, how loud (the radius it carries in blocks), what made it. The round keeps the latest
 * ones and posts a {@code noise} event; stage 3 lets them pass through walls and enemies hear them.
 *
 * @param pos    where the noise is
 * @param kind   what made it
 * @param radius how far it carries, in blocks
 * @param source the player who made it, if any
 * @param tick   play tick of the round when it happened
 */
public record Noise(Vec3 pos, NoiseKind kind, double radius, Optional<UUID> source, int tick) {
}
