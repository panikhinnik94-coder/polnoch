package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/** Server → client: whether debug mode ({@code /polnoch debug}) is on. Sent on join and on every change. */
public record DebugStatePayload(boolean enabled) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<DebugStatePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("debug_state"));
	public static final StreamCodec<ByteBuf, DebugStatePayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, DebugStatePayload::enabled,
			DebugStatePayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
