package dev.polnoch.stealth;

import java.util.Optional;
import java.util.UUID;

import net.minecraft.world.phys.Vec3;

/**
 * A noise in a round: where, how loud (the radius it carries in blocks through open air), what made it. The round
 * keeps the latest ones and posts a {@code noise} event; walls and closed doors weaken it on its way
 * ({@link SoundField}), and enemies ask the round's {@link Senses} which noises reach them.
 *
 * @param serial number of the noise in its round, from 0, in order
 * @param pos    where the noise is
 * @param kind   what made it
 * @param radius how far it carries in open air, in blocks
 * @param source the player who made it, if any
 * @param tick   play tick of the round when it happened
 */
public record Noise(long serial, Vec3 pos, NoiseKind kind, double radius, Optional<UUID> source, int tick) {
}
