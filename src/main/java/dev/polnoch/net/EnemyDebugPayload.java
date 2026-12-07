package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;

/**
 * Server → client, only while debug mode is on (stage 4): every enemy of the round for the AI debug overlay — its
 * state and what it is busy with, the leaf of its behavior tree that runs (stage 22), how aware it is, whom it hunts,
 * its cone of sight, its path and the place it heads for.
 *
 * @param enemies every enemy of the round
 */
public record EnemyDebugPayload(List<EnemyLine> enemies) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<EnemyDebugPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("enemy_debug"));
	/** Hides the overlay. */
	public static final EnemyDebugPayload EMPTY = new EnemyDebugPayload(List.of());

	public static final StreamCodec<ByteBuf, EnemyDebugPayload> STREAM_CODEC = StreamCodec.of(EnemyDebugPayload::write, EnemyDebugPayload::read);
	private static final int MAX_ENEMIES = 64;
	private static final int MAX_POINTS = 64;

	private static void write(ByteBuf buf, EnemyDebugPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, payload.enemies.size());

		for (EnemyLine line : payload.enemies) {
			EnemyLine.write(buf, line);
		}
	}

	private static EnemyDebugPayload read(ByteBuf buf) {
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX_ENEMIES);
		List<EnemyLine> lines = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			lines.add(EnemyLine.read(buf));
		}

		return new EnemyDebugPayload(List.copyOf(lines));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	/**
	 * @param entity     the enemy's entity id
	 * @param name       lang key of its name
	 * @param state      {@code EnemyState} ordinal
	 * @param activity   {@code EnemyActivity} ordinal
	 * @param node       {@code BehaviorNode.Type} ordinal of the leaf that ran, or -1
	 * @param awareness  how aware it is of the player it noticed most, percent
	 * @param target     the name of the player it hunts ("" for nobody)
	 * @param headYaw    where its head looks
	 * @param fov        the full angle of its cone of sight, degrees
	 * @param sightRange how far it sees a player walking in full light, blocks
	 * @param path       the points of its path ahead
	 * @param heading    the last known place of its target, or the point it wants to look at
	 */
	public record EnemyLine(int entity, String name, int state, int activity, int node, int awareness, String target, float headYaw, float fov,
			float sightRange, List<Vec3> path, Optional<Vec3> heading) {
		private static void write(ByteBuf buf, EnemyLine line) {
			ByteBufCodecs.VAR_INT.encode(buf, line.entity);
			ByteBufCodecs.STRING_UTF8.encode(buf, line.name);
			ByteBufCodecs.VAR_INT.encode(buf, line.state);
			ByteBufCodecs.VAR_INT.encode(buf, line.activity);
			ByteBufCodecs.VAR_INT.encode(buf, line.node + 1);
			ByteBufCodecs.VAR_INT.encode(buf, line.awareness);
			ByteBufCodecs.STRING_UTF8.encode(buf, line.target);
			ByteBufCodecs.FLOAT.encode(buf, line.headYaw);
			ByteBufCodecs.FLOAT.encode(buf, line.fov);
			ByteBufCodecs.FLOAT.encode(buf, line.sightRange);
			ByteBufCodecs.VAR_INT.encode(buf, line.path.size());

			for (Vec3 point : line.path) {
				Vec3.STREAM_CODEC.encode(buf, point);
			}

			ByteBufCodecs.BOOL.encode(buf, line.heading.isPresent());
			line.heading.ifPresent(point -> Vec3.STREAM_CODEC.encode(buf, point));
		}

		private static EnemyLine read(ByteBuf buf) {
			int entity = ByteBufCodecs.VAR_INT.decode(buf);
			String name = ByteBufCodecs.STRING_UTF8.decode(buf);
			int state = ByteBufCodecs.VAR_INT.decode(buf);
			int activity = ByteBufCodecs.VAR_INT.decode(buf);
			int node = ByteBufCodecs.VAR_INT.decode(buf) - 1;
			int awareness = ByteBufCodecs.VAR_INT.decode(buf);
			String target = ByteBufCodecs.STRING_UTF8.decode(buf);
			float headYaw = ByteBufCodecs.FLOAT.decode(buf);
			float fov = ByteBufCodecs.FLOAT.decode(buf);
			float sightRange = ByteBufCodecs.FLOAT.decode(buf);
			int points = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX_POINTS);
			List<Vec3> path = new ArrayList<>(points);

			for (int i = 0; i < points; i++) {
				path.add(Vec3.STREAM_CODEC.decode(buf));
			}

			Optional<Vec3> heading = ByteBufCodecs.BOOL.decode(buf) ? Optional.of(Vec3.STREAM_CODEC.decode(buf)) : Optional.empty();
			return new EnemyLine(entity, name, state, activity, node, awareness, target, headYaw, fov, sightRange, List.copyOf(path), heading);
		}
	}
}
