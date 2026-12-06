package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server: the «hold breath» key went down or up. Only a hidden player with breath left holds it (the server
 * decides).
 *
 * @param holding whether the key is down
 */
public record HoldBreathPayload(boolean holding) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<HoldBreathPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("hold_breath"));
	public static final StreamCodec<ByteBuf, HoldBreathPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, HoldBreathPayload::holding,
			HoldBreathPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
