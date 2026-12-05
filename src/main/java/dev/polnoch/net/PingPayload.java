package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.ping.PingKind;

/**
 * Server → client: a team mark appeared, moved or went away ({@code ticks} = 0). One mark per player: a new mark of
 * the same player replaces the old one.
 *
 * @param id     the mark (its player's network id, stable for the round)
 * @param kind   point, enemy or item
 * @param pos    where it is
 * @param entity entity it follows, or -1
 * @param owner  name of the player who put it
 * @param ticks  ticks it stays from now on; 0 removes it
 */
public record PingPayload(int id, PingKind kind, Vec3 pos, int entity, String owner, int ticks) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<PingPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("ping"));
	public static final StreamCodec<ByteBuf, PingPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, PingPayload::id,
			ByteBufCodecs.VAR_INT.map(PingKind::byOrdinal, PingKind::ordinal), PingPayload::kind,
			Vec3.STREAM_CODEC, PingPayload::pos,
			ByteBufCodecs.VAR_INT, PingPayload::entity,
			ByteBufCodecs.STRING_UTF8, PingPayload::owner,
			ByteBufCodecs.VAR_INT, PingPayload::ticks,
			PingPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
