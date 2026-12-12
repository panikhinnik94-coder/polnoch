package dev.polnoch.client.sound;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALC11;

import net.minecraft.client.Minecraft;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.net.MicLevelPayload;

/**
 * «Микрофон как источник шума» (stage 10): the client listens to the player's microphone and tells the server how
 * loud they speak — the enemies of the round hear a voice ({@link MicLevelPayload}, {@code Senses.voice}). No voice mod
 * is needed and none is disturbed: the microphone is only measured, so it works while the player talks in any voice
 * chat, and with the game opened to friends by a link. Only a loudness number leaves the computer, a few times a
 * second, and only in a round; the sound itself is never kept or sent.
 *
 * <p>Off until the player turns it on ({@link SoundSettings#microphone}); then the microphone is open while a round is
 * on or the sound settings are on the screen (their meter), and closed otherwise. The loudness is measured on a scale
 * of 0–1 (−60 to −10 dB of full scale); what is quieter than the player's threshold is silence, what is louder goes to
 * the server as 0–1 over the threshold. The calibration listens to the room for three seconds and puts the threshold
 * just over it. A microphone that cannot be opened is reported once and left alone.
 */
public final class MicInput {
	/** Samples a second the microphone is read at. */
	private static final int RATE = 16000;
	/** The loudness goes to the server this often, ticks (the server takes one voice noise in as many). */
	private static final int SEND_EVERY = 6;
	/** The scale of the meter: decibels of full scale at 0 and at 1. */
	private static final float FLOOR_DB = -60.0F;
	private static final float TOP_DB = -10.0F;
	/** The meter falls this much a tick after a sound (it rises at once). */
	private static final float RELEASE = 0.05F;
	/** How long the calibration listens, ticks, and how far over the room it puts the threshold. */
	private static final int CALIBRATION_TICKS = 60;
	private static final float CALIBRATION_MARGIN = 0.08F;

	private static final short[] SAMPLES = new short[RATE / 4];
	private static long device;
	private static boolean failed;
	private static boolean monitored;
	private static float level;
	private static float fed = -1.0F;
	private static int fedTicks;
	private static int calibration;
	private static float calibrationPeak;
	private static long ticks;
	private static float sent;
	private static long sentAt = -1000;
	private static int payloads;

	private MicInput() {
	}

	// --- What the settings, the overlay and tests may ask ------------------------------------------------

	/** The meter now, 0–1. */
	public static float level() {
		return level;
	}

	/** {@code off}, {@code idle} (on, but nothing needs it now), {@code listening}, {@code unavailable} or {@code test}. */
	public static String status() {
		if (fedTicks > 0) {
			return "test";
		}

		if (!SoundSettings.microphone()) {
			return "off";
		}

		return failed ? "unavailable" : device != 0L ? "listening" : "idle";
	}

	/** Whether the enemies are being told of the player's voice right now. */
	public static boolean heard() {
		return ticks - sentAt <= SEND_EVERY + 2;
	}

	/** The loudness last sent to the server, 0–1. */
	public static float sent() {
		return sent;
	}

	/** Loudness messages sent so far. */
	public static int payloads() {
		return payloads;
	}

	/** Whether the calibration is listening now. */
	public static boolean calibrating() {
		return calibration > 0;
	}

	/** The sound settings are on the screen (or have left it): their meter needs the microphone. */
	public static void monitor(boolean on) {
		monitored = on;
	}

	/** Listens to the room for three seconds and puts the threshold just over what it hears. */
	public static void calibrate() {
		calibration = CALIBRATION_TICKS;
		calibrationPeak = 0.0F;
	}

	/**
	 * The client test: for {@code forTicks} ticks the microphone reads {@code value} (0–1 on the meter) instead of the
	 * device, which is not opened meanwhile. The setting still has to be on for anything to be sent.
	 */
	public static void feed(float value, int forTicks) {
		fed = Math.clamp(value, 0.0F, 1.0F);
		fedTicks = Math.max(0, forTicks);
	}

	/** How loud a reading of the meter is over the threshold: 0 below it, up to 1 at the top of the scale. */
	public static float loudness(float meter, float threshold) {
		if (meter <= threshold) {
			return 0.0F;
		}

		return Math.clamp((meter - threshold) / Math.max(0.05F, 0.95F - threshold), 0.05F, 1.0F);
	}

	/** The meter's reading of a block of samples: its level on the scale of −60…−10 dB of full scale. */
	public static float meter(short[] samples, int count) {
		if (count <= 0) {
			return 0.0F;
		}

		double sum = 0.0;

		for (int i = 0; i < count; i++) {
			double sample = samples[i] / 32768.0;
			sum += sample * sample;
		}

		double db = 10.0 * Math.log10(Math.max(sum / count, 1.0E-12));
		return (float) Math.clamp((db - FLOOR_DB) / (TOP_DB - FLOOR_DB), 0.0, 1.0);
	}

	// --- Every tick -------------------------------------------------------------------------------------

	static void reset() {
		close();
		level = 0.0F;
		calibration = 0;
	}

	static void tick(Minecraft client) {
		ticks++;
		boolean on = SoundSettings.microphone();
		boolean needed = on && (monitored || client.player != null && ClientTrialState.inRound());
		float reading = 0.0F;

		if (fedTicks > 0) {
			fedTicks--;
			reading = on ? fed : 0.0F;
		} else if (needed) {
			if (device == 0L && !failed) {
				open();
			}

			reading = device != 0L ? read() : 0.0F;
		} else {
			close();

			if (!on) {
				failed = false;
			}
		}

		level = reading >= level ? reading : Math.max(reading, level - RELEASE);

		if (calibration > 0) {
			calibrationPeak = Math.max(calibrationPeak, reading);

			if (--calibration == 0) {
				SoundSettings.setThreshold(Math.clamp(calibrationPeak + CALIBRATION_MARGIN, 0.15F, 0.9F));
			}

			return;
		}

		if (!on || ticks % SEND_EVERY != 0 || client.player == null || !ClientTrialState.inRound()) {
			return;
		}

		float loudness = loudness(level, SoundSettings.threshold());

		if (loudness > 0.0F && ClientPlayNetworking.canSend(MicLevelPayload.TYPE)) {
			ClientPlayNetworking.send(new MicLevelPayload(loudness));
			sent = loudness;
			sentAt = ticks;
			payloads++;
		}
	}

	// --- The device -------------------------------------------------------------------------------------

	private static void open() {
		try {
			long opened = ALC11.alcCaptureOpenDevice((CharSequence) null, RATE, AL10.AL_FORMAT_MONO16, RATE);

			if (opened == 0L) {
				failed = true;
				Polnoch.LOGGER.warn("The microphone could not be opened: the voice makes no noise (the sound settings say so)");
				return;
			}

			ALC11.alcCaptureStart(opened);
			device = opened;
			Polnoch.LOGGER.info("The microphone is listened to: only its loudness is used");
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			Polnoch.LOGGER.warn("The microphone could not be opened ({}): the voice makes no noise", e.toString());
		}
	}

	private static float read() {
		try {
			int available = ALC10.alcGetInteger(device, ALC11.ALC_CAPTURE_SAMPLES);

			if (available <= 0) {
				// Nothing new in this tick: the meter holds what it had.
				return level;
			}

			float reading = 0.0F;

			// Everything that has come in is read, block by block; the loudest block is the reading.
			while (available > 0) {
				int count = Math.min(available, SAMPLES.length);
				ALC11.alcCaptureSamples(device, SAMPLES, count);
				reading = Math.max(reading, meter(SAMPLES, count));
				available -= count;
			}

			return reading;
		} catch (RuntimeException | LinkageError e) {
			Polnoch.LOGGER.warn("The microphone stopped answering ({}): it is left alone", e.toString());
			close();
			failed = true;
			return 0.0F;
		}
	}

	private static void close() {
		if (device == 0L) {
			return;
		}

		long closing = device;
		device = 0L;

		try {
			ALC11.alcCaptureStop(closing);
			ALC11.alcCaptureCloseDevice(closing);
		} catch (RuntimeException | LinkageError e) {
			Polnoch.LOGGER.warn("The microphone did not close cleanly ({})", e.toString());
		}
	}
}
