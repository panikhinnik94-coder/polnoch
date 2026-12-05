package dev.polnoch.body;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * The stamina bar as its owner sees it. Attachment {@code polnoch:stamina}, synced only to the player it belongs to;
 * not saved.
 *
 * @param percent   0–100
 * @param exhausted the bar ran empty: no sprinting until it refills to {@code stamina.sprint_again_percent}
 */
public record StaminaState(int percent, boolean exhausted) {
	public static final StaminaState FULL = new StaminaState(100, false);

	public static final StreamCodec<ByteBuf, StaminaState> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, StaminaState::percent,
			ByteBufCodecs.BOOL, StaminaState::exhausted,
			StaminaState::new
	);
}
