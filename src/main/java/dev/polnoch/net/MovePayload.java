package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Motion;

/**
 * Client → server: the player started (or, for {@link Motion#NONE}, stopped lying low) a move. The client moves its
 * own player at once; the server plans the same move from the same position and yaw, and confirms it in the
 * {@code polnoch:body} attachment or refuses it with {@link MoveRejectedPayload}.
 *
 * @param motion {@link Motion#VAULT}, {@link Motion#SLIDE}, {@link Motion#PRONE} or {@link Motion#NONE} (stand up)
 * @param pos    where the player was when the move started
 * @param yaw    which way the player looked
 */
public record MovePayload(Motion motion, Vec3 pos, float yaw) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MovePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("move"));
	public static final StreamCodec<ByteBuf, MovePayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(Motion::byOrdinal, Motion::ordinal), MovePayload::motion,
			Vec3.STREAM_CODEC, MovePayload::pos,
			ByteBufCodecs.FLOAT, MovePayload::yaw,
			MovePayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
