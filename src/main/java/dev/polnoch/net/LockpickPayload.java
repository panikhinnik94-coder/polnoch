package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 5): the lock pick's game of the player — started, a pin lifted, a miss, or over (and how).
 *
 * @param active      the game goes on
 * @param pin         pins lifted so far
 * @param pins        pins of the lock
 * @param center      where the zone of the current pin is, 0–1 across the lock
 * @param width       width of a zone, 0–1
 * @param sweepTicks  ticks the marker takes to run across the lock
 * @param mistakes    misses so far
 * @param maxMistakes misses that break the pick
 * @param result      what the last press did ({@code Lockpicking.Result} ordinal)
 */
public record LockpickPayload(boolean active, int pin, int pins, float center, float width, int sweepTicks, int mistakes, int maxMistakes, int result)
		implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LockpickPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("lockpick"));
	public static final StreamCodec<ByteBuf, LockpickPayload> STREAM_CODEC = StreamCodec.of(LockpickPayload::write, LockpickPayload::read);

	private static void write(ByteBuf buf, LockpickPayload payload) {
		ByteBufCodecs.BOOL.encode(buf, payload.active);
		ByteBufCodecs.VAR_INT.encode(buf, payload.pin);
		ByteBufCodecs.VAR_INT.encode(buf, payload.pins);
		ByteBufCodecs.FLOAT.encode(buf, payload.center);
		ByteBufCodecs.FLOAT.encode(buf, payload.width);
		ByteBufCodecs.VAR_INT.encode(buf, payload.sweepTicks);
		ByteBufCodecs.VAR_INT.encode(buf, payload.mistakes);
		ByteBufCodecs.VAR_INT.encode(buf, payload.maxMistakes);
		ByteBufCodecs.VAR_INT.encode(buf, payload.result);
	}

	private static LockpickPayload read(ByteBuf buf) {
		return new LockpickPayload(ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
				ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.FLOAT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
				ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
