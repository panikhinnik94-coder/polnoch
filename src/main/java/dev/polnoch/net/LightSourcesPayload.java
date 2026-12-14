package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.stealth.LightField;

/**
 * Server → client (stage 9): the light sources of the round's light field ({@link LightField}) — lamps of the hosts,
 * spotlights, emergency lamps. The client lights the world with them (its dynamic light), so a player sees the same
 * light the visibility is counted by. Sent when the player enters the pavilion and whenever the sources change (at most
 * every other tick); an empty list clears them.
 *
 * @param sources the sources, at most {@value #MAX}
 */
public record LightSourcesPayload(List<Light> sources) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LightSourcesPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("light_sources"));
	public static final StreamCodec<ByteBuf, LightSourcesPayload> STREAM_CODEC = StreamCodec.of(LightSourcesPayload::write, LightSourcesPayload::read);
	public static final LightSourcesPayload NONE = new LightSourcesPayload(List.of());
	public static final int MAX = 128;

	/**
	 * One source.
	 *
	 * @param id        its number in the round
	 * @param cone      a cone (a spotlight, a lamp) or a point
	 * @param pos       where the light comes from
	 * @param direction where a cone points
	 * @param halfAngle half the angle of a cone, degrees
	 * @param range     how far it reaches, blocks
	 * @param level     its light, 0–15
	 * @param color     {@code 0xRRGGBB}, white — no tint
	 */
	public record Light(int id, boolean cone, Vec3 pos, Vec3 direction, float halfAngle, float range, int level, int color) {
		public static Light of(LightField.Source source) {
			return new Light(source.id(), source.kind() == LightField.Kind.CONE, source.pos(), source.direction(), (float) source.halfAngle(),
					(float) source.range(), source.level(), source.color());
		}
	}

	/**
	 * The sources of a light field as they stand. v0.5.1: past {@value #MAX}, the dimmest go first — white points before
	 * the emergency lamps, never a lamp of a host or a spotlight (cones).
	 */
	public static LightSourcesPayload of(List<LightField.Source> sources) {
		return of(sources, List.of());
	}

	/**
	 * v0.5.1: the sources of a light field and lights of the picture only (the strips of light under the doors), which
	 * come last: past {@value #MAX}, they go first.
	 */
	public static LightSourcesPayload of(List<LightField.Source> sources, List<Light> extra) {
		List<Light> lights = new ArrayList<>(Math.min(sources.size() + extra.size(), MAX));
		List<LightField.Source> ordered = new ArrayList<>(sources);
		ordered.sort(java.util.Comparator.comparingInt(LightSourcesPayload::rank));

		for (LightField.Source source : ordered) {
			if (lights.size() >= MAX) {
				break;
			}

			lights.add(Light.of(source));
		}

		for (Light light : extra) {
			if (lights.size() >= MAX) {
				break;
			}

			lights.add(light);
		}

		return new LightSourcesPayload(List.copyOf(lights));
	}

	/** Which sources a full payload keeps first: cones, then coloured points, then white points. */
	private static int rank(LightField.Source source) {
		return source.kind() == LightField.Kind.CONE ? 0 : source.color() != LightField.WHITE ? 1 : 2;
	}

	private static void write(ByteBuf buf, LightSourcesPayload payload) {
		int count = Math.min(payload.sources.size(), MAX);
		ByteBufCodecs.VAR_INT.encode(buf, count);

		for (int i = 0; i < count; i++) {
			Light light = payload.sources.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, light.id());
			ByteBufCodecs.BOOL.encode(buf, light.cone());
			vec(buf, light.pos());
			vec(buf, light.direction());
			ByteBufCodecs.FLOAT.encode(buf, light.halfAngle());
			ByteBufCodecs.FLOAT.encode(buf, light.range());
			ByteBufCodecs.VAR_INT.encode(buf, light.level());
			ByteBufCodecs.INT.encode(buf, light.color());
		}
	}

	private static LightSourcesPayload read(ByteBuf buf) {
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<Light> lights = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			int id = ByteBufCodecs.VAR_INT.decode(buf);
			boolean cone = ByteBufCodecs.BOOL.decode(buf);
			Vec3 pos = vec(buf);
			Vec3 direction = vec(buf);
			float halfAngle = ByteBufCodecs.FLOAT.decode(buf);
			float range = ByteBufCodecs.FLOAT.decode(buf);
			int level = ByteBufCodecs.VAR_INT.decode(buf);
			int color = ByteBufCodecs.INT.decode(buf);
			lights.add(new Light(id, cone, pos, direction, halfAngle, range, level, color));
		}

		return new LightSourcesPayload(List.copyOf(lights));
	}

	private static void vec(ByteBuf buf, Vec3 vec) {
		ByteBufCodecs.DOUBLE.encode(buf, vec.x);
		ByteBufCodecs.DOUBLE.encode(buf, vec.y);
		ByteBufCodecs.DOUBLE.encode(buf, vec.z);
	}

	private static Vec3 vec(ByteBuf buf) {
		return new Vec3(ByteBufCodecs.DOUBLE.decode(buf), ByteBufCodecs.DOUBLE.decode(buf), ByteBufCodecs.DOUBLE.decode(buf));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
