package dev.polnoch.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 10): the acoustics of the player's round — which map stands in the pavilion and where, and
 * what a closed door and a wall cost a sound. The client has the map (it is in the mod), so it carries sound over the
 * same rooms and portals the enemies' hearing uses ({@code stealth.RoomSound}): a sound behind a wall comes from the
 * doorway, as far away as its way is long, and every room has its own reverberation. Sent when the player comes into the
 * pavilion.
 *
 * @param map      the id of the map ({@code polnoch:white_hospital})
 * @param origin   the world position of the map's minimum corner
 * @param doorCost blocks of way a closed door costs a sound ({@code stealth.door_cost})
 * @param wallCost blocks of way a solid block costs a sound going straight through ({@code stealth.wall_cost})
 */
public record AcousticsPayload(String map, BlockPos origin, float doorCost, float wallCost) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<AcousticsPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("acoustics"));
	public static final StreamCodec<ByteBuf, AcousticsPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, AcousticsPayload::map,
			BlockPos.STREAM_CODEC, AcousticsPayload::origin,
			ByteBufCodecs.FLOAT, AcousticsPayload::doorCost,
			ByteBufCodecs.FLOAT, AcousticsPayload::wallCost,
			AcousticsPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
