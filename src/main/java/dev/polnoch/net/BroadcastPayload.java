package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 7): the «ЭФИР» plate of the round — the live rating of the broadcast the threat director keeps
 * ({@code trial.ThreatDirector}).
 *
 * @param active     whether the plate is shown (a round with a director, playing)
 * @param rating     the rating, 0–100
 * @param multiplier the reward multiplier the risk has earned so far
 * @param phase      the director's phase ({@code ThreatDirector.Phase} ordinal)
 * @param trend      the rating went up (1), down (-1) or stayed (0) since the last plate
 */
public record BroadcastPayload(boolean active, int rating, float multiplier, int phase, int trend) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<BroadcastPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("broadcast"));
	public static final StreamCodec<ByteBuf, BroadcastPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, BroadcastPayload::active,
			ByteBufCodecs.VAR_INT, BroadcastPayload::rating,
			ByteBufCodecs.FLOAT, BroadcastPayload::multiplier,
			ByteBufCodecs.VAR_INT, BroadcastPayload::phase,
			ByteBufCodecs.VAR_INT, BroadcastPayload::trend,
			BroadcastPayload::new
	);
	/** No plate. */
	public static final BroadcastPayload HIDDEN = new BroadcastPayload(false, 0, 1.0F, 0, 0);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
