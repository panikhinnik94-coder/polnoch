package dev.polnoch.net;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;
import dev.polnoch.gear.Loadout;

/** Client → server (stage 5): the loadout the player chose on the loadout screen; the server checks it and keeps it. */
public record LoadoutPayload(Loadout loadout) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LoadoutPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("loadout"));
	public static final StreamCodec<ByteBuf, LoadoutPayload> STREAM_CODEC = Loadout.STREAM_CODEC.map(LoadoutPayload::new, LoadoutPayload::loadout);

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
