package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client: the numbers the client needs to make moves on its own, from the round's balance and the player's
 * habits. Sent when the player enters the round's pavilion (and again after a reconnect).
 *
 * @param vaultTicks     how long a vault takes
 * @param vaultMaxHeight highest obstacle to vault over, in blocks
 * @param slideTicks     how long a slide takes
 * @param slideSpeed     speed at the start of a slide, blocks per tick
 * @param vaultCost      stamina a vault takes, percent
 * @param slideCost      stamina a slide takes, percent
 */
public record BodyRulesPayload(int vaultTicks, float vaultMaxHeight, int slideTicks, float slideSpeed, int vaultCost, int slideCost)
		implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<BodyRulesPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("body_rules"));
	public static final StreamCodec<ByteBuf, BodyRulesPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, BodyRulesPayload::vaultTicks,
			ByteBufCodecs.FLOAT, BodyRulesPayload::vaultMaxHeight,
			ByteBufCodecs.VAR_INT, BodyRulesPayload::slideTicks,
			ByteBufCodecs.FLOAT, BodyRulesPayload::slideSpeed,
			ByteBufCodecs.VAR_INT, BodyRulesPayload::vaultCost,
			ByteBufCodecs.VAR_INT, BodyRulesPayload::slideCost,
			BodyRulesPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
