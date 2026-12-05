package dev.polnoch.body;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What everyone may know about a player's body in a round: the health stage, the current move, the unconscious
 * timer, who is helping them up and whether they carry a load. Attachment {@code polnoch:body}, synced to every
 * client that sees the player (poses and animations of others need it); not saved. The server is the only one that
 * sets it.
 *
 * @param stage        health stage
 * @param motion       the move the player makes (crawl, vault, slide), confirmed by the server
 * @param downedUntil  game time when an unconscious player drops out (0 when not unconscious)
 * @param revive       progress of being helped up, 0–1000 (0 when nobody helps)
 * @param reviver      name of the helper ("" when nobody helps; the player's own name for «Стальной хребет»)
 * @param selfRevive   the player can get up alone (habit «Стальной хребет», once per trial)
 * @param burdened     the player carries a heavy load (a carry task): walking only — no sprinting, jumping or moves
 */
public record BodyState(HealthStage stage, Motion motion, long downedUntil, int revive, String reviver, boolean selfRevive,
		boolean burdened) {
	public static final BodyState DEFAULT = new BodyState(HealthStage.INTACT, Motion.NONE, 0L, 0, "", false, false);

	public static final StreamCodec<ByteBuf, BodyState> STREAM_CODEC = StreamCodec.of(BodyState::write, BodyState::read);

	private static void write(ByteBuf buf, BodyState state) {
		ByteBufCodecs.VAR_INT.encode(buf, state.stage.ordinal());
		ByteBufCodecs.VAR_INT.encode(buf, state.motion.ordinal());
		ByteBufCodecs.VAR_LONG.encode(buf, state.downedUntil);
		ByteBufCodecs.VAR_INT.encode(buf, state.revive);
		ByteBufCodecs.STRING_UTF8.encode(buf, state.reviver);
		ByteBufCodecs.BOOL.encode(buf, state.selfRevive);
		ByteBufCodecs.BOOL.encode(buf, state.burdened);
	}

	private static BodyState read(ByteBuf buf) {
		int stage = ByteBufCodecs.VAR_INT.decode(buf);
		int motion = ByteBufCodecs.VAR_INT.decode(buf);
		long downedUntil = ByteBufCodecs.VAR_LONG.decode(buf);
		int revive = ByteBufCodecs.VAR_INT.decode(buf);
		String reviver = ByteBufCodecs.STRING_UTF8.decode(buf);
		boolean selfRevive = ByteBufCodecs.BOOL.decode(buf);
		boolean burdened = ByteBufCodecs.BOOL.decode(buf);
		HealthStage[] stages = HealthStage.values();
		return new BodyState(stages[Math.floorMod(stage, stages.length)], Motion.byOrdinal(motion), downedUntil, revive, reviver, selfRevive,
				burdened);
	}

	public boolean downed() {
		return this.stage == HealthStage.DOWNED;
	}

	/** The player is kept low: unconscious players crawl, and every move is made lying down. */
	public boolean prone() {
		return downed() || this.motion != Motion.NONE;
	}

	/** Seconds until an unconscious player drops out, at game time {@code now}. */
	public int downedSecondsLeft(long now) {
		return downed() ? (int) Math.max(0, (this.downedUntil - now + 19) / 20) : 0;
	}

	public BodyState withStage(HealthStage value) {
		return new BodyState(value, this.motion, this.downedUntil, this.revive, this.reviver, this.selfRevive, this.burdened);
	}

	public BodyState withMotion(Motion value) {
		return new BodyState(this.stage, value, this.downedUntil, this.revive, this.reviver, this.selfRevive, this.burdened);
	}

	public BodyState withDownedUntil(long value) {
		return new BodyState(this.stage, this.motion, value, this.revive, this.reviver, this.selfRevive, this.burdened);
	}

	public BodyState withRevive(int value, String by) {
		return new BodyState(this.stage, this.motion, this.downedUntil, value, by, this.selfRevive, this.burdened);
	}

	public BodyState withSelfRevive(boolean value) {
		return new BodyState(this.stage, this.motion, this.downedUntil, this.revive, this.reviver, value, this.burdened);
	}

	public BodyState withBurdened(boolean value) {
		return new BodyState(this.stage, this.motion, this.downedUntil, this.revive, this.reviver, this.selfRevive, value);
	}
}
