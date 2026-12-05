package dev.polnoch.interaction;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * What a player uses: a block, an entity, or nothing in particular (a right click into the air, which an unconscious
 * player uses to get up alone).
 */
public sealed interface InteractionTarget {
	/** Where the target is, for the distance check; empty for {@link Nothing}. */
	Optional<Vec3> center(ServerLevel level);

	/** A block at a world position. */
	record OfBlock(BlockPos pos) implements InteractionTarget {
		public OfBlock {
			pos = pos.immutable();
		}

		@Override
		public Optional<Vec3> center(ServerLevel level) {
			return Optional.of(Vec3.atCenterOf(this.pos));
		}
	}

	/** An entity, by its id in the player's level. */
	record OfEntity(int id) implements InteractionTarget {
		public static OfEntity of(Entity entity) {
			return new OfEntity(entity.getId());
		}

		public Optional<Entity> entity(ServerLevel level) {
			return Optional.ofNullable(level.getEntity(this.id)).filter(Entity::isAlive);
		}

		@Override
		public Optional<Vec3> center(ServerLevel level) {
			return entity(level).map(entity -> entity.getBoundingBox().getCenter());
		}
	}

	/** Nothing in particular: the player used the button while aiming at nothing usable. */
	record Nothing() implements InteractionTarget {
		public static final Nothing INSTANCE = new Nothing();

		@Override
		public Optional<Vec3> center(ServerLevel level) {
			return Optional.empty();
		}
	}
}
