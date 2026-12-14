package dev.polnoch.client.sound;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

import dev.polnoch.Polnoch;

/**
 * The effects of the sound engine the acoustics use (stage 10): OpenAL's EFX — a low-pass filter on a sound's direct
 * way (what a wall or a closed door does to it) and one reverberation every sound of the pavilion is sent to (the room
 * the listener stands in). Everything here runs on the game's sound thread (inside {@code ChannelHandle.execute}): the
 * objects belong to the engine's OpenAL context and are made again when the game makes a new one (another output
 * device, a reload).
 *
 * <p>The engine checks OpenAL's error flag after its own calls and logs what it finds, so every call here ends by
 * reading the flag: an error of ours never shows up as an error of the game. After a few errors the effects switch
 * themselves off (a driver without EFX) until the engine makes a new context: the sound plays on without them. A source
 * the engine has already let go of is skipped, not counted (stage 11: a reload of the resources — another language —
 * restarts the engine while sounds are still being set up).
 */
final class Efx {
	/** Errors after which the effects give up. */
	private static final int MAX_ERRORS = 8;

	private static long context;
	private static boolean ready;
	private static int directFilter;
	private static int sendFilter;
	private static int slot;
	private static int effect;
	private static Reverb applied;
	private static int errors;
	private static volatile String status = "idle";
	private static volatile int filtered;

	private Efx() {
	}

	/** {@code ready}, {@code no efx}, {@code failed} or {@code idle} (nothing has asked for the effects yet). */
	static String status() {
		return status;
	}

	/** How many times a sound got its filter and its reverberation. */
	static int filtered() {
		return filtered;
	}

	/**
	 * A reverberation: the numbers of OpenAL's standard reverb.
	 *
	 * @param name            what the maps call it: {@code small}, {@code room}, {@code large}, {@code hall},
	 *                        {@code corridor}, {@code stairwell}
	 * @param decay           seconds the tail takes to die
	 * @param density         how thick the tail is, 0–1 (low: the flutter of two bare walls)
	 * @param diffusion       how smeared its echoes are, 0–1
	 * @param gainHf          how bright it is, 0–1
	 * @param hfRatio         how much faster (below 1) the highs die than the rest
	 * @param reflections     the level of the first reflections
	 * @param reflectionDelay seconds until they come (the size of the room)
	 * @param late            the level of the tail
	 * @param lateDelay       seconds from the first reflections to the tail
	 * @param send            how much of a sound goes into it, 0–1
	 */
	record Reverb(String name, float decay, float density, float diffusion, float gainHf, float hfRatio, float reflections, float reflectionDelay,
			float late, float lateDelay, float send) {
		static final Reverb SMALL = new Reverb("small", 0.5F, 0.6F, 0.8F, 0.75F, 0.6F, 0.25F, 0.004F, 0.9F, 0.008F, 0.4F);
		static final Reverb ROOM = new Reverb("room", 0.8F, 0.8F, 0.9F, 0.6F, 0.6F, 0.15F, 0.007F, 1.0F, 0.012F, 0.45F);
		static final Reverb LARGE = new Reverb("large", 1.4F, 1.0F, 1.0F, 0.55F, 0.7F, 0.1F, 0.012F, 1.2F, 0.02F, 0.55F);
		static final Reverb HALL = new Reverb("hall", 2.4F, 1.0F, 1.0F, 0.5F, 0.7F, 0.06F, 0.02F, 1.4F, 0.03F, 0.6F);
		static final Reverb CORRIDOR = new Reverb("corridor", 1.6F, 0.5F, 0.6F, 0.7F, 0.8F, 0.2F, 0.01F, 1.1F, 0.025F, 0.6F);
		static final Reverb STAIRWELL = new Reverb("stairwell", 2.8F, 0.7F, 0.7F, 0.6F, 0.6F, 0.18F, 0.015F, 1.5F, 0.035F, 0.7F);

		static Reverb byName(String name) {
			return switch (name) {
				case "small" -> SMALL;
				case "large" -> LARGE;
				case "hall" -> HALL;
				case "corridor" -> CORRIDOR;
				case "stairwell" -> STAIRWELL;
				default -> ROOM;
			};
		}
	}

	/**
	 * Gives a playing source its filter and its share of the room's reverberation. On the sound thread.
	 *
	 * @param source   the OpenAL source
	 * @param gain     the level of its direct way, 0–1
	 * @param gainHf   how much of its highs gets through, 0–1 (1 — an open way)
	 * @param send     how much of it goes into the reverberation, 0–1 (0 — none)
	 * @param sendHf   the highs of what goes into the reverberation, 0–1
	 * @param reverb   the room the listener stands in
	 */
	static void apply(int source, float gain, float gainHf, float send, float sendHf, Reverb reverb) {
		// A source the engine has let go of (a reload of the resources restarts it, a sound stops) is no fault of the
		// effects: its errors would switch them off for the session.
		if (!ensure() || !AL10.alIsSource(source)) {
			return;
		}

		reverb(reverb);
		EXTEfx.alFilterf(directFilter, EXTEfx.AL_LOWPASS_GAIN, clamp(gain));
		EXTEfx.alFilterf(directFilter, EXTEfx.AL_LOWPASS_GAINHF, clamp(gainHf));
		AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, directFilter);

		if (send > 0.0F) {
			EXTEfx.alFilterf(sendFilter, EXTEfx.AL_LOWPASS_GAIN, clamp(send));
			EXTEfx.alFilterf(sendFilter, EXTEfx.AL_LOWPASS_GAINHF, clamp(sendHf));
			AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, sendFilter);
		} else {
			AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
		}

		if (!failed("a source's filter")) {
			filtered++;
		}
	}

	/** Takes the filter and the reverberation off a source (the acoustics were switched off). On the sound thread. */
	static void clear(int source) {
		if (!ready || ALC10.alcGetCurrentContext() != context) {
			return;
		}

		AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, EXTEfx.AL_FILTER_NULL);
		AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, EXTEfx.AL_EFFECTSLOT_NULL, 0, EXTEfx.AL_FILTER_NULL);
		failed("clearing a source");
	}

	/** The reverberation becomes that of another room. */
	private static void reverb(Reverb reverb) {
		if (reverb == applied) {
			return;
		}

		applied = reverb;
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DENSITY, reverb.density());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DIFFUSION, reverb.diffusion());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAIN, 0.32F);
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_GAINHF, reverb.gainHf());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_TIME, reverb.decay());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_DECAY_HFRATIO, reverb.hfRatio());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_REFLECTIONS_GAIN, reverb.reflections());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_REFLECTIONS_DELAY, reverb.reflectionDelay());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_LATE_REVERB_GAIN, reverb.late());
		EXTEfx.alEffectf(effect, EXTEfx.AL_REVERB_LATE_REVERB_DELAY, reverb.lateDelay());
		EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, effect);
		failed("the reverberation '" + reverb.name() + "'");
	}

	/** Makes the filters, the effect and its slot in the engine's context (again, when the context is a new one). */
	private static boolean ensure() {
		long current = ALC10.alcGetCurrentContext();

		if (current == 0L) {
			return false;
		}

		if (current == context) {
			return ready;
		}

		// A new context: whatever was made in the old one died with it, its errors too (a reload of the resources, another
		// output device).
		context = current;
		ready = false;
		applied = null;
		errors = 0;

		if (errors >= MAX_ERRORS) {
			return false;
		}

		long device = ALC10.alcGetContextsDevice(current);

		if (device == 0L || !ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")) {
			status = "no efx";
			Polnoch.LOGGER.info("The sound device has no EFX: the acoustics go without filters and reverberation");
			return false;
		}

		drain();
		directFilter = EXTEfx.alGenFilters();
		EXTEfx.alFilteri(directFilter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
		sendFilter = EXTEfx.alGenFilters();
		EXTEfx.alFilteri(sendFilter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
		effect = EXTEfx.alGenEffects();
		EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
		slot = EXTEfx.alGenAuxiliaryEffectSlots();

		if (failed("setting up")) {
			return false;
		}

		ready = true;
		status = "ready";
		Polnoch.LOGGER.info("Polnoch acoustics ready: a low-pass filter and a reverberation (OpenAL EFX)");
		return true;
	}

	/** Reads OpenAL's error flag; an error counts, and after {@value #MAX_ERRORS} of them the effects switch off. */
	private static boolean failed(String what) {
		int error = AL10.alGetError();

		if (error == AL10.AL_NO_ERROR) {
			return false;
		}

		drain();
		errors++;

		if (errors >= MAX_ERRORS) {
			ready = false;
			status = "failed";
			Polnoch.LOGGER.warn("The acoustics' effects are switched off: OpenAL refused {} (0x{}), {} times in all", what, Integer.toHexString(error),
					errors);
		}

		return true;
	}

	/** Empties OpenAL's error flag. */
	private static void drain() {
		for (int i = 0; i < 16 && AL10.alGetError() != AL10.AL_NO_ERROR; i++) {
			// Whatever was left there is not ours to report.
		}
	}

	private static float clamp(float value) {
		return Math.clamp(value, 0.0F, 1.0F);
	}
}
