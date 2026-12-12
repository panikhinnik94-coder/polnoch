package dev.polnoch.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;
import dev.polnoch.sound.SoundCue;

/**
 * Server → client (stage 10): an accent of the round's sound ({@link SoundCue}) — the client plays it over the music,
 * with no place in the world.
 *
 * @param cue which
 */
public record SoundCuePayload(SoundCue cue) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<SoundCuePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("sound_cue"));
	public static final StreamCodec<ByteBuf, SoundCuePayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(SoundCue::byOrdinal, SoundCue::ordinal), SoundCuePayload::cue,
			SoundCuePayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
