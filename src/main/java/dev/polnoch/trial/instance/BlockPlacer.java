package dev.polnoch.trial.instance;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import dev.polnoch.map.MapTemplate;

/**
 * Puts a map into a level in batches over several ticks, so the server never stalls.
 *
 * <p>Every position of {@code region} gets the template's block (air outside the template). Positions
 * that already hold the right block are skipped, and a chunk section that is only air where the template
 * has nothing either is skipped as a whole. That makes the same job both the first placement and the
 * reset between rounds: after a round only the changed blocks are written again.
 *
 * <p>Blocks are set without neighbour updates, drops or block entity side effects, so placing a map never
 * spills items or triggers redstone.
 */
public final class BlockPlacer {
	/** Send to clients; no neighbour or shape updates, no drops, no block entity side effects, no onPlace. */
	public static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS
			| Block.UPDATE_SKIP_BLOCK_ENTITY_SIDEEFFECTS | Block.UPDATE_SKIP_ON_PLACE;

	private static final int CHECK_CLOCK_EVERY = 256;

	private final ServerLevel level;
	private final BoundingBox region;
	private final MapTemplate template;
	private final BlockPos origin;
	private final Optional<BoundingBox> templateBlocks;
	private final List<BoundingBox> sections = new ArrayList<>();
	private final long total;
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	private int section;
	private int x;
	private int y;
	private int z;
	private boolean sectionStarted;
	private long checked;
	private long changed;
	private int ticks;
	private boolean entitiesCleared;

	/**
	 * @param level    where to place
	 * @param region   every position to process (usually the map box joined with the box of the previous map)
	 * @param template the map
	 * @param origin   world position of the template's minimum corner
	 */
	public BlockPlacer(ServerLevel level, BoundingBox region, MapTemplate template, BlockPos origin) {
		this.level = level;
		this.region = region;
		this.template = template;
		this.origin = origin;
		this.templateBlocks = template.nonAirBounds().map(bounds -> bounds.moved(origin.getX(), origin.getY(), origin.getZ()));

		long volume = 0;

		for (int sx = SectionPos.blockToSectionCoord(region.minX()); sx <= SectionPos.blockToSectionCoord(region.maxX()); sx++) {
			for (int sz = SectionPos.blockToSectionCoord(region.minZ()); sz <= SectionPos.blockToSectionCoord(region.maxZ()); sz++) {
				for (int sy = SectionPos.blockToSectionCoord(region.minY()); sy <= SectionPos.blockToSectionCoord(region.maxY()); sy++) {
					BoundingBox box = new BoundingBox(
							Math.max(region.minX(), sx << 4), Math.max(region.minY(), sy << 4), Math.max(region.minZ(), sz << 4),
							Math.min(region.maxX(), (sx << 4) + 15), Math.min(region.maxY(), (sy << 4) + 15), Math.min(region.maxZ(), (sz << 4) + 15));
					this.sections.add(box);
					volume += volume(box);
				}
			}
		}

		this.total = volume;
	}

	public BoundingBox region() {
		return this.region;
	}

	/** Positions processed so far. */
	public long checked() {
		return this.checked;
	}

	/** Blocks actually written so far. */
	public long changed() {
		return this.changed;
	}

	public long total() {
		return this.total;
	}

	public int ticks() {
		return this.ticks;
	}

	public boolean isDone() {
		return this.section >= this.sections.size();
	}

	/** 0..1 */
	public double progress() {
		return this.total == 0 ? 1.0 : Math.min(1.0, (double) this.checked / this.total);
	}

	/**
	 * Works for at most {@code budgetNanos}.
	 *
	 * @return whether the job is done
	 */
	public boolean tick(long budgetNanos) {
		if (isDone()) {
			return true;
		}

		this.ticks++;
		long deadline = System.nanoTime() + budgetNanos;

		if (!this.entitiesCleared) {
			clearEntities();
			this.entitiesCleared = true;
		}

		int sinceClock = 0;

		while (!isDone()) {
			BoundingBox box = this.sections.get(this.section);

			if (!this.sectionStarted) {
				LevelChunk chunk = this.level.getChunk(SectionPos.blockToSectionCoord(box.minX()), SectionPos.blockToSectionCoord(box.minZ()));

				if (canSkip(chunk, box)) {
					this.checked += volume(box);
					this.section++;
					continue;
				}

				this.sectionStarted = true;
				this.x = box.minX();
				this.y = box.minY();
				this.z = box.minZ();
			}

			LevelChunk chunk = this.level.getChunk(SectionPos.blockToSectionCoord(box.minX()), SectionPos.blockToSectionCoord(box.minZ()));
			placeOne(chunk);

			if (!advance(box)) {
				this.section++;
				this.sectionStarted = false;
			}

			if (++sinceClock >= CHECK_CLOCK_EVERY) {
				sinceClock = 0;

				if (System.nanoTime() >= deadline) {
					break;
				}
			}
		}

		if (isDone()) {
			// Entities of chunks that were still loading at the start, and items that popped out meanwhile.
			clearEntities();
		}

		return isDone();
	}

	/** Finishes the job now, in one go (tests, small maps). */
	public void runToCompletion() {
		while (!tick(Long.MAX_VALUE / 4)) {
			// keep going
		}
	}

	private void placeOne(LevelChunk chunk) {
		this.cursor.set(this.x, this.y, this.z);
		BlockState target = this.template.getState(this.x - this.origin.getX(), this.y - this.origin.getY(), this.z - this.origin.getZ());
		BlockState current = chunk.getBlockState(this.cursor);
		this.checked++;

		if (current != target) {
			this.level.setBlock(this.cursor, target, FLAGS);
			this.changed++;
		}
	}

	/** Moves to the next position of the section box; false when the box is finished. */
	private boolean advance(BoundingBox box) {
		if (++this.x <= box.maxX()) {
			return true;
		}

		this.x = box.minX();

		if (++this.z <= box.maxZ()) {
			return true;
		}

		this.z = box.minZ();
		return ++this.y <= box.maxY();
	}

	/** A section with only air, where the template has no blocks either, needs no work. */
	private boolean canSkip(LevelChunk chunk, BoundingBox box) {
		if (this.templateBlocks.isPresent() && this.templateBlocks.get().intersects(box)) {
			return false;
		}

		int sectionY = SectionPos.blockToSectionCoord(box.minY());
		int index = chunk.getSectionIndexFromSectionY(sectionY);

		if (index < 0 || index >= chunk.getSections().length) {
			return true;
		}

		LevelChunkSection section = chunk.getSection(index);
		return section.hasOnlyAir();
	}

	private static long volume(BoundingBox box) {
		return (long) (box.maxX() - box.minX() + 1) * (box.maxY() - box.minY() + 1) * (box.maxZ() - box.minZ() + 1);
	}

	/** Removes dropped items and every other non-player entity from the region before placing. */
	private void clearEntities() {
		AABB box = new AABB(this.region.minX(), this.region.minY(), this.region.minZ(),
				this.region.maxX() + 1, this.region.maxY() + 1, this.region.maxZ() + 1);

		for (Entity entity : this.level.getEntities((Entity) null, box, entity -> !(entity instanceof Player))) {
			entity.discard();
		}
	}
}
