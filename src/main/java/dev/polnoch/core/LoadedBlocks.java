package dev.polnoch.core;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * v0.6.3 (Issue #24, «займись плотно оптимизацией»): the blocks of loaded chunks, read straight from the sections of the
 * chunks. {@code Level.getBlockState} asks the chunk source each time, and on the server a chunk that is not among the
 * last four it was asked for costs a ticket (an object and a map of tickets) — the searches that read thousands of blocks
 * over many chunks (the ways of the enemies, the sounds, the light) spent much of their time there.
 *
 * <p>A reader keeps the chunks it met. Reading the block of the chunk read last (most reads: a search goes round its
 * place) is a section of an array and its palette; going to another chunk, the reader looks whether the tick changed
 * and asks the chunk source again if it did (chunks unload between ticks). The server's ticks are counted by {@link
 * #serverTicked} (the time of a trial's level is asked through the level it is made from, too slowly); a client's reader
 * goes by its level's time.
 *
 * <p>A chunk that is not loaded reads as {@code null}, and is never loaded for it (the callers take it for a wall, as
 * they did after {@code hasChunkAt}). Above and below the world: air. Not thread-safe: one reader serves one thread (the
 * server's or the client's; off the server thread the server gives no chunk).
 */
public final class LoadedBlocks {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	/** The server's ticks so far (the server thread counts them, and only it reads them). */
	private static long serverTicks;

	private final Level level;
	private final boolean client;
	/** The chunks met this tick, by chunk position ({@code null}: not loaded). */
	private final Long2ObjectOpenHashMap<LevelChunk> chunks = new Long2ObjectOpenHashMap<>();
	private long tick = Long.MIN_VALUE;
	/** The chunk read last, its position and sections (no chunk read yet: a position no chunk has). */
	private int lastX = Integer.MIN_VALUE;
	private int lastZ = Integer.MIN_VALUE;
	private LevelChunk last;
	private LevelChunkSection[] sections;
	private int bottom;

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

		if (chunkX != this.lastX || chunkZ != this.lastZ) {
			move(chunkX, chunkZ);
		}

		return this.last;
	}

	/** To another chunk: the one met before this tick, or asked for now. */
	private void move(int chunkX, int chunkZ) {
		long now = this.client ? this.level.getGameTime() : serverTicks;

		if (now != this.tick) {
			this.tick = now;
			this.chunks.clear();
		}

		long key = (long) chunkZ << 32 | chunkX & 0xFFFFFFFFL;
		LevelChunk chunk;

		if (this.chunks.containsKey(key)) {
			chunk = this.chunks.get(key);
		} else {
			chunk = this.level.getChunkSource().getChunkNow(chunkX, chunkZ);
			this.chunks.put(key, chunk);
		}

		this.lastX = chunkX;
		this.lastZ = chunkZ;
		this.last = chunk;

		if (chunk != null) {
			this.sections = chunk.getSections();
			this.bottom = chunk.getMinY() >> 4;
		}
	}

	/** Whether the chunk of a block is loaded. */
	public boolean loaded(int x, int z) {
		return chunk(x, z) != null;
	}

	/** The block at a place, or {@code null} where its chunk is not loaded (above and below the world: air). */
	public BlockState get(int x, int y, int z) {
		if (chunk(x, z) == null) {
			return null;
		}

		int index = (y >> 4) - this.bottom;

		if (index < 0 || index >= this.sections.length) {
			return AIR;
		}

		LevelChunkSection section = this.sections[index];
		return section == null || section.hasOnlyAir() ? AIR : section.getBlockState(x & 15, y & 15, z & 15);
	}

	/** The block at a place, or {@code null} where its chunk is not loaded. */
	public BlockState get(BlockPos pos) {
		return get(pos.getX(), pos.getY(), pos.getZ());
	}
}
