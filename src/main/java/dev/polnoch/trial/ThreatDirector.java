package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.net.BroadcastPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * «Режиссёр угрозы» (stage 7). On the air of the Institute's show it is «Диктор»: the voice that wants a good show and
 * keeps the live rating of the broadcast — the «ЭФИР» plate on everyone's screen.
 *
 * <p>Tension. Every {@value #EVERY} ticks the director takes the measure of every player in play: it ebbs
 * (×{@value #DECAY}) and grows while an enemy chases the player (+{@value #CHASED}), holds them (+{@value #HELD}), is aware
 * of them (+{@value #AWARE} × how aware) or is close (+{@value #NEAR} at the player, nothing at {@value #NEAR_RANGE}
 * blocks); a hit, a grab, being spotted, a trap and a theft add at once. The difficulty multiplies the growth. The
 * team's tension is that of its most tense player, 0–1.
 *
 * <p>Phases, in turns. Building up; at a tension of {@value #PEAK_AT} — a peak, for the trial's {@code peak_seconds};
 * then a relaxation for {@code relax_seconds}: the enemies the director brought and nobody sees, at least
 * {@value #WITHDRAW_DISTANCE} blocks from everyone, leave. A lull — the team's tension under {@value #LULL_BELOW} for
 * {@code lull_seconds} while building up — is bad for the show: «Диктор» says so, the rating drops by
 * {@value #LULL_RATING}, and an event comes: one of the trial's {@code threat.director.enemies} comes in out of the
 * players' sight (a route that starts at least {@code spawn_distance} blocks from everyone; at most {@code max_extra}
 * of them at a time, plus the difficulty's), or, when it may not, the nearest calm enemy is sent to where the team is.
 *
 * <p>The rating (0–100, from {@value #START_RATING}) follows the tension: it climbs while the team is tense and sinks while
 * it is calm. Risk pays: every second with a tension of {@value #RISK_AT} or more raises the reward multiplier, up to
 * ×{@value #MAX_MULTIPLIER} after {@value #RISK_SECONDS} seconds. The results show both.
 */
public final class ThreatDirector {
	static final int EVERY = 10;
	static final double DECAY = 0.97;
	static final double CHASED = 0.12;
	static final double HELD = 0.2;
	static final double AWARE = 0.08;
	static final double NEAR = 0.04;
	static final double NEAR_RANGE = 8.0;
	static final double ON_HIT = 0.25;
	static final double ON_GRAB = 0.3;
	static final double ON_SPOTTED = 0.15;
	static final double ON_TRAP = 0.1;
	static final double ON_THEFT = 0.15;
	static final double PEAK_AT = 0.7;
	static final double LULL_BELOW = 0.2;
	static final double RISK_AT = 0.5;
	static final double START_RATING = 50.0;
	static final double LULL_RATING = 10.0;
	static final double RISK_SECONDS = 120.0;
	static final double MAX_MULTIPLIER = 2.0;
	static final double WITHDRAW_DISTANCE = 16.0;
	private static final long SEED_SALT = 0x4449524543544f52L;

	/** What the director does now. */
	public enum Phase {
		BUILD_UP,
		PEAK,
		RELAX;

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	private final Round round;
	private final Map<UUID, Double> tension = new HashMap<>();
	private final List<EnemyBrain> extras = new ArrayList<>();
	private final Random random;
	private double team;
	private Phase phase = Phase.BUILD_UP;
	private int phaseSince;
	private int calmSince;
	private double rating = START_RATING;
	private int riskTicks;
	private int lastRating = -1;
	private int lulls;
	private int peaks;
	private int brought;
	private int withdrawn;
	private boolean forced;

	ThreatDirector(Round round) {
		this.round = round;
		this.random = new Random(round.seed() ^ SEED_SALT);
	}

	/**
	 * Whether the director runs this round: the trial has one ({@code threat.director}) and its enemies come — a round of
	 * a test that brings its own enemies has none, unless the test {@link #force}s it.
	 */
	public boolean active() {
		return this.round.definition().threat().director().isPresent() && (this.round.enemiesOn() || this.forced);
	}

	/** Tests: the director runs although the trial's enemies stay away (it still brings its own). */
	public void force() {
		this.forced = true;
		this.calmSince = this.round.playTicks();
		publish(true);
	}

	private TrialDefinition.Director definition() {
		return this.round.definition().threat().director().orElseThrow();
	}

	void start() {
		this.phaseSince = 0;
		this.calmSince = 0;
		this.rating = START_RATING;

		if (active()) {
			publish(true);
		}
	}

	void tick() {
		if (!active()) {
			return;
		}

		int now = this.round.playTicks();

		if (now % EVERY != 0) {
			return;
		}

		measure();

		if (this.team >= RISK_AT) {
			this.riskTicks += EVERY;
		}

		this.rating = Mth.clamp(this.rating + (this.team - 0.3) * 2.0, 0.0, 100.0);
		this.extras.removeIf(brain -> !this.round.enemies().brains().contains(brain));
		TrialDefinition.Director definition = definition();

		switch (this.phase) {
			case BUILD_UP -> {
				if (this.team >= PEAK_AT) {
					enter(Phase.PEAK, now);
					this.peaks++;
					onAir("peak");
				} else if (this.team >= LULL_BELOW) {
					this.calmSince = now;
				} else if (now - this.calmSince >= seconds(definition.lullSeconds())) {
					lull(now);
				}
			}
			case PEAK -> {
				if (now - this.phaseSince >= seconds(definition.peakSeconds())) {
					enter(Phase.RELAX, now);
				}
			}
			case RELAX -> {
				withdraw();

				if (now - this.phaseSince >= seconds(definition.relaxSeconds())) {
					enter(Phase.BUILD_UP, now);
					this.calmSince = now;
				}
			}
		}

		publish(false);
	}

	/** The tension of every player in play, and of the team. */
	private void measure() {
		double scale = this.round.difficulty().director().tension();
		List<ServerPlayer> players = this.round.playersInPlay();
		List<EnemyBrain> brains = this.round.enemies().brains();
		double most = 0.0;

		for (ServerPlayer player : players) {
			UUID id = player.getUUID();
			double value = this.tension.getOrDefault(id, 0.0) * DECAY;
			double growth = 0.0;

			for (EnemyBrain brain : brains) {
				growth += AWARE * brain.awareness(id);

				if (brain.state().hunting() && brain.target().map(id::equals).orElse(false)) {
					growth += CHASED;
				}

				double distance = brain.mob().position().distanceTo(player.position());

				if (distance < NEAR_RANGE) {
					growth += NEAR * (1.0 - distance / NEAR_RANGE);
				}
			}

			if (this.round.enemies().grabbed(id)) {
				growth += HELD;
			}

			value = Mth.clamp(value + growth * scale, 0.0, 1.0);
			this.tension.put(id, value);
			most = Math.max(most, value);
		}

		this.tension.keySet().removeIf(id -> players.stream().noneMatch(player -> player.getUUID().equals(id)));
		this.team = most;
	}

	/** What happened to a player raises their tension at once. */
	void onEvent(TrialEvent event) {
		if (!active() || event.player().isEmpty()) {
			return;
		}

		double add = switch (event.kind()) {
			case HIT -> ON_HIT;
			case GRABBED -> ON_GRAB;
			case DETECTED -> ON_SPOTTED;
			case TRAP -> ON_TRAP;
			case STOLEN -> ON_THEFT;
			default -> 0.0;
		};

		if (add > 0.0) {
			double scale = this.round.difficulty().director().tension();
			this.tension.merge(event.player().get(), add * scale, (old, plus) -> Mth.clamp(old + plus, 0.0, 1.0));
			this.team = Math.max(this.team, this.tension.get(event.player().get()));
		}
	}

	private void enter(Phase next, int now) {
		this.phase = next;
		this.phaseSince = now;
		this.round.post(TrialEvent.of(EventKind.THREAT_PHASE, next.id()));
		Polnoch.LOGGER.info("Round #{}: threat {} (tension {}, rating {})", this.round.id(), next.id(), String.format(Locale.ROOT, "%.2f", this.team),
				(int) Math.round(this.rating));
	}

	/** Nothing happens: the rating drops, «Диктор» speaks, and the director makes something happen. */
	private void lull(int now) {
		this.lulls++;
		this.calmSince = now;
		this.rating = Math.max(0.0, this.rating - LULL_RATING);
		onAir("lull");

		if (!bring()) {
			nudge();
		}
	}

	/** One of the director's enemies comes in where nobody sees it come. False when it may not. */
	private boolean bring() {
		TrialDefinition.Director definition = definition();
		int cap = definition.maxExtra().of(this.round.playersCount()) + this.round.difficulty().director().maxExtra();

		if (definition.enemies().isEmpty() || this.extras.size() >= cap) {
			return false;
		}

		List<ServerPlayer> players = this.round.playersInPlay();
		List<TrialDefinition.EnemySpawn> choices = new ArrayList<>(definition.enemies());
		Collections.shuffle(choices, this.random);

		for (TrialDefinition.EnemySpawn entry : choices) {
			List<BlockPos> route = this.round.map().route(entry.route()).orElse(List.of()).stream().map(this.round::toWorld).toList();

			if (route.isEmpty()) {
				continue;
			}

			Vec3 at = Vec3.atBottomCenterOf(route.getFirst());

			if (players.stream().anyMatch(player -> player.position().distanceTo(at) < definition.spawnDistance())) {
				continue;
			}

			Vec3 towards = route.size() > 1 ? Vec3.atBottomCenterOf(route.get(1)) : at.add(0, 0, 1);
			Optional<EnemyBrain> brain = this.round.enemies().spawn(entry.type(), route, at, EnemyBrain.yawTo(at, towards), entry.look());

			if (brain.isPresent()) {
				this.extras.add(brain.get());
				this.brought++;
				Polnoch.LOGGER.info("Round #{}: the director brought {} in at route {}", this.round.id(), entry.type(), entry.route());
				return true;
			}
		}

		return false;
	}

	/** The nearest calm enemy goes to look near a player of the team, as if it had heard something there. */
	private void nudge() {
		List<ServerPlayer> players = this.round.playersInPlay();

		if (players.isEmpty()) {
			return;
		}

		ServerPlayer player = players.get(this.random.nextInt(players.size()));
		EnemyBrain nearest = null;
		double best = Double.MAX_VALUE;

		for (EnemyBrain brain : this.round.enemies().brains()) {
			double distance = brain.mob().position().distanceTo(player.position());

			if (!brain.state().hunting() && distance < best) {
				best = distance;
				nearest = brain;
			}
		}

		if (nearest != null) {
			Vec3 near = player.position().add(this.random.nextInt(7) - 3, 0, this.random.nextInt(7) - 3);
			this.round.enemies().hunch(nearest, near);
			Polnoch.LOGGER.info("Round #{}: the director sent {} towards {}", this.round.id(), nearest.kind(), player.getName().getString());
		}
	}

	/** After a peak: the director's enemies that nobody sees and that are far from everyone leave. */
	private void withdraw() {
		List<ServerPlayer> players = this.round.playersInPlay();

		for (EnemyBrain brain : List.copyOf(this.extras)) {
			Vec3 at = brain.mob().position();
			boolean near = players.stream().anyMatch(player -> player.position().distanceTo(at) < WITHDRAW_DISTANCE);
			boolean seen = players.stream().anyMatch(player -> player.hasLineOfSight(brain.mob()));

			if (!near && !seen && !brain.state().hunting()) {
				this.round.enemies().remove(brain);
				this.extras.remove(brain);
				this.withdrawn++;
				Polnoch.LOGGER.info("Round #{}: the director took {} away", this.round.id(), brain.kind());
			}
		}
	}

	/** «Диктор» on the air: a line in everyone's chat, a jingle. */
	private void onAir(String what) {
		Component line = Component.translatable("message.polnoch.announcer." + what).withStyle(ChatFormatting.GOLD);
		this.round.broadcast(Component.translatable("message.polnoch.announcer", line));
		this.round.playSoundToAll(SoundEvents.NOTE_BLOCK_CHIME, 0.7F, what.equals("lull") ? 0.6F : 1.4F);
		this.round.post(TrialEvent.of(EventKind.ON_AIR, what));
	}

	/** The plate to everyone in the round, when the rating changed (or always, on {@code force}). */
	private void publish(boolean force) {
		int shown = (int) Math.round(this.rating);

		if (!force && shown == this.lastRating) {
			return;
		}

		int trend = this.lastRating < 0 ? 0 : Integer.signum(shown - this.lastRating);
		this.lastRating = shown;
		BroadcastPayload payload = new BroadcastPayload(true, shown, (float) multiplier(), this.phase.ordinal(), trend);

		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, payload);
		}
	}

	/** The plate goes away (the play is over; the results show the rating). */
	void stop() {
		if (!active()) {
			return;
		}

		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, BroadcastPayload.HIDDEN);
		}
	}

	private static int seconds(double seconds) {
		return (int) Math.round(seconds * 20);
	}

	// --- What the results, the record and tests read ------------------------------------------------------------------

	public Phase phase() {
		return this.phase;
	}

	/** The team's tension, 0–1. */
	public double team() {
		return this.team;
	}

	/** A player's tension, 0–1. */
	public double tension(UUID player) {
		return this.tension.getOrDefault(player, 0.0);
	}

	/** The live rating of the broadcast, 0–100. */
	public int rating() {
		return (int) Math.round(this.rating);
	}

	/** The reward multiplier risk has earned: ×1 to ×{@value #MAX_MULTIPLIER}. */
	public double multiplier() {
		return 1.0 + (MAX_MULTIPLIER - 1.0) * Math.min(1.0, this.riskTicks / 20.0 / RISK_SECONDS);
	}

	public int lulls() {
		return this.lulls;
	}

	public int peaks() {
		return this.peaks;
	}

	/** Enemies the director brought in. */
	public int brought() {
		return this.brought;
	}

	/** Enemies it took away again. */
	public int withdrawn() {
		return this.withdrawn;
	}

	/** Its enemies in the round now. */
	public List<EnemyBrain> extras() {
		return List.copyOf(this.extras);
	}

	/** Tests: raise a player's tension (as if something happened to them). */
	public void scare(UUID player, double amount) {
		this.tension.merge(player, amount, (old, plus) -> Mth.clamp(old + plus, 0.0, 1.0));
		this.team = Math.max(this.team, this.tension.get(player));
	}
}
