package dev.polnoch.net;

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
 */
public record AtmospherePayload(int fogColor, float fogStart, float fogEnd, int skyColor, int lightTint, int ambient, float darkness, int tint,
		float saturation, float flicker, float floor, float glints, float edges) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<AtmospherePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("atmosphere"));
	public static final StreamCodec<ByteBuf, AtmospherePayload> STREAM_CODEC = StreamCodec.of(AtmospherePayload::write, AtmospherePayload::read);

	/** The payload of a trial's atmosphere. */
	public static AtmospherePayload of(Atmosphere atmosphere) {
		return new AtmospherePayload(atmosphere.fogColor(), (float) atmosphere.fogStart(), (float) atmosphere.fogEnd(), atmosphere.skyColor().orElse(-1),
				atmosphere.lightTint().orElse(-1), atmosphere.ambient().orElse(-1), (float) atmosphere.darkness(), atmosphere.tint(),
				(float) atmosphere.saturation(), (float) atmosphere.flicker(), (float) atmosphere.sight().floor(), (float) atmosphere.sight().glints(),
				(float) atmosphere.sight().edges());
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
	}

	private static AtmospherePayload read(ByteBuf buf) {
		return new AtmospherePayload(ByteBufCodecs.INT.decode(buf), ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf),
				ByteBufCodecs.INT.decode(buf), ByteBufCodecs.INT.decode(buf), ByteBufCodecs.INT.decode(buf), ByteBufCodecs.FLOAT.decode(buf),
				ByteBufCodecs.INT.decode(buf), ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf),
				ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
