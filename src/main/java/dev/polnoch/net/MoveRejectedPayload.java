package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Motion;

/** Server → client: the move the client started is not allowed (no stamina, no obstacle there): stop it. */
public record MoveRejectedPayload(Motion motion) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MoveRejectedPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("move_rejected"));
	public static final StreamCodec<ByteBuf, MoveRejectedPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(Motion::byOrdinal, Motion::ordinal), MoveRejectedPayload::motion,
			MoveRejectedPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
