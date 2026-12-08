package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 6): the lobby of trials as one player sees it. Sent in answer to every
 * {@link LobbyRequestPayload}, and to everyone in a room when the room changes.
 *
 * @param open    show the lobby screen now (the answer to the key or to {@code /polnoch lobby})
 * @param trials  trials a room can be made for
 * @param rooms   rooms that gather players
 * @param room    the room the player is in, if any
 * @param message a line for the player (empty for none): why a request was refused
 */
public record LobbyStatePayload(boolean open, List<Trial> trials, List<Room> rooms, Optional<Inside> room, Component message)
		implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LobbyStatePayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("lobby_state"));
	public static final StreamCodec<RegistryFriendlyByteBuf, LobbyStatePayload> STREAM_CODEC = StreamCodec.of(LobbyStatePayload::write,
			LobbyStatePayload::read);
	public static final LobbyStatePayload EMPTY = new LobbyStatePayload(false, List.of(), List.of(), Optional.empty(), Component.empty());
	private static final int MAX = 32;

	/**
	 * A trial to make a room for.
	 *
	 * @param id         the trial ({@code polnoch:white_wing})
	 * @param name       lang key of its name
	 * @param minPlayers the fewest players a round needs
	 * @param maxPlayers the most players a round takes
	 * @param allowed    whether this player may make a room for it
	 */
	public record Trial(String id, String name, int minPlayers, int maxPlayers, boolean allowed) {
	}

	/**
	 * A room that gathers players.
	 *
	 * @param round      the round's number
	 * @param trial      lang key of the trial's name
	 * @param host       the host's name
	 * @param players    players in the room
	 * @param maxPlayers the most it takes
	 */
	public record Room(int round, String trial, String host, int players, int maxPlayers) {
	}

	/**
	 * The room the player is in.
	 *
	 * @param round      the round's number
	 * @param trial      lang key of the trial's name
	 * @param briefing   lang keys of the briefing lines
	 * @param state      {@code RoundState} ordinal (the screen closes itself when the round leaves the wait)
	 * @param host       whether this player is the host and may start the round
	 * @param minPlayers the fewest players the round needs
	 * @param maxPlayers the most it takes
	 * @param members    who is in the room
	 * @param difficulty lang key of the round's difficulty (stage 7: the host chooses it)
	 */
	public record Inside(int round, String trial, List<String> briefing, int state, boolean host, int minPlayers, int maxPlayers, List<Member> members,
			String difficulty) {
	}

	/**
	 * A player of a room.
	 *
	 * @param name   the player's name
	 * @param host   the host of the room
	 * @param ready  pressed «Готов»
	 * @param module lang key of the module they take ("" for none)
	 * @param level  its level, 0–3
	 * @param self   this is the receiving player
	 */
	public record Member(String name, boolean host, boolean ready, String module, int level, boolean self) {
	}

	private static void write(RegistryFriendlyByteBuf buf, LobbyStatePayload payload) {
		ByteBufCodecs.BOOL.encode(buf, payload.open);
		int trials = Math.min(MAX, payload.trials.size());
		ByteBufCodecs.VAR_INT.encode(buf, trials);

		for (int i = 0; i < trials; i++) {
			Trial trial = payload.trials.get(i);
			ByteBufCodecs.STRING_UTF8.encode(buf, trial.id());
			ByteBufCodecs.STRING_UTF8.encode(buf, trial.name());
			ByteBufCodecs.VAR_INT.encode(buf, trial.minPlayers());
			ByteBufCodecs.VAR_INT.encode(buf, trial.maxPlayers());
			ByteBufCodecs.BOOL.encode(buf, trial.allowed());
		}

		int rooms = Math.min(MAX, payload.rooms.size());
		ByteBufCodecs.VAR_INT.encode(buf, rooms);

		for (int i = 0; i < rooms; i++) {
			Room room = payload.rooms.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, room.round());
			ByteBufCodecs.STRING_UTF8.encode(buf, room.trial());
			ByteBufCodecs.STRING_UTF8.encode(buf, room.host());
			ByteBufCodecs.VAR_INT.encode(buf, room.players());
			ByteBufCodecs.VAR_INT.encode(buf, room.maxPlayers());
		}

		ByteBufCodecs.BOOL.encode(buf, payload.room.isPresent());

		if (payload.room.isPresent()) {
			Inside room = payload.room.get();
			ByteBufCodecs.VAR_INT.encode(buf, room.round());
			ByteBufCodecs.STRING_UTF8.encode(buf, room.trial());
			int lines = Math.min(MAX, room.briefing().size());
			ByteBufCodecs.VAR_INT.encode(buf, lines);

			for (int i = 0; i < lines; i++) {
				ByteBufCodecs.STRING_UTF8.encode(buf, room.briefing().get(i));
			}

			ByteBufCodecs.VAR_INT.encode(buf, room.state());
			ByteBufCodecs.BOOL.encode(buf, room.host());
			ByteBufCodecs.VAR_INT.encode(buf, room.minPlayers());
			ByteBufCodecs.VAR_INT.encode(buf, room.maxPlayers());
			int members = Math.min(MAX, room.members().size());
			ByteBufCodecs.VAR_INT.encode(buf, members);

			for (int i = 0; i < members; i++) {
				Member member = room.members().get(i);
				ByteBufCodecs.STRING_UTF8.encode(buf, member.name());
				ByteBufCodecs.BOOL.encode(buf, member.host());
				ByteBufCodecs.BOOL.encode(buf, member.ready());
				ByteBufCodecs.STRING_UTF8.encode(buf, member.module());
				ByteBufCodecs.VAR_INT.encode(buf, member.level());
				ByteBufCodecs.BOOL.encode(buf, member.self());
			}

			ByteBufCodecs.STRING_UTF8.encode(buf, room.difficulty());
		}

		ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, payload.message);
	}

	private static LobbyStatePayload read(RegistryFriendlyByteBuf buf) {
		boolean open = ByteBufCodecs.BOOL.decode(buf);
		int trialCount = Math.min(MAX, ByteBufCodecs.VAR_INT.decode(buf));
		List<Trial> trials = new ArrayList<>(trialCount);

		for (int i = 0; i < trialCount; i++) {
			trials.add(new Trial(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf)));
		}

		int roomCount = Math.min(MAX, ByteBufCodecs.VAR_INT.decode(buf));
		List<Room> rooms = new ArrayList<>(roomCount);

		for (int i = 0; i < roomCount; i++) {
			rooms.add(new Room(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf),
					ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));
		}

		Optional<Inside> room = Optional.empty();

		if (ByteBufCodecs.BOOL.decode(buf)) {
			int round = ByteBufCodecs.VAR_INT.decode(buf);
			String trial = ByteBufCodecs.STRING_UTF8.decode(buf);
			int lineCount = Math.min(MAX, ByteBufCodecs.VAR_INT.decode(buf));
			List<String> briefing = new ArrayList<>(lineCount);

			for (int i = 0; i < lineCount; i++) {
				briefing.add(ByteBufCodecs.STRING_UTF8.decode(buf));
			}

			int state = ByteBufCodecs.VAR_INT.decode(buf);
			boolean host = ByteBufCodecs.BOOL.decode(buf);
			int minPlayers = ByteBufCodecs.VAR_INT.decode(buf);
			int maxPlayers = ByteBufCodecs.VAR_INT.decode(buf);
			int memberCount = Math.min(MAX, ByteBufCodecs.VAR_INT.decode(buf));
			List<Member> members = new ArrayList<>(memberCount);

			for (int i = 0; i < memberCount; i++) {
				members.add(new Member(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.BOOL.decode(buf),
						ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf)));
			}

			String difficulty = ByteBufCodecs.STRING_UTF8.decode(buf);
			room = Optional.of(new Inside(round, trial, List.copyOf(briefing), state, host, minPlayers, maxPlayers, List.copyOf(members), difficulty));
		}

		Component message = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
		return new LobbyStatePayload(open, List.copyOf(trials), List.copyOf(rooms), room, message);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
