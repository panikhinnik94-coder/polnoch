package dev.polnoch.net;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;
import dev.polnoch.trial.Atmosphere;

/**
 * Server → client (stage 9): how the zone of the player's round looks — the trial's {@link Atmosphere}. Sent when the
 * player enters the pavilion or comes back to it; the client draws it while it is inside. Colours are {@code 0xRRGGBB},
 * −1 where the trial keeps the game's.
 *
 * @param fogColor   colour of the fog
 * @param fogStart   where the fog begins, blocks
 * @param fogEnd     where nothing shows through it, blocks
 * @param skyColor   colour of the sky, −1 — the dimension's
 * @param lightTint  colour of the lamps' light, −1 — the game's
 * @param ambient    colour of the deepest dark, −1 — the dimension's
 * @param darkness   how much of the dim picture the darkness swallows, 0–1
 * @param tint       colour the picture is graded towards
 * @param saturation colour of the picture (1 — as drawn)
 * @param flicker    share of faulty lamps that flicker
 * @param floor      v0.5.1: the share of its light the darkest keeps ({@code Atmosphere.Sight})
 * @param glints     v0.5.1: how much of a light spills over the dark around it
 * @param edges      v0.5.1: how much the eye picks out the edges of what is dim
 * @param sounds     v0.6.1: the sounds of the building of the department the player is in, by weight (the names of
 *                   {@code amb.*} events); empty — all of them
 */
public record AtmospherePayload(int fogColor, float fogStart, float fogEnd, int skyColor, int lightTint, int ambient, float darkness, int tint,
		float saturation, float flicker, float floor, float glints, float edges, Map<String, Integer> sounds) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<AtmospherePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("atmosphere"));
	public static final StreamCodec<ByteBuf, AtmospherePayload> STREAM_CODEC = StreamCodec.of(AtmospherePayload::write, AtmospherePayload::read);

	/** The payload of a trial's atmosphere. */
	public static AtmospherePayload of(Atmosphere atmosphere) {
		return new AtmospherePayload(atmosphere.fogColor(), (float) atmosphere.fogStart(), (float) atmosphere.fogEnd(), atmosphere.skyColor().orElse(-1),
				atmosphere.lightTint().orElse(-1), atmosphere.ambient().orElse(-1), (float) atmosphere.darkness(), atmosphere.tint(),
				(float) atmosphere.saturation(), (float) atmosphere.flicker(), (float) atmosphere.sight().floor(), (float) atmosphere.sight().glints(),
				(float) atmosphere.sight().edges(), Map.of());
	}

	/** v0.6.1: the same look in a department: the colour of its lamps, the sounds of its building. */
	public AtmospherePayload withDepartment(int color, Map<String, Integer> departmentSounds) {
		return new AtmospherePayload(this.fogColor, this.fogStart, this.fogEnd, this.skyColor, color, this.ambient, this.darkness, this.tint,
				this.saturation, this.flicker, this.floor, this.glints, this.edges, Map.copyOf(departmentSounds));
	}

	private static void write(ByteBuf buf, AtmospherePayload payload) {
		ByteBufCodecs.INT.encode(buf, payload.fogColor);
		ByteBufCodecs.FLOAT.encode(buf, payload.fogStart);
		ByteBufCodecs.FLOAT.encode(buf, payload.fogEnd);
		ByteBufCodecs.INT.encode(buf, payload.skyColor);
		ByteBufCodecs.INT.encode(buf, payload.lightTint);
		ByteBufCodecs.INT.encode(buf, payload.ambient);
		ByteBufCodecs.FLOAT.encode(buf, payload.darkness);
		ByteBufCodecs.INT.encode(buf, payload.tint);
		ByteBufCodecs.FLOAT.encode(buf, payload.saturation);
		ByteBufCodecs.FLOAT.encode(buf, payload.flicker);
		ByteBufCodecs.FLOAT.encode(buf, payload.floor);
		ByteBufCodecs.FLOAT.encode(buf, payload.glints);
		ByteBufCodecs.FLOAT.encode(buf, payload.edges);
		ByteBufCodecs.VAR_INT.encode(buf, payload.sounds.size());

		for (Map.Entry<String, Integer> sound : new TreeMap<>(payload.sounds).entrySet()) {
			ByteBufCodecs.STRING_UTF8.encode(buf, sound.getKey());
			ByteBufCodecs.VAR_INT.encode(buf, sound.getValue());
		}
	}

	private static AtmospherePayload read(ByteBuf buf) {
		int fogColor = ByteBufCodecs.INT.decode(buf);
		float fogStart = ByteBufCodecs.FLOAT.decode(buf);
		float fogEnd = ByteBufCodecs.FLOAT.decode(buf);
		int skyColor = ByteBufCodecs.INT.decode(buf);
		int lightTint = ByteBufCodecs.INT.decode(buf);
		int ambient = ByteBufCodecs.INT.decode(buf);
		float darkness = ByteBufCodecs.FLOAT.decode(buf);
		int tint = ByteBufCodecs.INT.decode(buf);
		float saturation = ByteBufCodecs.FLOAT.decode(buf);
		float flicker = ByteBufCodecs.FLOAT.decode(buf);
		float floor = ByteBufCodecs.FLOAT.decode(buf);
		float glints = ByteBufCodecs.FLOAT.decode(buf);
		float edges = ByteBufCodecs.FLOAT.decode(buf);
		int count = ByteBufCodecs.VAR_INT.decode(buf);

		if (count < 0 || count > MAX_SOUNDS) {
			throw new IllegalArgumentException("Too many sounds of the building in a department: " + count);
		}

		Map<String, Integer> sounds = new LinkedHashMap<>();

		for (int i = 0; i < count; i++) {
			sounds.put(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf));
		}

		return new AtmospherePayload(fogColor, fogStart, fogEnd, skyColor, lightTint, ambient, darkness, tint, saturation, flicker, floor, glints, edges,
				Map.copyOf(sounds));
	}

	/** The most sounds of the building a department names. */
	static final int MAX_SOUNDS = 32;

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
