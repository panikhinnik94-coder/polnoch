package dev.polnoch.trial.instance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import it.unimi.dsi.fastutil.longs.LongArrayList;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import dev.polnoch.Polnoch;

/**
 * The trial instances: {@value #SIZE} dimensions {@code polnoch:instance_0..7} from the mod's data pack
 * ({@code data/polnoch/dimension/instance_N.json}, dimension type {@code polnoch:trial}: no sky light, no
 * weather, no mobs). A round takes a free one, so up to {@value #SIZE} groups play at once, each on its own map.
 */
public final class InstancePool {
	public static final int SIZE = 8;
	/** Minimum corner of the map inside an instance. */
	public static final BlockPos ORIGIN = new BlockPos(0, 64, 0);

	private final MinecraftServer server;
	private final Map<ResourceKey<Level>, TrialInstance> inUse = new LinkedHashMap<>();

	public InstancePool(MinecraftServer server) {
		this.server = server;
	}

	public static ResourceKey<Level> key(int index) {
		return ResourceKey.create(Registries.DIMENSION, Polnoch.id("instance_" + index));
	}

	public static boolean isInstance(ResourceKey<Level> dimension) {
		return dimension.identifier().getNamespace().equals(Polnoch.MOD_ID) && dimension.identifier().getPath().startsWith("instance_");
	}

	/** Instance levels the server actually has (all {@value #SIZE} unless the data pack was changed). */
	public List<ServerLevel> levels() {
		List<ServerLevel> levels = new ArrayList<>();

		for (int i = 0; i < SIZE; i++) {
			ServerLevel level = this.server.getLevel(key(i));

			if (level != null) {
				levels.add(level);
			}
		}

		return levels;
	}

	public int free() {
		return (int) levels().stream().filter(level -> !this.inUse.containsKey(level.dimension())).count();
	}

	public int busy() {
		return this.inUse.size();
	}

	/** Takes a free instance for a round. */
	public Optional<TrialInstance> acquire(int round) {
		for (ServerLevel level : levels()) {
			if (!this.inUse.containsKey(level.dimension())) {
				TrialInstance instance = new TrialInstance(level.dimension(), level, round);
				this.inUse.put(level.dimension(), instance);
				Polnoch.LOGGER.info("Round #{} took instance {}", round, level.dimension().identifier());
				return Optional.of(instance);
			}
		}

		return Optional.empty();
	}

	public void release(TrialInstance instance) {
		if (this.inUse.remove(instance.key()) != null) {
			instance.unforceChunks();
			Polnoch.LOGGER.info("Round #{} released instance {}", instance.round(), instance.key().identifier());
		}
	}

	/** The instance a level belongs to, if a round uses it. */
	public Optional<TrialInstance> byLevel(ResourceKey<Level> dimension) {
		return Optional.ofNullable(this.inUse.get(dimension));
	}

	/**
	 * After a restart no round is running: chunks a crashed round left forced are let go.
	 * The blocks stay; the next round that takes the instance clears them.
	 */
	public void cleanUpAfterRestart() {
		for (ServerLevel level : levels()) {
			LongArrayList forced = new LongArrayList(level.getForceLoadedChunks());

			for (long packed : forced) {
				ChunkPos chunk = ChunkPos.unpack(packed);
				level.setChunkForced(chunk.x(), chunk.z(), false);
			}

			if (!forced.isEmpty()) {
				Polnoch.LOGGER.info("Instance {}: released {} chunks left forced by an earlier run", level.dimension().identifier(), forced.size());
			}
		}
	}
}
