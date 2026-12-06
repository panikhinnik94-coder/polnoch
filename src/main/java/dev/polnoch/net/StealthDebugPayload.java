package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;

/**
 * Server → client, only while debug mode is on: the stealth of every player in play of the round (visibility, the range
 * at which they are seen, light, how they move, where they hide, their last noise, breath) and the noises of the last
 * three seconds. The debug overlay draws it; numbers are sent as the server counts them (tenths where noted).
 *
 * @param players every player in play
 * @param noises  recent noises
 */
public record StealthDebugPayload(List<PlayerLine> players, List<NoiseLine> noises) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<StealthDebugPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("stealth_debug"));
	/** Hides the overlay. */
	public static final StealthDebugPayload EMPTY = new StealthDebugPayload(List.of(), List.of());

	public static final StreamCodec<ByteBuf, StealthDebugPayload> STREAM_CODEC = StreamCodec.of(StealthDebugPayload::write, StealthDebugPayload::read);
	private static final int MAX_LINES = 256;

	private static void write(ByteBuf buf, StealthDebugPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, payload.players.size());

		for (PlayerLine line : payload.players) {
			PlayerLine.STREAM_CODEC.encode(buf, line);
		}

		ByteBufCodecs.VAR_INT.encode(buf, payload.noises.size());

		for (NoiseLine line : payload.noises) {
			NoiseLine.STREAM_CODEC.encode(buf, line);
		}
	}

	private static StealthDebugPayload read(ByteBuf buf) {
		int playerCount = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX_LINES);
		List<PlayerLine> players = new ArrayList<>(playerCount);

		for (int i = 0; i < playerCount; i++) {
			players.add(PlayerLine.STREAM_CODEC.decode(buf));
		}

		int noiseCount = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX_LINES);
		List<NoiseLine> noises = new ArrayList<>(noiseCount);

		for (int i = 0; i < noiseCount; i++) {
			noises.add(NoiseLine.STREAM_CODEC.decode(buf));
		}

		return new StealthDebugPayload(List.copyOf(players), List.copyOf(noises));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	/**
	 * @param entity     the player's entity id
	 * @param name       the player's name
	 * @param visibility visibility, percent
	 * @param range      the range at which an enemy sees them, tenths of a block
	 * @param light      light level at the player
	 * @param low        crouching or lying low
	 * @param motion     {@code Exposure.Motion} ordinal
	 * @param hiding     {@code HidingKind} ordinal
	 * @param lastNoise  radius of the player's last noise, tenths of a block
	 * @param breath     breath, percent
	 * @param holding    holding the breath
	 */
	public record PlayerLine(int entity, String name, int visibility, int range, int light, boolean low, int motion, int hiding, int lastNoise,
			int breath, boolean holding) {
		public static final StreamCodec<ByteBuf, PlayerLine> STREAM_CODEC = StreamCodec.of(PlayerLine::write, PlayerLine::read);

		private static void write(ByteBuf buf, PlayerLine line) {
			ByteBufCodecs.VAR_INT.encode(buf, line.entity);
			ByteBufCodecs.STRING_UTF8.encode(buf, line.name);
			ByteBufCodecs.VAR_INT.encode(buf, line.visibility);
			ByteBufCodecs.VAR_INT.encode(buf, line.range);
			ByteBufCodecs.VAR_INT.encode(buf, line.light);
			ByteBufCodecs.BOOL.encode(buf, line.low);
			ByteBufCodecs.VAR_INT.encode(buf, line.motion);
			ByteBufCodecs.VAR_INT.encode(buf, line.hiding);
			ByteBufCodecs.VAR_INT.encode(buf, line.lastNoise);
			ByteBufCodecs.VAR_INT.encode(buf, line.breath);
			ByteBufCodecs.BOOL.encode(buf, line.holding);
		}

		private static PlayerLine read(ByteBuf buf) {
			return new PlayerLine(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf));
		}
	}

	/**
	 * @param pos    where the noise was
	 * @param kind   {@code NoiseKind} ordinal
	 * @param radius radius, tenths of a block
	 * @param age    ticks since it was made
	 * @param source who made it ("" for nobody)
	 */
	public record NoiseLine(Vec3 pos, int kind, int radius, int age, String source) {
		public static final StreamCodec<ByteBuf, NoiseLine> STREAM_CODEC = StreamCodec.composite(
				Vec3.STREAM_CODEC, NoiseLine::pos,
				ByteBufCodecs.VAR_INT, NoiseLine::kind,
				ByteBufCodecs.VAR_INT, NoiseLine::radius,
				ByteBufCodecs.VAR_INT, NoiseLine::age,
				ByteBufCodecs.STRING_UTF8, NoiseLine::source,
				NoiseLine::new
		);
	}
}
