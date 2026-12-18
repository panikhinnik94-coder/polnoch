package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 11): «глаза» — the enemies of the round that are noticing the player, for the marks around the
 * crosshair that show from which side someone is looking and how close they are to seeing. Sent to the player alone,
 * when the list changes (awareness in steps of 5 %), at most every other tick; empty when nobody is.
 *
 * @param watchers the enemies, the most aware first
 */
public record WatchersPayload(List<Watcher> watchers) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<WatchersPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("watchers"));
	public static final WatchersPayload NONE = new WatchersPayload(List.of());
	public static final int MAX = 8;
	/** It is aware of the player (awareness rises or fades). */
	public static final int AWARE = 0;
	/** It sees the player now. */
	public static final int SEES = 1;
	/**
	 * It hunts the player and knows where they are: sees them, holds them, goes to the very spot they are hidden in
	 * (v0.6.2: only then — {@code EnemyBrain#knowsWhere}).
	 */
	public static final int HUNTS = 2;
	/**
	 * v0.6.2 (Issue #22): it hunts the player but has lost them — goes to where they were, checks the hiding spots around;
	 * the mark around the crosshair is hollow then, not red: they are not seen.
	 */
	public static final int SEARCHES = 3;

	public static final StreamCodec<ByteBuf, WatchersPayload> STREAM_CODEC = StreamCodec.of(WatchersPayload::write, WatchersPayload::read);

	/**
	 * An enemy noticing the player.
	 *
	 * @param entity    its entity id (the client finds where it is)
	 * @param awareness how aware it is of the player, percent (100: spotted)
	 * @param state     {@link #AWARE}, {@link #SEES}, {@link #HUNTS} or {@link #SEARCHES}
	 */
	public record Watcher(int entity, int awareness, int state) {
	}

	private static void write(ByteBuf buf, WatchersPayload payload) {
		int count = Math.min(MAX, payload.watchers.size());
		ByteBufCodecs.VAR_INT.encode(buf, count);

		for (int i = 0; i < count; i++) {
			Watcher watcher = payload.watchers.get(i);
			ByteBufCodecs.VAR_INT.encode(buf, watcher.entity());
			ByteBufCodecs.VAR_INT.encode(buf, watcher.awareness());
			ByteBufCodecs.VAR_INT.encode(buf, watcher.state());
		}
	}

	private static WatchersPayload read(ByteBuf buf) {
		int count = Math.min(MAX, ByteBufCodecs.VAR_INT.decode(buf));
		List<Watcher> watchers = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			watchers.add(new Watcher(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));
		}

		return new WatchersPayload(List.copyOf(watchers));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
