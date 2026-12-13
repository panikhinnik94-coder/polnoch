package dev.polnoch.client.sound;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.net.VoiceLinePayload;
import dev.polnoch.registry.PolnochSounds;
import dev.polnoch.sound.SoundCatalog;

/**
 * The lines of a round on the client (stage 10): the server says whose line it is ({@link VoiceLinePayload}), the
 * client plays the line's sound and keeps its text on the screen for as long as the line lasts. Nobody speaks: a line
 * of the script is text, marked by a short sound of its speaker; an enemy's line is a sound of its throat.
 *
 * <ul>
 * <li>A line with no place — the announcer, the loudspeakers — is heard the same everywhere; the music steps back
 *     under its sound ({@link #onAir}) and comes back while the text is still being read.</li>
 * <li>An enemy's voice comes from the enemy and goes with it: through the doorways, muffled by the walls, like any
 *     sound of the pavilion ({@link ClientAcoustics#follow}). An enemy makes one sound at a time: its next line cuts
 *     the one before. An enemy this client does not have in its world is too far to be heard.</li>
 * </ul>
 * The subtitles — whose words, or what a wordless voice means — are drawn by {@link SoundHud} when the player has them
 * on ({@link SoundSettings#subtitles}); a line of text is in the chat either way. The sounds play in the game's
 * «Voice/Speech» volume.
 */
public final class ClientVoice {
	/** A subtitle stays this long after its line has been said, ticks. */
	private static final int LINGER = 20;
	/**
	 * The music stays a step back at least this long when a line comes on the air, ticks: the carrier of a line of text
	 * is shorter than the look up at the transcript it asks for.
	 */
	private static final int AIR_HOLD = 40;
	/** No more subtitles than this at once (the oldest go). */
	private static final int MAX_SUBTITLES = 3;
	/** What the client remembers of what was said, lines (tests and the overlay read it). */
	private static final int LOG = 32;

	private static final List<Subtitle> SUBTITLES = new ArrayList<>();
	private static final Map<Integer, SoundInstance> SPEAKING = new HashMap<>();
	private static final Deque<String> HEARD = new ArrayDeque<>();
	private static SoundInstance air;
	private static long airUntil = -1;
	private static long ticks;
	private static int lines;

	private ClientVoice() {
	}

	/**
	 * A line on the screen.
	 *
	 * @param line    the voice line ({@code orderly.spotted})
	 * @param speaker who says it (the name is shown before the words); null for a wordless voice
	 * @param text    what is said, or what the wordless voice does
	 * @param entity  the entity that speaks, or −1 for a voice with no place
	 * @param from    the client tick it started at
	 * @param until   the client tick it leaves the screen at
	 */
	public record Subtitle(String line, Component speaker, Component text, int entity, long from, long until) {
	}

	// --- What the overlay and tests may ask -------------------------------------------------------------

	/** The subtitles on the screen now, oldest first. */
	public static List<Subtitle> subtitles() {
		return List.copyOf(SUBTITLES);
	}

	/** Whether the sound of a line with no place is heard now (the announcer, the loudspeakers). */
	public static boolean onAir() {
		return ticks < airUntil;
	}

	/** How many lines this client has played. */
	public static int lines() {
		return lines;
	}

	/** The last lines played, oldest first. */
	public static List<String> heard() {
		return List.copyOf(HEARD);
	}

	/** The client's clock of the voices, ticks. */
	public static long ticks() {
		return ticks;
	}

	// --- The round's news -------------------------------------------------------------------------------

	static void receive(Minecraft client, VoiceLinePayload payload) {
		Optional<SoundCatalog.Line> found = SoundCatalog.line(payload.line());

		if (found.isEmpty() || client.level == null || payload.variant() < 0 || payload.variant() >= found.get().variants()) {
			return;
		}

		SoundCatalog.Line line = found.get();
		Identifier id = Polnoch.id(line.event(payload.variant()));
		SoundEvent event = PolnochSounds.get(id);

		if (event == null) {
			return;
		}

		int length = line.ticks().get(payload.variant());

		if (payload.entity() >= 0) {
			Entity entity = client.level.getEntity(payload.entity());

			if (entity == null) {
				return;
			}

			SoundInstance previous = SPEAKING.remove(payload.entity());

			if (previous != null) {
				client.getSoundManager().stop(previous);
			}

			Vec3 mouth = entity.getEyePosition();
			SimpleSoundInstance sound = new SimpleSoundInstance(event, SoundSource.VOICE, 1.0F, 1.0F, SoundInstance.createUnseededRandom(), mouth.x,
					mouth.y, mouth.z);
			client.getSoundManager().play(sound);
			ClientAcoustics.follow(sound, () -> entity.isRemoved() ? mouth : entity.getEyePosition());
			SPEAKING.put(payload.entity(), sound);
			SUBTITLES.removeIf(subtitle -> subtitle.entity() == payload.entity());
		} else {
			if (air != null) {
				client.getSoundManager().stop(air);
			}

			air = new SimpleSoundInstance(id, SoundSource.VOICE, 1.0F, 1.0F, SoundInstance.createUnseededRandom(), false, 0,
					SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true);
			client.getSoundManager().play(air);
			// The music steps back for what is heard, not for the whole time a line of text stays on the screen.
			airUntil = ticks + Math.max(AIR_HOLD, SoundCatalog.heardTicks(line, payload.variant()));
		}

		lines++;
		HEARD.addLast(line.id());

		while (HEARD.size() > LOG) {
			HEARD.removeFirst();
		}

		Component speaker = line.words() ? Component.translatable(SoundCatalog.speakerOf(line).nameKey()) : null;
		SUBTITLES.add(new Subtitle(line.id(), speaker, Component.translatable(line.textKey(payload.variant())), payload.entity(), ticks,
				ticks + length + LINGER));

		while (SUBTITLES.size() > MAX_SUBTITLES) {
			SUBTITLES.removeFirst();
		}
	}

	/** Everybody falls silent and the subtitles go: the connection is over, or the player came into another round. */
	static void reset(Minecraft client) {
		for (SoundInstance sound : SPEAKING.values()) {
			client.getSoundManager().stop(sound);
		}

		if (air != null) {
			client.getSoundManager().stop(air);
		}

		SPEAKING.clear();
		SUBTITLES.clear();
		air = null;
		airUntil = -1;
		MusicDirector.forgetDuck();
	}

	static void tick(Minecraft client) {
		ticks++;
		SUBTITLES.removeIf(subtitle -> ticks >= subtitle.until());
		SPEAKING.values().removeIf(sound -> !client.getSoundManager().isActive(sound));
	}
}
