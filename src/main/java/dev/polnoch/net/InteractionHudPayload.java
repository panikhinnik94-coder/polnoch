package dev.polnoch.net;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client: what the player aims at and what they are doing with it. Drives the hint under the crosshair and
 * the progress ring. Sent when it changes: a new target or hint, a hold started, ended or was interrupted. The client
 * moves the ring on by itself from {@code elapsed} at the moment of arrival.
 *
 * @param hint       the hint for the target under the crosshair (empty: nothing usable)
 * @param label      what the running hold does (empty: no hold)
 * @param elapsed    ticks of the hold done when sent
 * @param duration   ticks the hold takes (0: no hold)
 * @param tapTicks   a release within this many ticks is a short click: the ring is shown after them
 * @param targetKind {@link #NONE}, {@link #BLOCK} or {@link #ENTITY}: what the hint is about
 * @param block      the block of the hint (for {@link #BLOCK})
 * @param entity     the entity id of the hint (for {@link #ENTITY})
 * @param message    a short notice under the crosshair (an interrupted hold), empty for none
 */
public record InteractionHudPayload(Component hint, Component label, int elapsed, int duration, int tapTicks, int targetKind, BlockPos block,
		int entity, Component message) implements CustomPacketPayload {
	public static final int NONE = 0;
	public static final int BLOCK = 1;
	public static final int ENTITY = 2;

	public static final CustomPacketPayload.Type<InteractionHudPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("interaction"));
	public static final InteractionHudPayload EMPTY = new InteractionHudPayload(Component.empty(), Component.empty(), 0, 0, 0, NONE, BlockPos.ZERO, -1,
			Component.empty());

	public static final StreamCodec<RegistryFriendlyByteBuf, InteractionHudPayload> STREAM_CODEC = StreamCodec.of(InteractionHudPayload::write,
			InteractionHudPayload::read);

	private static void write(RegistryFriendlyByteBuf buf, InteractionHudPayload payload) {
		ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, payload.hint);
		ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, payload.label);
		ByteBufCodecs.VAR_INT.encode(buf, payload.elapsed);
		ByteBufCodecs.VAR_INT.encode(buf, payload.duration);
		ByteBufCodecs.VAR_INT.encode(buf, payload.tapTicks);
		ByteBufCodecs.VAR_INT.encode(buf, payload.targetKind);
		BlockPos.STREAM_CODEC.encode(buf, payload.block);
		ByteBufCodecs.VAR_INT.encode(buf, payload.entity);
		ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, payload.message);
	}

	private static InteractionHudPayload read(RegistryFriendlyByteBuf buf) {
		Component hint = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
		Component label = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
		int elapsed = ByteBufCodecs.VAR_INT.decode(buf);
		int duration = ByteBufCodecs.VAR_INT.decode(buf);
		int tapTicks = ByteBufCodecs.VAR_INT.decode(buf);
		int targetKind = ByteBufCodecs.VAR_INT.decode(buf);
		BlockPos block = BlockPos.STREAM_CODEC.decode(buf);
		int entity = ByteBufCodecs.VAR_INT.decode(buf);
		Component message = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
		return new InteractionHudPayload(hint, label, elapsed, duration, tapTicks, targetKind, block, entity, message);
	}

	public boolean holding() {
		return this.duration > 0;
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
