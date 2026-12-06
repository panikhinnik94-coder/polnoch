package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server (stage 4): a grabbed player pressed the jump key to break free. The server counts at most one press a
 * tick and only while an enemy holds the player.
 */
public record StrugglePayload() implements CustomPacketPayload {
	public static final StrugglePayload INSTANCE = new StrugglePayload();
	public static final CustomPacketPayload.Type<StrugglePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("struggle"));
	public static final StreamCodec<ByteBuf, StrugglePayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
