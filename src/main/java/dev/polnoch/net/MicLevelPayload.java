package dev.polnoch.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server (stage 10): how loud the player speaks into their microphone right now — «микрофон как источник
 * шума». The client measures its microphone itself (no voice mod is needed: it works while talking in any voice chat)
 * and sends only this number, never the sound: the server turns it into a voice noise the enemies hear
 * ({@code Senses.voice}). Sent a few times a second while the level is over the player's threshold.
 *
 * @param level loudness over the player's threshold, 0–1 (1 — a shout)
 */
public record MicLevelPayload(float level) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MicLevelPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("mic_level"));
	public static final StreamCodec<ByteBuf, MicLevelPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.FLOAT, MicLevelPayload::level,
			MicLevelPayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
