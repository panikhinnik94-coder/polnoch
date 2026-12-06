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
 * Server → client (stage 5): what «Эхо» shows through the walls for {@code ticks} ticks — enemies (they are followed
 * by their entity), things (containers with loot, items on the floor) and traps (loud floors, snares).
 *
 * @param ticks how long the marks stay
 * @param marks the marks
 */
public record EchoPayload(int ticks, List<Mark> marks) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<EchoPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("echo"));
	public static final StreamCodec<ByteBuf, EchoPayload> STREAM_CODEC = StreamCodec.of(EchoPayload::write, EchoPayload::read);
	private static final int MAX_MARKS = 256;

	/** A mark of the echo: an enemy, a thing or a trap. */
	public static final int ENEMY = 0;
	public static final int THING = 1;
	public static final int TRAP = 2;

	/**
	 * @param kind   {@link #ENEMY}, {@link #THING} or {@link #TRAP}
	 * @param entity the entity followed (−1 for a block)
	 * @param pos    where it was
	 */
	public record Mark(int kind, int entity, BlockPos pos) {
	}

	private static void write(ByteBuf buf, EchoPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, payload.ticks);
		int count = Math.min(payload.marks.size(), MAX_MARKS);
		ByteBufCodecs.VAR_INT.encode(buf, count);

		for (int i = 0; i < count; i++) {
			Mark mark = payload.marks.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, mark.kind());
			ByteBufCodecs.VAR_INT.encode(buf, mark.entity() + 1);
			ByteBufCodecs.VAR_INT.encode(buf, mark.pos().getX());
			ByteBufCodecs.VAR_INT.encode(buf, mark.pos().getY());
			ByteBufCodecs.VAR_INT.encode(buf, mark.pos().getZ());
		}
	}

	private static EchoPayload read(ByteBuf buf) {
		int ticks = ByteBufCodecs.VAR_INT.decode(buf);
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX_MARKS);
		List<Mark> marks = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			marks.add(new Mark(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf) - 1,
					new BlockPos(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf))));
		}

		return new EchoPayload(ticks, List.copyOf(marks));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
