package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The noises of a round («шум», docs/architecture/stealth.md): every noise gets the next number of the round and goes
 * into a log of the latest {@value #LOG} — enemies ask what they heard since the last number they know, tests and the
 * debug overlay read the log — and onto the round's bus as a {@code noise} event at its place. The player who made it
 * sees the mark of its radius on the HUD.
 */
public final class RoundNoise {
	/** Noises kept for enemies (they ask about the last seconds), tests and the debug overlay. */
	static final int LOG = 256;

	private final Round round;
	private final List<Noise> noises = new ArrayList<>();
	private long count;

	RoundNoise(Round round) {
		this.round = round;
	}

	/** The latest noises (up to {@value #LOG}), oldest first. */
	public List<Noise> all() {
		return List.copyOf(this.noises);
	}

	/** How many noises the round has made so far (the number the next one gets). */
	public long count() {
		return this.count;
	}

	/**
	 * The noises made since the round had made {@code count} of them, oldest first. v0.6.3: the log holds the latest noises
	 * by their numbers in a row, so the new ones are its tail — copied alone (every enemy asks every tick, and the log was
	 * copied and filtered whole, 256 noises).
	 */
	public List<Noise> since(long count) {
		int size = this.noises.size();
		long first = this.count - size;
		int from = (int) Math.clamp(count - first, 0L, (long) size);
		return from == size ? List.of() : List.copyOf(this.noises.subList(from, size));
	}

	/** A noise of a given radius: logged for enemies and posted as a {@code noise} event (its id is the kind). */
	Noise make(Vec3 pos, NoiseKind kind, double radius, Optional<UUID> source) {
		Noise noise = new Noise(this.count++, pos, kind, radius, source, this.round.playTicks());
		this.noises.add(noise);

		while (this.noises.size() > LOG) {
			this.noises.removeFirst();
		}

		source.flatMap(this.round::participant).ifPresent(participant -> participant.concealment().noted(radius));
		this.round.post(new TrialEvent(EventKind.NOISE, kind.id(), source, Optional.of(pos), -1));
		return noise;
	}
}
