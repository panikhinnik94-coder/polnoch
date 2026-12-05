package dev.polnoch.interaction;

import java.util.Optional;

import net.minecraft.server.level.ServerPlayer;

/**
 * Knows what a player can do with some targets: doors, the objects of a round, unconscious teammates. Providers are
 * asked in the order they were registered with {@link InteractionManager#register}; the first answer wins.
 */
@FunctionalInterface
public interface InteractionProvider {
	/** What the player can do with the target now; empty when this provider has nothing to offer. */
	Optional<Interaction> find(ServerPlayer player, InteractionTarget target);
}
