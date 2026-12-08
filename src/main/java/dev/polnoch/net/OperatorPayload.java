package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 7): the camera a player who dropped out watches now («оператор»), or that they watch none.
 *
 * @param active whether they watch a camera
 * @param index  its number among the cameras that have power, from 1
 * @param count  how many cameras have power
 * @param id     the camera's id on the map
 * @param name   lang key of its name, or empty
 */
public record OperatorPayload(boolean active, int index, int count, String id, String name) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<OperatorPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("operator"));
	public static final StreamCodec<ByteBuf, OperatorPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, OperatorPayload::active,
			ByteBufCodecs.VAR_INT, OperatorPayload::index,
			ByteBufCodecs.VAR_INT, OperatorPayload::count,
			ByteBufCodecs.STRING_UTF8, OperatorPayload::id,
			ByteBufCodecs.STRING_UTF8, OperatorPayload::name,
			OperatorPayload::new
	);
	/** Watching no camera. */
	public static final OperatorPayload HIDDEN = new OperatorPayload(false, 0, 0, "", "");

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
