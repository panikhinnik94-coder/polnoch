package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server: the player let go of the use button. Ends a hold at once and tells a short click from a hold;
 * without it the server waits until the repeated clicks of a held button stop coming.
 */
public record UseReleasedPayload() implements CustomPacketPayload {
	public static final UseReleasedPayload INSTANCE = new UseReleasedPayload();
	public static final CustomPacketPayload.Type<UseReleasedPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("use_released"));
	public static final StreamCodec<ByteBuf, UseReleasedPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
