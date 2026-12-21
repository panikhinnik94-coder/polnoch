package dev.polnoch.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 17): the scale of silence of the archive ({@code trial.RoundArchive}) — sent when it changes, a
 * whole percent at a time, to every player of the round.
 *
 * @param shown   whether the round has a scale (false: the client puts it away)
 * @param percent how full it is, 0–100
 * @param calls   how many times it has called the Librarian: one more — the scale flashes
 */
public record SilencePayload(boolean shown, int percent, int calls) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<SilencePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("silence"));
	public static final StreamCodec<ByteBuf, SilencePayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, SilencePayload::shown,
			ByteBufCodecs.VAR_INT, SilencePayload::percent,
			ByteBufCodecs.VAR_INT, SilencePayload::calls,
			SilencePayload::new
	);
	/** No scale. */
	public static final SilencePayload NONE = new SilencePayload(false, 0, 0);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
