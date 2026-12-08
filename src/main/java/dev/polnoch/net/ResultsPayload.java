package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 6): the results of a round («итоги») for the results screen. Sent once, when the round counts
 * them; the client shows the screen while the trial panel says the round is in its results state.
 *
 * @param trial              lang key of the trial name
 * @param outcome            lang key of how it ended
 * @param success            whether the team won
 * @param rating             «рейтинг эфира», S to D
 * @param seconds            time played
 * @param stagesDone         stages done
 * @param stagesTotal        stages of the trial
 * @param tasksDone          tasks done
 * @param tasksTotal         tasks of the trial
 * @param detections         times the players were spotted
 * @param revives            times a teammate was helped up
 * @param cooperative        tasks done together
 * @param trapsTriggered traps somebody set off (tripwires, and the traps of stage 7)
 * @param trapsDisarmed  traps taken off, cut, silenced or opened on a teammate
 * @param trapsHung      traps the round had
 * @param seed           the seed (to replay the same layout)
 * @param difficulty     lang key of the round's difficulty (stage 7)
 * @param onAir          the rating of «ЭФИР» at the end, or -1 for a round without the threat director
 * @param multiplier     the reward multiplier risk earned
 * @param players            everyone who played
 */
public record ResultsPayload(String trial, String outcome, boolean success, String rating, int seconds, int stagesDone, int stagesTotal, int tasksDone,
		int tasksTotal, int detections, int revives, int cooperative, int trapsTriggered, int trapsDisarmed, int trapsHung, long seed,
		String difficulty, int onAir, float multiplier, List<Player> players) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ResultsPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("results"));
	public static final StreamCodec<ByteBuf, ResultsPayload> STREAM_CODEC = StreamCodec.of(ResultsPayload::write, ResultsPayload::read);
	public static final int MAX_PLAYERS = 16;

	/**
	 * A player of the round.
	 *
	 * @param name  the player's name
	 * @param role  {@code PlayerRole} ordinal at the end
	 * @param tasks tasks the player finished
	 * @param self  this is the receiving player
	 */
	public record Player(String name, int role, int tasks, boolean self) {
	}

	/** "m:ss" */
	public String time() {
		return String.format("%d:%02d", this.seconds / 60, this.seconds % 60);
	}

	private static void write(ByteBuf buf, ResultsPayload payload) {
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.trial);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.outcome);
		ByteBufCodecs.BOOL.encode(buf, payload.success);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.rating);
		ByteBufCodecs.VAR_INT.encode(buf, payload.seconds);
		ByteBufCodecs.VAR_INT.encode(buf, payload.stagesDone);
		ByteBufCodecs.VAR_INT.encode(buf, payload.stagesTotal);
		ByteBufCodecs.VAR_INT.encode(buf, payload.tasksDone);
		ByteBufCodecs.VAR_INT.encode(buf, payload.tasksTotal);
		ByteBufCodecs.VAR_INT.encode(buf, payload.detections);
		ByteBufCodecs.VAR_INT.encode(buf, payload.revives);
		ByteBufCodecs.VAR_INT.encode(buf, payload.cooperative);
		ByteBufCodecs.VAR_INT.encode(buf, payload.trapsTriggered);
		ByteBufCodecs.VAR_INT.encode(buf, payload.trapsDisarmed);
		ByteBufCodecs.VAR_INT.encode(buf, payload.trapsHung);
		ByteBufCodecs.VAR_LONG.encode(buf, payload.seed);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.difficulty);
		ByteBufCodecs.VAR_INT.encode(buf, payload.onAir + 1);
		ByteBufCodecs.FLOAT.encode(buf, payload.multiplier);
		int count = Math.min(MAX_PLAYERS, payload.players.size());
		ByteBufCodecs.VAR_INT.encode(buf, count);

		for (int i = 0; i < count; i++) {
			Player player = payload.players.get(i);
			ByteBufCodecs.STRING_UTF8.encode(buf, player.name());
			ByteBufCodecs.VAR_INT.encode(buf, player.role());
			ByteBufCodecs.VAR_INT.encode(buf, player.tasks());
			ByteBufCodecs.BOOL.encode(buf, player.self());
		}
	}

	private static ResultsPayload read(ByteBuf buf) {
		String trial = ByteBufCodecs.STRING_UTF8.decode(buf);
		String outcome = ByteBufCodecs.STRING_UTF8.decode(buf);
		boolean success = ByteBufCodecs.BOOL.decode(buf);
		String rating = ByteBufCodecs.STRING_UTF8.decode(buf);
		int seconds = ByteBufCodecs.VAR_INT.decode(buf);
		int stagesDone = ByteBufCodecs.VAR_INT.decode(buf);
		int stagesTotal = ByteBufCodecs.VAR_INT.decode(buf);
		int tasksDone = ByteBufCodecs.VAR_INT.decode(buf);
		int tasksTotal = ByteBufCodecs.VAR_INT.decode(buf);
		int detections = ByteBufCodecs.VAR_INT.decode(buf);
		int revives = ByteBufCodecs.VAR_INT.decode(buf);
		int cooperative = ByteBufCodecs.VAR_INT.decode(buf);
		int trapsTriggered = ByteBufCodecs.VAR_INT.decode(buf);
		int trapsDisarmed = ByteBufCodecs.VAR_INT.decode(buf);
		int trapsHung = ByteBufCodecs.VAR_INT.decode(buf);
		long seed = ByteBufCodecs.VAR_LONG.decode(buf);
		String difficulty = ByteBufCodecs.STRING_UTF8.decode(buf);
		int onAir = ByteBufCodecs.VAR_INT.decode(buf) - 1;
		float multiplier = ByteBufCodecs.FLOAT.decode(buf);
		int count = Math.min(MAX_PLAYERS, ByteBufCodecs.VAR_INT.decode(buf));
		List<Player> players = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			players.add(new Player(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.BOOL.decode(buf)));
		}

		return new ResultsPayload(trial, outcome, success, rating, seconds, stagesDone, stagesTotal, tasksDone, tasksTotal, detections, revives, cooperative,
				trapsTriggered, trapsDisarmed, trapsHung, seed, difficulty, onAir, multiplier, List.copyOf(players));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
