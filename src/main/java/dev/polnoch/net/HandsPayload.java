package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server (v0.5.1): the hands key — the inventory key, E, in a round, where the inventory is shut — is down
 * (sent again every few ticks while it stays down) or went up. Held on an armed bear trap, it springs the trap by hand:
 * slowly and quietly ({@code InteractionManager.hands}).
 *
 * @param down whether the key is down
 */
public record HandsPayload(boolean down) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<HandsPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("hands"));
	public static final StreamCodec<ByteBuf, HandsPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, HandsPayload::down,
			HandsPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
