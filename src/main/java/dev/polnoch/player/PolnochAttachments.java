package dev.polnoch.player;

import net.minecraft.world.level.levelgen.structure.BoundingBox;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

import dev.polnoch.Polnoch;

/** Data the mod attaches to players and levels (Fabric Data Attachment API). */
public final class PolnochAttachments {
	/**
	 * On a player: where to return and what to give back after a trial ({@link PlayerSnapshot}).
	 * Persistent, kept on death. Present only while the player is in a trial or has not been given
	 * their things back yet (they left mid-round and the round ended without them).
	 */
	public static final AttachmentType<PlayerSnapshot> RETURN_POINT = AttachmentRegistry.create(Polnoch.id("return_point"),
			builder -> builder.persistent(PlayerSnapshot.CODEC).copyOnDeath());

	/**
	 * On an instance level: the box the last placed map occupies. The next round clears what is outside its own
	 * map, so leftovers of an earlier map (even from before a crash) never stay behind.
	 */
	public static final AttachmentType<BoundingBox> INSTANCE_AREA = AttachmentRegistry.create(Polnoch.id("instance_area"),
			builder -> builder.persistent(BoundingBox.CODEC));

	private PolnochAttachments() {
	}

	/** Loads the class, which registers the attachment types. */
	public static void init() {
		Polnoch.LOGGER.debug("Registered attachments {} and {}", RETURN_POINT.identifier(), INSTANCE_AREA.identifier());
	}
}
