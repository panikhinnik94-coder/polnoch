package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (v0.5.1, the playtest of v0.5.0: the things the tasks want did not stand out of the clutter): where the
 * things the current tasks want are — the items lying at their slots and the objects to use — for the soft glow the
 * client draws round them near the player and through the night vision device. Sent when a player comes into the
 * pavilion and whenever the marks change; an empty list clears them.
 *
 * @param strength how strong the glow is at this difficulty, 0–1 ({@code objective_glow} of the difficulty: weaker on
 *                 «высокая»); the player's own setting multiplies it
 * @param marks    the marks, at most {@value #MAX}
 */
public record ObjectiveMarksPayload(float strength, List<Mark> marks) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<ObjectiveMarksPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("objective_marks"));
	public static final StreamCodec<ByteBuf, ObjectiveMarksPayload> STREAM_CODEC = StreamCodec.of(ObjectiveMarksPayload::write, ObjectiveMarksPayload::read);
	public static final ObjectiveMarksPayload NONE = new ObjectiveMarksPayload(0.0F, List.of());
	public static final int MAX = 64;

	/** An item a task wants, lying where it is picked up. */
	public static final int ITEM = 0;
	/** An object a task wants used: a fuse box, the analyzer, the winch, a button of a code lock. */
	public static final int OBJECT = 1;

	/**
	 * One mark.
	 *
	 * @param pos  the block
	 * @param kind {@link #ITEM} or {@link #OBJECT}
	 */
	public record Mark(BlockPos pos, int kind) {
	}

	private static void write(ByteBuf buf, ObjectiveMarksPayload payload) {
		ByteBufCodecs.FLOAT.encode(buf, payload.strength);
		int count = Math.min(payload.marks.size(), MAX);
		ByteBufCodecs.VAR_INT.encode(buf, count);

		for (int i = 0; i < count; i++) {
			Mark mark = payload.marks.get(i);
			ByteBufCodecs.VAR_LONG.encode(buf, mark.pos().asLong());
			ByteBufCodecs.VAR_INT.encode(buf, mark.kind());
		}
	}

	private static ObjectiveMarksPayload read(ByteBuf buf) {
		float strength = ByteBufCodecs.FLOAT.decode(buf);
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<Mark> marks = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			marks.add(new Mark(BlockPos.of(ByteBufCodecs.VAR_LONG.decode(buf)), ByteBufCodecs.VAR_INT.decode(buf)));
		}

		return new ObjectiveMarksPayload(strength, List.copyOf(marks));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
