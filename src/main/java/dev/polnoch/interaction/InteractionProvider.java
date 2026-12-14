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

	/**
	 * v0.5.1: what the player can do with the target with the hands key held (E in a round): slow, quiet work by hand —
	 * an armed bear trap sprung. Only holds; empty by default.
	 */
	default Optional<Interaction> findHands(ServerPlayer player, InteractionTarget target) {
		return Optional.empty();
	}
}
