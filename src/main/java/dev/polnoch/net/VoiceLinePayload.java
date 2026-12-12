package dev.polnoch.net;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 10): someone speaks — a voice line of the catalog ({@code sound.SoundCatalog}). The client
 * plays the variant's sound and shows its subtitle: the announcer and the loudspeakers are heard everywhere, an enemy
 * from where it stands (the sound follows the entity).
 *
 * @param line    the line: {@code orderly.spotted}, {@code announcer.white_hospital.hint}
 * @param variant which of its variants, from 0
 * @param entity  the entity id of the enemy that speaks, or −1 for a voice with no place
 */
public record VoiceLinePayload(String line, int variant, int entity) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<VoiceLinePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("voice_line"));
	public static final StreamCodec<ByteBuf, VoiceLinePayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, VoiceLinePayload::line,
			ByteBufCodecs.VAR_INT, VoiceLinePayload::variant,
			ByteBufCodecs.VAR_INT, VoiceLinePayload::entity,
			VoiceLinePayload::new
	);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
