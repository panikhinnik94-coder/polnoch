package dev.polnoch.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;
import dev.polnoch.sound.Mood;

/**
 * Server → client (stage 10): what the player's round sounds like now ({@link Mood}) — the client's music follows it.
 * Sent when the player comes into the pavilion and whenever the mood changes or the tension changes noticeably.
 *
 * @param playing whether the round plays (false in the finale and after it: the music of the round falls silent)
 * @param mood    the mood
 * @param tension how close the danger is while nobody hunts the player, 0–1 (the tension layer grows with it)
 */
public record MoodPayload(boolean playing, Mood mood, float tension) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MoodPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("mood"));
	public static final StreamCodec<ByteBuf, MoodPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, MoodPayload::playing,
			ByteBufCodecs.VAR_INT.map(Mood::byOrdinal, Mood::ordinal), MoodPayload::mood,
			ByteBufCodecs.FLOAT, MoodPayload::tension,
			MoodPayload::new
	);
	/** No round plays. */
	public static final MoodPayload NONE = new MoodPayload(false, Mood.CALM, 0.0F);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
