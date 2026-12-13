package dev.polnoch.client.sound;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundSource;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.net.MoodPayload;
import dev.polnoch.registry.PolnochSounds;
import dev.polnoch.sound.Mood;
import dev.polnoch.sound.SoundCue;
import dev.polnoch.trial.instance.InstancePool;

/**
 * «Музыкальный режиссёр» (stage 10): the music of a round follows what the round says the player's situation is
 * ({@link MoodPayload}, {@link Mood}). Six layers, each a loop of its own, played since 0.4.4 by a real chamber
 * orchestra without a tune (recordings in the public domain, {@code tools/sound_music.py}); the director fades them
 * into one another:
 *
 * <ul>
 * <li>{@link Layer#CALM} — nobody knows about the player: one double bass holding its lowest note, air;</li>
 * <li>{@link Layer#TENSION} — an enemy is near or has noticed something: violins and violas trembling a semitone apart,
 *     no pulse; it creeps in under the calm as the tension grows and takes over when the round says «tension»;</li>
 * <li>{@link Layer#SEARCH} — they are looked for: a bass string struck with the bow now and then, never when expected;</li>
 * <li>{@link Layer#CHASE} — an enemy runs at them: the bass drum, the low strings and the brass, at once;</li>
 * <li>{@link Layer#HIDING} — in a hiding spot while nobody hunts them: almost nothing, so that the steps outside and
 *     the player's own breath are what is heard;</li>
 * <li>{@link Layer#DOWNED} — unconscious: everything far away.</li>
 * </ul>
 * The moments between the moods are the accents ({@link SoundCue}): the round sends them and the director plays them
 * over the layers. When a line comes on the air the music steps back for a moment. The layers and the accents are as loud as the
 * player's own «music» setting says ({@link SoundSettings}), not the game's «Music» slider — the game's own music is
 * silent in a pavilion. Outside a round, in its finale and after it the layers fall silent.
 */
public final class MusicDirector {
	/** How loud the music is under the announcer's voice. */
	private static final float DUCKED = 0.55F;
	/** An accent is never quieter than this share of its loudness, whatever the music setting: it is news of the game. */
	private static final float CUE_FLOOR = 0.35F;

	private static final Map<Layer, Loop> LOOPS = new EnumMap<>(Layer.class);
	private static final Map<Layer, Float> TARGETS = new EnumMap<>(Layer.class);
	private static final Map<SoundCue, Integer> CUE_COUNTS = new EnumMap<>(SoundCue.class);
	private static Mood mood = Mood.CALM;
	private static float tension;
	private static float shownTension;
	private static boolean playing;
	private static boolean inside;
	private static float duck = 1.0F;
	private static float deepestDuck = 1.0F;
	private static long ticks;
	private static SoundCue lastCue;
	private static long lastCueAt = -1000;
	private static int cues;
	private static int moodChanges;

	private MusicDirector() {
	}

	/** A layer of the music. */
	public enum Layer {
		CALM("music.calm", 0.45F, 60, 80),
		TENSION("music.tension", 0.6F, 30, 60),
		SEARCH("music.search", 0.7F, 20, 50),
		CHASE("music.chase", 0.9F, 5, 36),
		HIDING("music.hiding", 0.5F, 24, 40),
		DOWNED("music.downed", 0.7F, 14, 30);

		private final String sound;
		private final float level;
		private final int rise;
		private final int fall;

		Layer(String sound, float level, int rise, int fall) {
			this.sound = sound;
			this.level = level;
			this.rise = rise;
			this.fall = fall;
		}

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}

		/** The name of its sound event in the catalog. */
		public String soundName() {
			return this.sound;
		}

		/** How loud it is at its fullest, against the other layers. */
		public float level() {
			return this.level;
		}
	}

	// --- What the overlay and tests may ask -------------------------------------------------------------

	/** The mood the round last sent. */
	public static Mood mood() {
		return mood;
	}

	/** The tension the round last sent, 0–1. */
	public static float tension() {
		return tension;
	}

	/** Whether the round plays (false in its finale and after). */
	public static boolean playing() {
		return playing;
	}

	/** Whether the music of a round sounds now: the player is in the pavilion of a round that plays. */
	public static boolean on() {
		return inside && playing;
	}

	/** How loud a layer is now, 0–1 of its fullest. */
	public static float gain(Layer layer) {
		Loop loop = LOOPS.get(layer);
		return loop == null ? 0.0F : loop.gain();
	}

	/** What a layer goes towards, 0–1 of its fullest. */
	public static float target(Layer layer) {
		return TARGETS.getOrDefault(layer, 0.0F);
	}

	/** Whether the sound of a layer is with the engine now. */
	public static boolean sounding(Layer layer) {
		Loop loop = LOOPS.get(layer);
		return loop != null && loop.playing();
	}

	/** The loudest layer now. */
	public static Layer leading() {
		Layer best = Layer.CALM;

		for (Layer layer : Layer.values()) {
			if (gain(layer) * layer.level() > gain(best) * best.level()) {
				best = layer;
			}
		}

		return best;
	}

	/** How far the music has stepped back under a line on the air: 1 — not at all, down to {@value #DUCKED}. */
	public static float duck() {
		return duck;
	}

	/**
	 * The furthest the music has stepped back for a line on the air since the player came into the pavilion of the
	 * round (tests): a line of text holds it back for two seconds only, so a frame taken while the line is read no
	 * longer catches the dip.
	 */
	public static float deepestDuck() {
		return deepestDuck;
	}

	/** The player came into the pavilion of a new round: what the music did in the last one is forgotten. */
	static void forgetDuck() {
		deepestDuck = 1.0F;
	}

	/** The last accent the round sent, or null. */
	public static SoundCue lastCue() {
		return lastCue;
	}

	/** Client ticks since that accent. */
	public static long sinceCue() {
		return ticks - lastCueAt;
	}

	/** Accents played so far. */
	public static int cues() {
		return cues;
	}

	/** How many times an accent was played. */
	public static int cues(SoundCue cue) {
		return CUE_COUNTS.getOrDefault(cue, 0);
	}

	/** How many times the mood changed. */
	public static int moodChanges() {
		return moodChanges;
	}

	// --- The round's news -------------------------------------------------------------------------------

	static void receive(MoodPayload payload) {
		if (payload.mood() != mood) {
			moodChanges++;
		}

		if (payload.playing() && !playing) {
			// A new round: the accent the last one ended with is not this round's news.
			lastCue = null;
		}

		mood = payload.mood();
		tension = payload.tension();
		playing = payload.playing();
	}

	/** An accent: played at once, over the layers. */
	static void cue(Minecraft client, SoundCue cue) {
		lastCue = cue;
		lastCueAt = ticks;
		cues++;
		CUE_COUNTS.merge(cue, 1, Integer::sum);

		if (PolnochSounds.get(Polnoch.id(cue.soundName())) == null) {
			return;
		}

		float volume = CUE_FLOOR + (1.0F - CUE_FLOOR) * SoundSettings.music();
		client.getSoundManager().play(new SimpleSoundInstance(Polnoch.id(cue.soundName()), SoundSource.MASTER, volume, 1.0F,
				SoundInstance.createUnseededRandom(), false, 0, SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true));
	}

	static void reset(Minecraft client) {
		mood = Mood.CALM;
		tension = 0.0F;
		shownTension = 0.0F;
		playing = false;
		inside = false;
		lastCue = null;

		for (Loop loop : LOOPS.values()) {
			loop.stop(client);
		}
	}

	// --- Every tick -------------------------------------------------------------------------------------

	static void tick(Minecraft client) {
		ticks++;
		LocalPlayer player = client.player;
		inside = player != null && client.level != null && ClientTrialState.inRound() && InstancePool.isInstance(client.level.dimension());

		if (inside) {
			// The game's own music has no place in a pavilion.
			client.getSoundManager().stop(null, SoundSource.MUSIC);
		}

		shownTension += (tension - shownTension) * 0.15F;
		targets(inside && playing && player != null && ClientStealth.hiding(player).hidden());
		duck += ((ClientVoice.onAir() ? DUCKED : 1.0F) - duck) * 0.12F;

		if (ClientVoice.onAir()) {
			deepestDuck = Math.min(deepestDuck, duck);
		}

		float volume = SoundSettings.music() * duck;

		for (Layer layer : Layer.values()) {
			float target = TARGETS.getOrDefault(layer, 0.0F);
			Loop loop = LOOPS.get(layer);

			if (loop == null) {
				if (target <= 0.0F) {
					continue;
				}

				loop = new Loop(PolnochSounds.require(layer.soundName()), SoundSource.MASTER, layer.rise, layer.fall);
				LOOPS.put(layer, loop);
			}

			loop.tick(client, target, volume * layer.level());
		}
	}

	/** What each layer goes towards, by the mood, the tension and whether the player is hidden. */
	private static void targets(boolean hidden) {
		for (Layer layer : Layer.values()) {
			TARGETS.put(layer, 0.0F);
		}

		if (!inside || !playing) {
			return;
		}

		float t = Math.clamp(shownTension, 0.0F, 1.0F);
		float at = (float) Mood.TENSION_AT;

		switch (mood) {
			case CALM -> {
				// The tension creeps in under the calm before the round calls it tension.
				float creep = Math.clamp((t - at * 0.35F) / (at * 0.65F), 0.0F, 1.0F);
				TARGETS.put(Layer.CALM, hidden ? 0.3F : 1.0F);
				TARGETS.put(Layer.TENSION, 0.35F * creep);
				TARGETS.put(Layer.HIDING, hidden ? 0.8F : 0.0F);
			}
			case TENSION -> {
				float rise = Math.clamp((t - at) / (1.0F - at), 0.0F, 1.0F);
				TARGETS.put(Layer.CALM, hidden ? 0.0F : 0.4F * (1.0F - rise));
				TARGETS.put(Layer.TENSION, 0.6F + 0.4F * rise);
				TARGETS.put(Layer.HIDING, hidden ? 0.7F : 0.0F);
			}
			case SEARCH -> {
				TARGETS.put(Layer.SEARCH, 1.0F);
				TARGETS.put(Layer.TENSION, 0.35F);
				TARGETS.put(Layer.HIDING, hidden ? 0.5F : 0.0F);
			}
			case CHASE -> TARGETS.put(Layer.CHASE, 1.0F);
			case GRABBED -> TARGETS.put(Layer.CHASE, 0.8F);
			case DOWNED -> TARGETS.put(Layer.DOWNED, 1.0F);
		}
	}
}
