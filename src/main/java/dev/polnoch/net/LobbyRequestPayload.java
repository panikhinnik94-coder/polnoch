package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server (stage 6): what a player does in the lobby of trials. The server answers every request with a
 * {@link LobbyStatePayload}.
 *
 * @param action   what to do
 * @param argument the trial to make a room for ({@link Action#CREATE}), the round to enter ({@link Action#JOIN}) or the
 *                 difficulty ({@link Action#DIFFICULTY}); ""
 *                 otherwise
 */
public record LobbyRequestPayload(Action action, String argument) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LobbyRequestPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("lobby_request"));
	public static final StreamCodec<ByteBuf, LobbyRequestPayload> STREAM_CODEC = StreamCodec.of(LobbyRequestPayload::write, LobbyRequestPayload::read);

	public enum Action {
		/** Show the lobby screen (the key). */
		OPEN,
		/** Send the state again: the open screen asks about once a second. */
		REFRESH,
		/** Make a room for a trial and become its host. */
		CREATE,
		/** Enter a room that gathers players. */
		JOIN,
		/** Press or release «Готов». */
		READY,
		/** The host starts the round. */
		START,
		/** Leave the room. */
		LEAVE,
		/** Stage 7: the host sets the room's difficulty (the argument), or the next one (an empty argument). */
		DIFFICULTY;

		public static Action byOrdinal(int ordinal) {
			Action[] values = values();
			return values[Math.floorMod(ordinal, values.length)];
		}
	}

	public LobbyRequestPayload(Action action) {
		this(action, "");
	}

	private static void write(ByteBuf buf, LobbyRequestPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, payload.action.ordinal());
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.argument);
	}

	private static LobbyRequestPayload read(ByteBuf buf) {
		return new LobbyRequestPayload(Action.byOrdinal(ByteBufCodecs.VAR_INT.decode(buf)), ByteBufCodecs.STRING_UTF8.decode(buf));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
