package dev.polnoch.net;

import java.util.Locale;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Client → server (stage 5): a gear key was pressed — the night vision device, the module or the drop key; out of play
 * (stage 7) the same keys switch the cameras. The server decides.
 */
public record GearKeyPayload(Key key) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<GearKeyPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("gear_key"));
	public static final StreamCodec<ByteBuf, GearKeyPayload> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT.map(ordinal -> Key.values()[Math.floorMod(ordinal, Key.values().length)], Key::ordinal), GearKeyPayload::key,
			GearKeyPayload::new
	);

	/** Which key. */
	public enum Key {
		/** «ПНВ»: the night vision device on or off. */
		NIGHT_VISION,
		/** «Модуль»: use the module. */
		MODULE,
		/** The drop key: throw away one of the consumable in the hand (the first playtest of v0.1.0). */
		DROP,
		/** Stage 7: a player who dropped out watches the next camera (the module key, out of play). */
		CAMERA_NEXT,
		/** Stage 7: ...or the camera before (the night vision key, out of play). */
		CAMERA_PREVIOUS;

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
