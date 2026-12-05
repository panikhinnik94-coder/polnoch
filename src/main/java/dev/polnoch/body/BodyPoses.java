package dev.polnoch.body;

import net.minecraft.world.entity.player.Player;

import dev.polnoch.player.PolnochAttachments;

/**
 * Where the player mixin asks whether a player is kept low and whether their movement is taken over by a move. The
 * server answers from the {@code polnoch:body} attachment; on the client the mod's client part answers ({@link Client}),
 * because the local player moves before the server confirms the move.
 */
public final class BodyPoses {
	private static volatile Client client;

	private BodyPoses() {
	}

	/** The client's answers (installed by the client entry point). */
	public interface Client {
		/** Whether the player lies low (swimming pose, which on land is the crawl). */
		boolean forceProne(Player player);

		/** Moves the local player along its move this tick instead of the usual walking; true if it did. */
		boolean overrideTravel(Player player);
	}

	/** Implemented by {@link Player} through a mixin: recomputes the pose now (vanilla does it once per tick). */
	public interface PoseRefresher {
		void polnoch$refreshPose();
	}

	public static void setClient(Client value) {
		client = value;
	}

	public static boolean forceProne(Player player) {
		if (player.level().isClientSide()) {
			Client answers = client;
			return answers != null && answers.forceProne(player);
		}

		BodyState state = player.getAttached(PolnochAttachments.BODY);
		return state != null && state.prone();
	}

	public static boolean overrideTravel(Player player) {
		if (!player.level().isClientSide()) {
			return false;
		}

		Client answers = client;
		return answers != null && answers.overrideTravel(player);
	}

	/**
	 * Recomputes the player's pose at once. A player's pose is otherwise updated in their own tick, which test players
	 * (without a client) never run.
	 */
	public static void refresh(Player player) {
		if (player instanceof PoseRefresher refresher) {
			refresher.polnoch$refreshPose();
		}
	}
}
