package dev.polnoch.stealth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import dev.polnoch.core.TickBudget;

/**
 * The light of a round on the server (stage 22, «поле света»): one list of light sources that the visibility of players
 * ({@link Exposure}) and the dark niches read, so whatever gives light later — spotlights, flares, the lamp of Доктор
 * Шелест — is a source here and nothing else has to know about it.
 *
 * <ul>
 *     <li><b>Blocks.</b> The level's own light: lamps, bulbs, torches, as the game's light engine spreads it
 *     ({@code getMaxLocalRawBrightness}). Always there.</li>
 *     <li><b>Point sources.</b> A lamp without a block: {@code level} at the source, one less per block of distance, up to
 *     {@code range}.</li>
 *     <li><b>Cone sources.</b> A spotlight: {@code level} anywhere within {@code half_angle} of its direction and within
 *     {@code range}.</li>
 * </ul>
 *
 * A point or cone source lights only what it sees: the ray from the source to the place must be clear of blocks (the
 * same shapes that stop an enemy's eyes). With no sources the field gives exactly the light of the blocks, as before
 * stage 22. Debug: {@code /polnoch light}.
 */
public final class LightField {
	/** The brightest light, as of a block. */
	public static final int FULL = 15;
	/** Stage 9: the colour of an ordinary source — white, the client tints nothing. */
	public static final int WHITE = 0xFFFFFF;

	private final Host host;
	private final List<Source> sources = new ArrayList<>();
	private int nextId = 1;
	private long changes;

	public LightField(Host host) {
		this.host = host;
	}

	/** What the field needs from its round. */
	public interface Host {
		ServerLevel level();

		TickBudget budget();
	}

	/** A kind of source. */
	public enum Kind {
		POINT,
		CONE;

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	/**
	 * A light source of the field.
	 *
	 * @param id        number in the round (for {@code /polnoch light remove})
	 * @param kind      point or cone
	 * @param pos       where the light comes from
	 * @param direction where a cone points (a unit vector; unused by a point)
	 * @param halfAngle half the angle of a cone, degrees
	 * @param range     how far it reaches, blocks
	 * @param level     its light, 0–15
	 * @param color     stage 9: the colour of the light as the client tints the picture near it ({@link #WHITE} — none);
	 *                  the light itself is the same for the visibility whatever its colour
	 */
	public record Source(int id, Kind kind, Vec3 pos, Vec3 direction, double halfAngle, double range, int level, int color) {
		/** The light this source gives a place if nothing stands between them; 0 out of its reach. */
		public int reach(Vec3 point) {
			double distance = this.pos.distanceTo(point);

			if (distance > this.range) {
				return 0;
			}

			return switch (this.kind) {
				case POINT -> Math.max(0, this.level - (int) Math.floor(distance));
				case CONE -> inCone(point, distance) ? this.level : 0;
			};
		}

		private boolean inCone(Vec3 point, double distance) {
			if (distance < 1.0e-6) {
				return true;
			}

			Vec3 to = point.subtract(this.pos).scale(1.0 / distance);
			return to.dot(this.direction) >= Math.cos(Math.toRadians(this.halfAngle));
		}
	}

	// --- Sources -----------------------------------------------------------------------------------------

	/** A point source: {@code level} at {@code pos}, one less per block, up to {@code range}. */
	public Source addPoint(Vec3 pos, int level, double range) {
		return addPoint(pos, level, range, WHITE);
	}

	/** A coloured point source (stage 9: an emergency lamp). */
	public Source addPoint(Vec3 pos, int level, double range, int color) {
		return add(new Source(this.nextId++, Kind.POINT, pos, Vec3.ZERO, 0.0, range, Math.clamp(level, 0, FULL), color & WHITE));
	}

	/** A cone source (a spotlight) at {@code pos} pointing along {@code direction}. */
	public Source addCone(Vec3 pos, Vec3 direction, double halfAngle, double range, int level) {
		Vec3 unit = direction.lengthSqr() < 1.0e-9 ? new Vec3(0, 0, 1) : direction.normalize();
		return add(new Source(this.nextId++, Kind.CONE, pos, unit, Math.clamp(halfAngle, 0.0, 90.0), range, Math.clamp(level, 0, FULL), WHITE));
	}

	private Source add(Source source) {
		this.sources.add(source);
		this.changes++;
		return source;
	}

	public boolean remove(int id) {
		boolean removed = this.sources.removeIf(source -> source.id() == id);

		if (removed) {
			this.changes++;
		}

		return removed;
	}

	/**
	 * Moves a source and turns it (stage 15: the lamp of Доктор Шелест goes where he goes). False when there is no such
	 * source.
	 */
	public boolean move(int id, Vec3 pos, Vec3 direction) {
		for (int i = 0; i < this.sources.size(); i++) {
			Source source = this.sources.get(i);

			if (source.id() == id) {
				Vec3 unit = direction.lengthSqr() < 1.0e-9 ? source.direction() : direction.normalize();
				this.sources.set(i, new Source(id, source.kind(), pos, unit, source.halfAngle(), source.range(), source.level(), source.color()));
				this.changes++;
				return true;
			}
		}

		return false;
	}

	public void clear() {
		if (!this.sources.isEmpty()) {
			this.changes++;
		}

		this.sources.clear();
	}

	/**
	 * Stage 9: counts every change of the sources (added, moved, removed), so the round sends the players' clients the
	 * sources only when they changed.
	 */
	public long changes() {
		return this.changes;
	}

	public List<Source> sources() {
		return List.copyOf(this.sources);
	}

	// --- Light ---------------------------------------------------------------------------------------------

	/**
	 * The light at a player: the brighter of the blocks at the feet and at the eyes (the light engine) and of what the
	 * sources give the eyes and the lower body.
	 */
	public int at(ServerPlayer player) {
		ServerLevel level = player.level();
		BlockPos feet = BlockPos.containing(player.getX(), player.getY() + 0.1, player.getZ());
		BlockPos eyes = BlockPos.containing(player.getEyePosition());
		int light = Math.max(level.getMaxLocalRawBrightness(feet), level.getMaxLocalRawBrightness(eyes));

		if (this.sources.isEmpty() || light >= FULL) {
			return light;
		}

		light = Math.max(light, fromSources(level, player.getEyePosition(), light));
		return Math.max(light, fromSources(level, player.position().add(0.0, 0.3, 0.0), light));
	}

	/** The light in a block: the light engine's and the sources' at its middle. */
	public int at(BlockPos pos) {
		ServerLevel level = this.host.level();
		int light = level.getMaxLocalRawBrightness(pos);
		return this.sources.isEmpty() || light >= FULL ? light : Math.max(light, fromSources(level, Vec3.atCenterOf(pos), light));
	}

	/** The brightest source that sees {@code point}, if it is brighter than {@code already}; else 0. */
	private int fromSources(ServerLevel level, Vec3 point, int already) {
		int best = 0;

		for (Source source : this.sources) {
			int light = source.reach(point);

			if (light > Math.max(best, already) && clear(level, source.pos(), point)) {
				best = light;
			}
		}

		return best;
	}

	/** Whether nothing solid stands between the source and the place. */
	private boolean clear(ServerLevel level, Vec3 from, Vec3 to) {
		this.host.budget().add(TickBudget.Work.LIGHT_RAYS, 1);
		BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
		return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(from) >= from.distanceTo(to) - 0.05;
	}
}
