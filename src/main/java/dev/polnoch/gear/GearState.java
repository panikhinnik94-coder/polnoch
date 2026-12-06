package dev.polnoch.gear;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What a player's own client knows about their gear (stage 5): the night vision device and its battery, the module and
 * its cooldown, how many consumable slots they have, whether they are clouded. Attachment {@code polnoch:gear}, synced
 * only to the owner; not saved.
 *
 * @param nightVision  the device is on
 * @param battery      battery left, percent
 * @param flicker      the battery is low: the image flickers
 * @param module       id of the module ({@code polnoch:spark}), empty without one
 * @param level        its level, 0 (base) to 3
 * @param cooldown     ticks until the next charge comes back (0 when every charge is there), in steps of {@link #STEP}
 * @param cooldownTotal ticks a charge takes to come back
 * @param charges      charges ready
 * @param maxCharges   charges the module has
 * @param slots        consumable slots of the round inventory
 * @param clouded      ticks of clouding left, in steps of {@link #STEP}
 */
public record GearState(boolean nightVision, int battery, boolean flicker, String module, int level, int cooldown, int cooldownTotal, int charges,
		int maxCharges, int slots, int clouded) {
	public static final GearState NONE = new GearState(false, 100, false, "", 0, 0, 1, 0, 0, 3, 0);
	/** Timers are sent rounded up to this many ticks, so the attachment changes at most twice a second. */
	public static final int STEP = 10;

	public static final StreamCodec<ByteBuf, GearState> STREAM_CODEC = StreamCodec.of(GearState::write, GearState::read);

	public boolean hasModule() {
		return !this.module.isEmpty();
	}

	private static void write(ByteBuf buf, GearState state) {
		ByteBufCodecs.BOOL.encode(buf, state.nightVision);
		ByteBufCodecs.VAR_INT.encode(buf, state.battery);
		ByteBufCodecs.BOOL.encode(buf, state.flicker);
		ByteBufCodecs.STRING_UTF8.encode(buf, state.module);
		ByteBufCodecs.VAR_INT.encode(buf, state.level);
		ByteBufCodecs.VAR_INT.encode(buf, state.cooldown);
		ByteBufCodecs.VAR_INT.encode(buf, state.cooldownTotal);
		ByteBufCodecs.VAR_INT.encode(buf, state.charges);
		ByteBufCodecs.VAR_INT.encode(buf, state.maxCharges);
		ByteBufCodecs.VAR_INT.encode(buf, state.slots);
		ByteBufCodecs.VAR_INT.encode(buf, state.clouded);
	}

	private static GearState read(ByteBuf buf) {
		return new GearState(ByteBufCodecs.BOOL.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.BOOL.decode(buf),
				ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
				ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf),
				ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf));
	}
}
