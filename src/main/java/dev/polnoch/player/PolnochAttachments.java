package dev.polnoch.player;

import net.minecraft.world.level.levelgen.structure.BoundingBox;

import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.StaminaState;
import dev.polnoch.gear.GearState;
import dev.polnoch.stealth.StealthState;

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

	/**
	 * On a player in a round: health stage, move, unconscious timer, who helps them up ({@link BodyState}). Synced to
	 * every client that sees the player (others need it for poses and animations); not saved, a round never survives a
	 * restart.
	 */
	public static final AttachmentType<BodyState> BODY = AttachmentRegistry.create(Polnoch.id("body"),
			builder -> builder.syncWith(BodyState.STREAM_CODEC, AttachmentSyncPredicate.all()));

	/** On a player in a round: the stamina bar ({@link StaminaState}), synced only to its owner; not saved. */
	public static final AttachmentType<StaminaState> STAMINA = AttachmentRegistry.create(Polnoch.id("stamina"),
			builder -> builder.syncWith(StaminaState.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	/**
	 * On a player in a round: their stealth as their own client shows it — visibility, light, breath, a near enemy, the
	 * last noise ({@link StealthState}); synced only to its owner, not saved.
	 */
	public static final AttachmentType<StealthState> STEALTH = AttachmentRegistry.create(Polnoch.id("stealth"),
			builder -> builder.syncWith(StealthState.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	/**
	 * On a player in a round: their gear as their own client shows it — the night vision device and its battery, the
	 * module and its cooldown, consumable slots, clouding ({@link GearState}, stage 5); synced only to its owner, not saved.
	 */
	public static final AttachmentType<GearState> GEAR = AttachmentRegistry.create(Polnoch.id("gear"),
			builder -> builder.syncWith(GearState.STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	private PolnochAttachments() {
	}

	/** Loads the class, which registers the attachment types. */
	public static void init() {
		Polnoch.LOGGER.debug("Registered attachments {}, {}, {}, {}, {} and {}", RETURN_POINT.identifier(), INSTANCE_AREA.identifier(),
				BODY.identifier(), STAMINA.identifier(), STEALTH.identifier(), GEAR.identifier());
	}
}
