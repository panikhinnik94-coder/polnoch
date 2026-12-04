package dev.polnoch.trial.instance;

import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.player.PolnochAttachments;

/**
 * An instance dimension taken by one round: the map is placed at {@link InstancePool#ORIGIN}, its chunks
 * stay loaded until the round gives the instance back.
 */
public final class TrialInstance {
	private final ResourceKey<Level> key;
	private final ServerLevel level;
	private final int round;
	private final Set<ChunkPos> forced = new LinkedHashSet<>();
	private MapTemplate map;
	private BoundingBox mapBounds;

	TrialInstance(ResourceKey<Level> key, ServerLevel level, int round) {
		this.key = key;
		this.level = level;
		this.round = round;
	}

	public ResourceKey<Level> key() {
		return this.key;
	}

	public ServerLevel level() {
		return this.level;
	}

	public int round() {
		return this.round;
	}

	public BlockPos origin() {
		return InstancePool.ORIGIN;
	}

	public MapTemplate map() {
		return this.map;
	}

	public BoundingBox mapBounds() {
		return this.mapBounds;
	}

	/** World position of a map-relative position. */
	public BlockPos toWorld(BlockPos relative) {
		return InstancePool.ORIGIN.offset(relative);
	}

	/** Centre of the bottom of a map-relative block, in world coordinates. */
	public Vec3 standAt(BlockPos relative) {
		return Vec3.atBottomCenterOf(toWorld(relative));
	}

	/**
	 * Starts putting {@code template} into the instance. The job also clears what an earlier map left
	 * outside the new map's box (the area is remembered on the level, even across restarts).
	 */
	public BlockPlacer startPlacing(MapTemplate template) {
		this.map = template;
		this.mapBounds = template.boundsAt(InstancePool.ORIGIN);
		BoundingBox previous = this.level.getAttached(PolnochAttachments.INSTANCE_AREA);
		BoundingBox region = previous == null ? this.mapBounds : BoundingBox.encapsulating(previous, this.mapBounds);
		// Remember the whole region first: if the server stops mid-placement, the next round still cleans all of it.
		this.level.setAttached(PolnochAttachments.INSTANCE_AREA, region);
		forceChunks(region);
		return new BlockPlacer(this.level, region, template, InstancePool.ORIGIN);
	}

	/** Called when placement is done: from now on only the map's own box needs cleaning. */
	public void placementDone() {
		this.level.setAttached(PolnochAttachments.INSTANCE_AREA, this.mapBounds);
	}

	private void forceChunks(BoundingBox region) {
		for (int cx = SectionPos.blockToSectionCoord(region.minX()); cx <= SectionPos.blockToSectionCoord(region.maxX()); cx++) {
			for (int cz = SectionPos.blockToSectionCoord(region.minZ()); cz <= SectionPos.blockToSectionCoord(region.maxZ()); cz++) {
				ChunkPos chunk = new ChunkPos(cx, cz);

				if (this.forced.add(chunk)) {
					this.level.setChunkForced(cx, cz, true);
				}
			}
		}
	}

	/** Lets the chunks unload. */
	void unforceChunks() {
		for (ChunkPos chunk : this.forced) {
			this.level.setChunkForced(chunk.x(), chunk.z(), false);
		}

		Polnoch.LOGGER.debug("Instance {} released {} chunks", this.key.identifier(), this.forced.size());
		this.forced.clear();
	}

	@Override
	public String toString() {
		return this.key.identifier().toString();
	}
}
