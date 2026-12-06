package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server (stage 5): a press in the lock pick's game with the marker at {@code position} (0–1 across the lock),
 * or the player gave up ({@code cancel}).
 */
public record LockpickInputPayload(float position, boolean cancel) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LockpickInputPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("lockpick_input"));
	public static final StreamCodec<ByteBuf, LockpickInputPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.FLOAT, LockpickInputPayload::position,
			ByteBufCodecs.BOOL, LockpickInputPayload::cancel,
			LockpickInputPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
