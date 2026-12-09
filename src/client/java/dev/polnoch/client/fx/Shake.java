package dev.polnoch.client.fx;

import net.minecraft.util.Mth;

/**
 * The camera shaking at a blow or a grab (stage 9): an impulse that dies away, a quick jitter of the roll, the pitch and
 * the yaw. Nothing at all with «без тряски» ({@link FxSettings#noShake()}); weaker with a lower strength of the effects.
 */
public final class Shake {
	/** How long an impulse of 1 lasts, ticks. */
	private static final float DECAY_TICKS = 12.0F;
	/** Degrees of roll at full strength. */
	private static final float ROLL = 4.5F;
	private static final float PITCH = 2.5F;
	private static final float YAW = 1.8F;

	private static float amount;
	private static long since;
	private static float hold;

	private Shake() {
	}

	/** A blow or a grab: the camera shakes with this much (0..1, the strongest wins). */
	public static void kick(float strength, long now) {
		float left = left(now, 0.0F);

		if (strength >= left) {
			amount = strength;
			since = now;
		}
	}

	/** Held by an enemy: a light shake that lasts as long as the hold (0 to stop). */
	public static void hold(float strength) {
		hold = strength;
	}

	/** What is left of the last impulse at this moment, 0..1. */
	static float left(long now, float partialTick) {
		float age = now - since + partialTick;
		return age < 0 ? 0.0F : amount * Math.max(0.0F, 1.0F - age / (DECAY_TICKS * Math.max(0.2F, amount)));
	}

	/**
	 * The shake now, degrees: roll, pitch, yaw. Zero with «без тряски».
	 *
	 * @param time the client's ticks and the part of a tick
	 */
	public static float[] offsets(long now, float partialTick, float time) {
		if (FxSettings.noShake()) {
			return new float[] {0.0F, 0.0F, 0.0F};
		}

		float strength = (left(now, partialTick) + hold * 0.25F) * (0.3F + 0.7F * FxSettings.strength());

		if (strength <= 0.001F) {
			return new float[] {0.0F, 0.0F, 0.0F};
		}

		float roll = ROLL * strength * (Mth.sin(time * 2.9F) * 0.6F + Mth.sin(time * 5.3F + 1.3F) * 0.4F);
		float pitch = PITCH * strength * (Mth.sin(time * 3.7F + 0.4F) * 0.7F + Mth.sin(time * 6.1F) * 0.3F);
		float yaw = YAW * strength * Mth.sin(time * 4.3F + 2.1F);
		return new float[] {roll, pitch, yaw};
	}

	/** How strong the shake is now, 0..1 (the client test checks «без тряски»). */
	public static float now(long now, float partialTick) {
		return FxSettings.noShake() ? 0.0F : left(now, partialTick) + hold * 0.25F;
	}

	static void reset() {
		amount = 0.0F;
		hold = 0.0F;
	}
}
