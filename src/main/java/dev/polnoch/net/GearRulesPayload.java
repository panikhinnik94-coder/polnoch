package dev.polnoch.net;

import java.util.LinkedHashMap;
import java.util.Map;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 5): how long applying each consumable takes, in ticks, so the client's own animation of using
 * it lasts as long as the server's (the numbers live in the server's data). Sent when the player enters a round.
 *
 * @param useTicks ticks by item id
 */
public record GearRulesPayload(Map<Identifier, Integer> useTicks) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<GearRulesPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("gear_rules"));
	public static final StreamCodec<ByteBuf, GearRulesPayload> STREAM_CODEC = StreamCodec.of(GearRulesPayload::write, GearRulesPayload::read);
	private static final int MAX = 128;

	private static void write(ByteBuf buf, GearRulesPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, Math.min(payload.useTicks.size(), MAX));
		int written = 0;

		for (Map.Entry<Identifier, Integer> entry : payload.useTicks.entrySet()) {
			if (written++ >= MAX) {
				break;
			}

			ByteBufCodecs.STRING_UTF8.encode(buf, entry.getKey().toString());
			ByteBufCodecs.VAR_INT.encode(buf, entry.getValue());
		}
	}

	private static GearRulesPayload read(ByteBuf buf) {
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		Map<Identifier, Integer> ticks = new LinkedHashMap<>();

		for (int i = 0; i < count; i++) {
			Identifier id = Identifier.tryParse(ByteBufCodecs.STRING_UTF8.decode(buf));
			int value = ByteBufCodecs.VAR_INT.decode(buf);

			if (id != null) {
				ticks.put(id, value);
			}
		}

		return new GearRulesPayload(Map.copyOf(ticks));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
