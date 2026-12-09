package dev.polnoch.stealth;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What a player's own client knows about their stealth: how visible they are, the light, their breath, whether an
 * enemy is near their hiding spot, their last noise. Attachment {@code polnoch:stealth}, synced only to the owner;
 * not saved. Where they hide is in {@code polnoch:body} (everyone sees its pose).
 *
 * @param visibility   visibility, percent (0–100)
 * @param light        light level at the player
 * @param facing       the side of the hiding spot the player looks out of (0 south, 1 west, 2 north, 3 east), −1 when
 *                     not shut in
 * @param breath       breath left, percent
 * @param holding      holding the breath now
 * @param breathless   out of breath: cannot hold it again yet
 * @param threat       how close an enemy is to the hidden player: 0 none, 1 within the heartbeat range, 2 within two
 *                     thirds of it, 3 within a third
 * @param noiseRadius  radius of the player's last noise, in tenths of a block
 * @param noiseSerial  counts the player's noises (the client flashes the noise mark when it changes)
 * @param hunted       stage 9: whether an enemy hunts the player — {@link #HUNT_NONE}, {@link #HUNT_SEARCH} (it lost them
 *                     and looks for them) or {@link #HUNT_CHASE} (it runs at them); the client closes the picture in
 */
public record StealthState(int visibility, int light, int facing, int breath, boolean holding, boolean breathless, int threat, int noiseRadius,
		int noiseSerial, int hunted) {
	public static final int HUNT_NONE = 0;
	public static final int HUNT_SEARCH = 1;
	public static final int HUNT_CHASE = 2;
	public static final StealthState NONE = new StealthState(0, 0, -1, 100, false, false, 0, 0, 0, HUNT_NONE);

	public static final StreamCodec<ByteBuf, StealthState> STREAM_CODEC = StreamCodec.of(StealthState::write, StealthState::read);

	private static void write(ByteBuf buf, StealthState state) {
		ByteBufCodecs.VAR_INT.encode(buf, state.visibility);
		ByteBufCodecs.VAR_INT.encode(buf, state.light);
		ByteBufCodecs.VAR_INT.encode(buf, state.facing + 1);
		ByteBufCodecs.VAR_INT.encode(buf, state.breath);
		ByteBufCodecs.BOOL.encode(buf, state.holding);
		ByteBufCodecs.BOOL.encode(buf, state.breathless);
		ByteBufCodecs.VAR_INT.encode(buf, state.threat);
		ByteBufCodecs.VAR_INT.encode(buf, state.noiseRadius);
		ByteBufCodecs.VAR_INT.encode(buf, state.noiseSerial);
		ByteBufCodecs.VAR_INT.encode(buf, state.hunted);
	}

	private static StealthState read(ByteBuf buf) {
		return new StealthState(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf) - 1,
				ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
				ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf));
	}
}
