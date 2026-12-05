package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;

/**
 * Client → server: the player put a team mark where they look. The server decides what kind of mark it is (a point,
 * an enemy, an item) and shows it to the team.
 *
 * @param pos    the point the player looked at
 * @param entity id of the entity looked at, or -1 for a block
 */
public record PingRequestPayload(Vec3 pos, int entity) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<PingRequestPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("ping_request"));
	public static final StreamCodec<ByteBuf, PingRequestPayload> STREAM_CODEC = StreamCodec.composite(
			Vec3.STREAM_CODEC, PingRequestPayload::pos,
			ByteBufCodecs.VAR_INT, PingRequestPayload::entity,
			PingRequestPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
