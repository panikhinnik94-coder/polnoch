package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client: what the trial panel of the HUD shows. Texts are lang keys, translated on the client.
 * Sent when something on the panel changes (at most once per tick, in practice about once a second for
 * the timer); {@link #HIDDEN} removes the panel.
 *
 * @param active     whether the player is in a round
 * @param round      round number
 * @param trial      lang key of the trial name
 * @param state      {@code RoundState} ordinal
 * @param stage      lang key of the current stage title ("" before the round plays)
 * @param stageIndex number of the current stage, from 1
 * @param stageCount number of stages
 * @param lines      tasks of the current stage
 * @param seconds    seconds left: in the state (waiting, briefing, results) or until the time limit (playing)
 * @param role       {@code PlayerRole} ordinal of the receiving player
 * @param status     lang key of an extra line ("" for none)
 * @param statusArg  its argument (a percentage, a rating letter...)
 * @param team       the players of the round while it plays (stage 6): who is hurt, down or out, and where they are
 */
public record TrialHudPayload(boolean active, int round, String trial, int state, String stage, int stageIndex, int stageCount,
		List<Line> lines, int seconds, int role, String status, String statusArg, List<Mate> team) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<TrialHudPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("trial_hud"));
	public static final TrialHudPayload HIDDEN = new TrialHudPayload(false, 0, "", 0, "", 0, 0, List.of(), 0, 0, "", "", List.of());
	public static final int MAX_LINES = 16;
	public static final int MAX_TEAM = 16;

	public static final StreamCodec<ByteBuf, TrialHudPayload> STREAM_CODEC = StreamCodec.of(TrialHudPayload::write, TrialHudPayload::read);

	private static void write(ByteBuf buf, TrialHudPayload payload) {
		ByteBufCodecs.BOOL.encode(buf, payload.active);
		ByteBufCodecs.VAR_INT.encode(buf, payload.round);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.trial);
		ByteBufCodecs.VAR_INT.encode(buf, payload.state);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.stage);
		ByteBufCodecs.VAR_INT.encode(buf, payload.stageIndex);
		ByteBufCodecs.VAR_INT.encode(buf, payload.stageCount);
		int count = Math.min(MAX_LINES, payload.lines.size());
		ByteBufCodecs.VAR_INT.encode(buf, count);

		for (int i = 0; i < count; i++) {
			Line line = payload.lines.get(i);
			ByteBufCodecs.STRING_UTF8.encode(buf, line.title());
			ByteBufCodecs.VAR_INT.encode(buf, line.progress());
			ByteBufCodecs.VAR_INT.encode(buf, line.target());
			ByteBufCodecs.VAR_INT.encode(buf, line.flags());
		}

		ByteBufCodecs.VAR_INT.encode(buf, payload.seconds);
		ByteBufCodecs.VAR_INT.encode(buf, payload.role);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.status);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.statusArg);
		int mates = Math.min(MAX_TEAM, payload.team.size());
		ByteBufCodecs.VAR_INT.encode(buf, mates);

		for (int i = 0; i < mates; i++) {
			Mate mate = payload.team.get(i);
			ByteBufCodecs.STRING_UTF8.encode(buf, mate.name());
			ByteBufCodecs.VAR_INT.encode(buf, mate.role());
			ByteBufCodecs.VAR_INT.encode(buf, mate.seconds());
			ByteBufCodecs.STRING_UTF8.encode(buf, mate.place());
			ByteBufCodecs.BOOL.encode(buf, mate.self());
		}
	}

	private static TrialHudPayload read(ByteBuf buf) {
		boolean active = ByteBufCodecs.BOOL.decode(buf);
		int round = ByteBufCodecs.VAR_INT.decode(buf);
		String trial = ByteBufCodecs.STRING_UTF8.decode(buf);
		int state = ByteBufCodecs.VAR_INT.decode(buf);
		String stage = ByteBufCodecs.STRING_UTF8.decode(buf);
		int stageIndex = ByteBufCodecs.VAR_INT.decode(buf);
		int stageCount = ByteBufCodecs.VAR_INT.decode(buf);
		int count = Math.min(MAX_LINES, ByteBufCodecs.VAR_INT.decode(buf));
		List<Line> lines = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			lines.add(new Line(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));
		}

		int seconds = ByteBufCodecs.VAR_INT.decode(buf);
		int role = ByteBufCodecs.VAR_INT.decode(buf);
		String status = ByteBufCodecs.STRING_UTF8.decode(buf);
		String statusArg = ByteBufCodecs.STRING_UTF8.decode(buf);
		int mates = Math.min(MAX_TEAM, ByteBufCodecs.VAR_INT.decode(buf));
		List<Mate> team = new ArrayList<>(mates);

		for (int i = 0; i < mates; i++) {
			team.add(new Mate(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.BOOL.decode(buf)));
		}

		return new TrialHudPayload(active, round, trial, state, stage, stageIndex, stageCount, List.copyOf(lines), seconds, role, status, statusArg,
				List.copyOf(team));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}

	/**
	 * A player of the round on the team panel (stage 6).
	 *
	 * @param name    the player's name
	 * @param role    {@code PlayerRole} ordinal: unhurt, wounded, badly wounded, unconscious, out, escaped
	 * @param seconds unconscious: seconds until they drop out; otherwise 0
	 * @param place   lang key of the room they are in ("" when unknown: outside every room, offline, watching)
	 * @param self    this is the receiving player
	 */
	public record Mate(String name, int role, int seconds, String place, boolean self) {
	}

	/**
	 * A task line.
	 *
	 * @param title    lang key of the task
	 * @param progress done so far
	 * @param target   needed (progress is shown when it is above 1)
	 * @param flags    {@link #DONE}, {@link #LOCKED}, {@link #OPTIONAL}
	 */
	public record Line(String title, int progress, int target, int flags) {
		public static final int DONE = 1;
		public static final int LOCKED = 2;
		public static final int OPTIONAL = 4;

		public boolean has(int flag) {
			return (this.flags & flag) != 0;
		}
	}
}
