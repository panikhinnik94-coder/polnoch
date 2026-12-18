package dev.polnoch.test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.net.ReplayPayload;
import dev.polnoch.net.WatchersPayload;
import dev.polnoch.trial.Round;

/**
 * Server GameTests of stage 11, the interface: what the server sends to the HUD and the results screen — the frames of
 * the 2D replay keep their fields, the replay and the list of watchers go through their codecs whole. The replay of
 * real rounds is checked where they are played ({@code CoreGameTests.roundIsRecorded}, the bot runs), the watchers where
 * an orderly spots a player ({@code EnemyGameTests.spotsPlayerInLight}).
 */
public class InterfaceGameTests {
	/** A frame of a track packs presence, place, floor and state into an int and gives them back. */
	@GameTest(maxTicks = 20)
	public void replayFramesKeepTheirFields(GameTestHelper helper) {
		int frame = ReplayPayload.frame(true, 37, 1022, 5, 19);
		helper.assertTrue(ReplayPayload.present(frame), "present");
		helper.assertValueEqual(ReplayPayload.x(frame), 18.5F, "x in half blocks");
		helper.assertValueEqual(ReplayPayload.z(frame), 511.0F, "z in half blocks");
		helper.assertValueEqual(ReplayPayload.level(frame), 5, "the floor");
		helper.assertValueEqual(ReplayPayload.state(frame), 19, "the state (a role + hidden)");
		helper.assertTrue(!ReplayPayload.present(ReplayPayload.frame(false, 5, 5, 1, 1)), "an absent frame");
		int clamped = ReplayPayload.frame(true, 5000, -3, 9, 40);
		helper.assertValueEqual(ReplayPayload.x(clamped), ReplayPayload.MAX_SIZE / 2.0F, "x clamped to the plan");
		helper.assertValueEqual(ReplayPayload.z(clamped), 0.0F, "z clamped to the plan");
		helper.assertValueEqual(ReplayPayload.level(clamped), 1, "the floor kept to three bits");
		helper.assertValueEqual(ReplayPayload.state(clamped), 8, "the state kept to five bits");

		// A plan of two bits a point: z after z, x after x.
		byte[] cells = new byte[(5 * 3 + 3) / 4];
		int[][] plan = {{ReplayPayload.WALL, ReplayPayload.WALL, ReplayPayload.DOOR, ReplayPayload.WALL, ReplayPayload.WALL},
				{ReplayPayload.WALL, ReplayPayload.FLOOR, ReplayPayload.FLOOR, ReplayPayload.FLOOR, ReplayPayload.WALL},
				{ReplayPayload.VOID, ReplayPayload.WALL, ReplayPayload.WALL, ReplayPayload.WALL, ReplayPayload.VOID}};

		for (int z = 0; z < 3; z++) {
			for (int x = 0; x < 5; x++) {
				int index = z * 5 + x;
				cells[index >> 2] |= (byte) (plan[z][x] << ((index & 3) * 2));
			}
		}

		ReplayPayload.Level level = new ReplayPayload.Level(1, cells);

		for (int z = 0; z < 3; z++) {
			for (int x = 0; x < 5; x++) {
				helper.assertValueEqual(level.cell(x, z, 5), plan[z][x], "the cell " + x + "," + z);
			}
		}

		helper.assertValueEqual(level.cell(9, 9, 5), ReplayPayload.VOID, "outside the plan: nothing");
		helper.succeed();
	}

	/** The replay goes through its codec whole: plans, tracks with their numbers, marks, the moment, whose it is. */
	@GameTest(maxTicks = 20)
	public void replayCodecKeepsEverything(GameTestHelper helper) {
		int frames = 6;
		int[] walker = new int[frames];
		int[] orderly = new int[frames];

		for (int f = 0; f < frames; f++) {
			walker[f] = ReplayPayload.frame(true, 10 + f * 3, 20, f / 3, f == 4 ? 16 : 0);
			orderly[f] = f < 2 ? 0 : ReplayPayload.frame(true, 40 - f, 22, 0, 5);
		}

		ReplayPayload replay = new ReplayPayload(20, frames, 30, 12,
				List.of(new ReplayPayload.Level(1, new byte[] {1, 2, 3, (byte) 0xFF, 0, 0, 0, 0, 0, 0}), new ReplayPayload.Level(6, new byte[] {9, 9})),
				List.of(new ReplayPayload.Track(ReplayPayload.PLAYER, "Петя", walker, new int[] {12, 3, 4, 1, 0, 1, 2}),
						new ReplayPayload.Track(ReplayPayload.ENEMY, "entity.polnoch.orderly", orderly, new int[0])),
				List.of(new ReplayPayload.Mark(2, ReplayPayload.SPOTTED, 0, 18, 20, 0), new ReplayPayload.Mark(5, ReplayPayload.ESCAPED, 0, 25, 20, 1),
						new ReplayPayload.Mark(3, ReplayPayload.POWER, -1, 0, 0, ReplayPayload.Mark.NOWHERE)),
				Optional.of(new ReplayPayload.Moment(4, 0, "screen.polnoch.results.moment.broke_free", "entity.polnoch.orderly")), 0);
		ReplayPayload back = roundTrip(helper, ReplayPayload.STREAM_CODEC, replay);
		sameReplay(helper, back, replay);
		helper.assertValueEqual(back.forViewer(-1).self(), -1, "the same replay for somebody who did not play");
		helper.succeed();
	}

	/** Who sees the player goes through its codec whole, and an empty list is the empty one. */
	@GameTest(maxTicks = 20)
	public void watchersCodecKeepsEverything(GameTestHelper helper) {
		WatchersPayload watchers = new WatchersPayload(List.of(new WatchersPayload.Watcher(1042, 100, WatchersPayload.HUNTS),
				new WatchersPayload.Watcher(77, 35, WatchersPayload.SEES), new WatchersPayload.Watcher(3, 5, WatchersPayload.AWARE),
				new WatchersPayload.Watcher(9, 60, WatchersPayload.SEARCHES)));
		helper.assertValueEqual(roundTrip(helper, WatchersPayload.STREAM_CODEC, watchers), watchers, "the watchers");
		helper.assertValueEqual(roundTrip(helper, WatchersPayload.STREAM_CODEC, WatchersPayload.NONE).watchers(), List.of(), "nobody watches");
		helper.succeed();
	}

	// --- Shared with the tests of real rounds ------------------------------------------------------------------------------------

	/** Encodes a payload and decodes it again; nothing may be left in the buffer. */
	static <T> T roundTrip(GameTestHelper helper, StreamCodec<ByteBuf, T> codec, T payload) {
		ByteBuf buf = Unpooled.buffer();

		try {
			codec.encode(buf, payload);
			T back = codec.decode(buf);
			helper.assertValueEqual(buf.readableBytes(), 0, "bytes left after decoding");
			return back;
		} finally {
			buf.release();
		}
	}

	/** How many bytes a replay takes on the wire: the clientbound limit of a custom payload is a megabyte. */
	static int bytes(ReplayPayload replay) {
		ByteBuf buf = Unpooled.buffer();

		try {
			ReplayPayload.STREAM_CODEC.encode(buf, replay);
			return buf.readableBytes();
		} finally {
			buf.release();
		}
	}

	static void sameReplay(GameTestHelper helper, ReplayPayload back, ReplayPayload replay) {
		helper.assertValueEqual(back.step(), replay.step(), "the step");
		helper.assertValueEqual(back.frames(), replay.frames(), "the frames");
		helper.assertValueEqual(back.sizeX(), replay.sizeX(), "the size along x");
		helper.assertValueEqual(back.sizeZ(), replay.sizeZ(), "the size along z");
		helper.assertValueEqual(back.levels().size(), replay.levels().size(), "the floors");

		for (int i = 0; i < replay.levels().size(); i++) {
			helper.assertValueEqual(back.levels().get(i).y(), replay.levels().get(i).y(), "the height of floor " + i);
			helper.assertTrue(Arrays.equals(back.levels().get(i).cells(), replay.levels().get(i).cells()), "the plan of floor " + i);
		}

		helper.assertValueEqual(back.tracks().size(), replay.tracks().size(), "the tracks");

		for (int i = 0; i < replay.tracks().size(); i++) {
			ReplayPayload.Track a = back.tracks().get(i);
			ReplayPayload.Track b = replay.tracks().get(i);
			helper.assertValueEqual(a.kind(), b.kind(), "the kind of track " + i);
			helper.assertValueEqual(a.name(), b.name(), "the name of track " + i);
			helper.assertTrue(Arrays.equals(a.frames(), Arrays.copyOf(b.frames(), replay.frames())), "the frames of track " + i);
			helper.assertTrue(Arrays.equals(a.stats(), b.stats()), "the numbers of track " + i);
		}

		helper.assertValueEqual(back.marks(), replay.marks(), "the marks");
		helper.assertValueEqual(back.moment(), replay.moment(), "the best moment");
		helper.assertValueEqual(back.self(), replay.self(), "whose replay it is");
	}

	/**
	 * The replay of a round being played, as {@code viewer} would get it: a plan with walls and floor on every floor, a
	 * track for every player who played (the viewer's marked) with frames up to now, and it fits in one payload and comes
	 * through the codec whole.
	 */
	static ReplayPayload replay(GameTestHelper helper, Round round, List<ServerPlayer> players, ServerPlayer viewer) {
		ReplayPayload replay = round.replay(viewer.getUUID());
		int expected = round.playTicks() / replay.step();
		helper.assertTrue(replay.frames() >= expected - 1 && replay.frames() <= expected + 1, "a frame a second: " + replay.frames() + " frames in "
				+ round.playTicks() + " ticks (step " + replay.step() + ")");
		helper.assertTrue(!replay.levels().isEmpty(), "at least one floor");

		for (ReplayPayload.Level level : replay.levels()) {
			int walls = 0;
			int floor = 0;

			for (int z = 0; z < replay.sizeZ(); z++) {
				for (int x = 0; x < replay.sizeX(); x++) {
					int cell = level.cell(x, z, replay.sizeX());
					walls += cell == ReplayPayload.WALL ? 1 : 0;
					floor += cell == ReplayPayload.FLOOR ? 1 : 0;
				}
			}

			helper.assertTrue(walls > 20 && floor > 20, "the plan of the floor at y " + level.y() + " has walls and floor: " + walls + " walls, " + floor
					+ " floor");
		}

		List<ReplayPayload.Track> tracks = replay.tracks().stream().filter(track -> track.kind() == ReplayPayload.PLAYER).toList();
		helper.assertValueEqual(tracks.stream().map(ReplayPayload.Track::name).sorted().toList(),
				players.stream().map(player -> player.getName().getString()).sorted().toList(), "a track for every player");
		helper.assertTrue(replay.self() >= 0 && replay.tracks().get(replay.self()).name().equals(viewer.getName().getString()),
				"the viewer's own track is marked: " + replay.self());

		for (ReplayPayload.Track track : tracks) {
			long present = Arrays.stream(track.frames()).filter(ReplayPayload::present).count();
			helper.assertTrue(present >= replay.frames() / 2, "the path of " + track.name() + " is there: " + present + " of " + replay.frames() + " frames");
			helper.assertValueEqual(track.stats().length, ReplayPayload.Track.STATS, "the numbers of " + track.name());
		}

		int bytes = bytes(replay);
		helper.assertTrue(bytes < 1024 * 1024, "the replay fits in one payload: " + bytes + " bytes");
		sameReplay(helper, roundTrip(helper, ReplayPayload.STREAM_CODEC, replay), replay);
		return replay;
	}
}
