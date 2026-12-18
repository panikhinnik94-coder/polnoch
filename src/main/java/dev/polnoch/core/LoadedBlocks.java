package dev.polnoch.core;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * v0.6.3 (Issue #24, «займись плотно оптимизацией»): the blocks of loaded chunks, read straight from the chunks. {@code
 * Level.getBlockState} asks the chunk source each time, and on the server a chunk that is not among the last four it was
 * asked for costs a ticket (an object and a map of tickets) — the searches that read thousands of blocks over many chunks
 * (the ways of the enemies, the sounds, the light) spent much of their time there. A reader keeps the chunks it met, for
 * the tick it met them in (the next tick asks again: chunks unload between ticks). The server's ticks are counted by
 * {@link #serverTicked} (the time of a trial's level is asked through the level it is made from, too slowly for every
 * block); a client's reader goes by its level's time.
 *
 * <p>A chunk that is not loaded reads as {@code null}, and is never loaded for it (the callers take it for a wall, as
 * they did after {@code hasChunkAt}). Not thread-safe: one reader serves one thread (the server's or the client's).
 */
public final class LoadedBlocks {
	private static final LevelChunk ABSENT = null;

	/** The server's ticks so far (only the server thread counts them). */
	private static volatile long serverTicks;

	private final Level level;
	private final boolean client;
	private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
	private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
	private long tick = Long.MIN_VALUE;
	private long lastKey;
	private LevelChunk last;
	private boolean hasLast;

	public LoadedBlocks(Level level) {
		this.level = level;
		this.client = level.isClientSide();
	}

	/** The server's tick ends (before the rounds tick): the chunks the readers kept are asked for again. */
	public static void serverTicked() {
		serverTicks++;
	}

	public Level level() {
		return this.level;
	}

	/** The loaded chunk a block is in, or {@code null}. */
	public LevelChunk chunk(int x, int z) {
		int chunkX = x >> 4;
		int chunkZ = z >> 4;
		long key = (long) chunkZ << 32 | chunkX & 0xFFFFFFFFL;

		long now = this.client ? this.level.getGameTime() : serverTicks;

		if (now != this.tick) {
			this.tick = now;
			this.chunks.clear();
			this.hasLast = false;
		}

		if (this.hasLast && key == this.lastKey) {
			return this.last;
		}

		LevelChunk chunk;

		if (this.chunks.containsKey(key)) {
			chunk = this.chunks.get(key);
		} else {
			chunk = this.level.getChunkSource().getChunkNow(chunkX, chunkZ);
			this.chunks.put(key, chunk == null ? ABSENT : chunk);
		}

		this.lastKey = key;
		this.last = chunk;
		this.hasLast = true;
		return chunk;
	}

	/** Whether the chunk of a block is loaded. */
	public boolean loaded(int x, int z) {
		return chunk(x, z) != null;
	}

	/** The block at a place, or {@code null} where its chunk is not loaded (above and below the world: air). */
	public BlockState get(int x, int y, int z) {
		LevelChunk chunk = chunk(x, z);
		return chunk == null ? null : chunk.getBlockState(this.cursor.set(x, y, z));
	}

	/** The block at a place, or {@code null} where its chunk is not loaded. */
	public BlockState get(BlockPos pos) {
		return get(pos.getX(), pos.getY(), pos.getZ());
	}
}
