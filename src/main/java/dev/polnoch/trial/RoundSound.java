package dev.polnoch.trial;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.net.AcousticsPayload;
import dev.polnoch.net.MoodPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.SoundCuePayload;
import dev.polnoch.net.VoiceLinePayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.sound.Mood;
import dev.polnoch.sound.SoundCatalog;
import dev.polnoch.sound.SoundCue;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The sound of a round (stage 10): what the round tells its players' clients so that every situation has a sound
 * picture of its own, and who speaks in it.
 *
 * <ul>
 * <li><b>The mood</b> of every player ({@link Mood}): decided here, from what the enemies know of the player — the
 *     client's music follows it ({@link MoodPayload}). The worst that applies wins: unconscious, held, chased, looked
 *     for, in tension, calm. A mood rises at once and falls only after it has held for a while, so a chase that loses
 *     sight of the player for a second stays a chase.</li>
 * <li><b>The accents</b> ({@link SoundCue}): spotted, heard, lost, all clear, grabbed, down, a teammate down, back on
 *     the feet, a task and a stage done, the end of the round, the power going on and off — sent to the players they
 *     are for when it happens.</li>
 * <li><b>The voices</b> ({@link SoundCatalog}): the lines of the script ({@code {"type": "say"}} — the announcer, the
 *     loudspeakers, a host) one after another, never two at once, and the enemies' own remarks: what an enemy «says»
 *     when it turns to a noise, spots someone, loses them, searches, gives up; its breathing on patrol; the roll calls
 *     of the orderlies. Nobody speaks (0.4.4): a line of the script is text that stays for as long as it takes to
 *     read, an enemy's remark is a sound of its throat (the orderlies call the roll by knocking on the pipes). An
 *     enemy makes one sound at a time, and something more important interrupts.</li>
 * <li><b>The acoustics</b>: where the map stands and what doors and walls cost a sound ({@link AcousticsPayload}), for
 *     the client to carry sound over the rooms the way the enemies hear it.</li>
 * <li><b>The microphone</b>: the loudness a client measured becomes a voice noise ({@code Senses.voice}).</li>
 * </ul>
 * The part listens to the round's bus and calls nothing but the senses (the voice noise).
 */
public final class RoundSound {
	/** The moods are looked at this often, ticks. */
	public static final int MOOD_EVERY = 4;
	/** An enemy this near adds to the tension whatever it knows, blocks (a floor apart counts double). */
	public static final double NEAR = 16.0;
	/** The tension of an enemy that looks into something the player did. */
	public static final double SUSPECT_TENSION = 0.7;
	/** The tension changed by this much: the client is told. */
	static final float TENSION_STEP = 0.08F;
	/** How long a mood holds before a calmer one may replace it, ticks. */
	public static final int HOLD_CHASE = 30;
	public static final int HOLD_SEARCH = 50;
	public static final int HOLD_TENSION = 60;
	/** A player is told that an enemy heard them at most this often, ticks. */
	static final int HEARD_EVERY = 160;
	/** The pause between two lines of the voices with no place, ticks. */
	static final int AIR_GAP = 12;
	/** The pause after an enemy's remark before it says the next of the same weight, ticks. */
	static final int VOICE_GAP = 8;
	/** An enemy's remark goes to the players this much farther than its voice carries, blocks: they may walk into it. */
	static final double VOICE_MARGIN = 8.0;
	/** A patrolling enemy mutters every so often when someone is near enough to hear, ticks: from, and the spread. */
	static final int MUTTER_EVERY = 260;
	static final int MUTTER_SPREAD = 340;
	/** A hunting enemy calls out during the chase, and a searching one talks to whoever hides, ticks: from, and the spread. */
	static final int CHASE_EVERY = 70;
	static final int CHASE_SPREAD = 70;
	static final int SEARCH_EVERY = 130;
	static final int SEARCH_SPREAD = 110;
	/** The orderlies call the roll every so often while all is quiet, ticks: from, and the spread. */
	static final int ROLL_EVERY = 1300;
	static final int ROLL_SPREAD = 700;
	/** The microphone makes a noise at most this often, ticks. */
	public static final int MIC_EVERY = 6;
	/** The same accent of the power goes out at most once in this many ticks (a script switches several sections at once). */
	static final int POWER_EVERY = 10;
	/** What the part remembers of what was said, lines (tests and the debug overlay read it). */
	static final int LOG = 64;

	private static final int PRIORITY_IDLE = 0;
	private static final int PRIORITY_TALK = 1;
	private static final int PRIORITY_STATE = 2;
	private static final int PRIORITY_MOMENT = 3;
	private static final int PRIORITY_SCRIPT = 4;

	private final Round round;
	private final RandomSource random;
	private final Map<UUID, Scene> scenes = new HashMap<>();
	private final Map<Integer, Voice> voices = new HashMap<>();
	private final Deque<SoundCatalog.Line> air = new ArrayDeque<>();
	private final Map<String, Integer> lastVariant = new HashMap<>();
	private final Deque<String> log = new ArrayDeque<>();
	private final Map<SoundCue, Integer> cueCounts = new EnumMap<>(SoundCue.class);
	private final Set<SoundCue> pending = EnumSet.noneOf(SoundCue.class);
	private final Map<UUID, Integer> micAt = new HashMap<>();
	private int ticks;
	private int airBusyUntil;
	private int rollAt;
	private int answerAt = -1;
	private int answerBy = -1;
	private int powerOnAt = -POWER_EVERY;
	private int powerOffAt = -POWER_EVERY;
	private boolean playing;
	private boolean airMuted;
	private int said;
	private int micNoises;

	/** What the part knows of a player's sound. */
	private static final class Scene {
		private Mood mood = Mood.CALM;
		private float tension;
		private int lowerSince = -1;
		private Mood sentMood;
		private float sentTension = -1.0F;
		private boolean sentPlaying;
		private int heardAt = -HEARD_EVERY;
	}

	/** What the part knows of an enemy's voice. */
	private static final class Voice {
		private EnemyState state = EnemyState.IDLE;
		private int busyUntil;
		private int priority;
		private int nextTalk;
		/** Who it is after, or looks for: remembered while it searches, when the brain itself has let the target go. */
		private UUID quarry;
		/** Whether it hunted the quarry (it saw them) or only looks into what they did. */
		private boolean hunt;
	}

	RoundSound(Round round) {
		this.round = round;
		this.random = RandomSource.create(round.seed() ^ 0x534F554E44L);
		this.rollAt = ROLL_EVERY / 2 + this.random.nextInt(ROLL_SPREAD);
	}

	// --- What the round and tests may ask ---------------------------------------------------------------

	/** The mood the round shows a player now. */
	public Mood mood(UUID player) {
		Scene scene = this.scenes.get(player);
		return scene == null ? Mood.CALM : scene.mood;
	}

	/** How close the danger is to a player nobody hunts, 0–1. */
	public double tension(UUID player) {
		Scene scene = this.scenes.get(player);
		return scene == null ? 0.0 : scene.tension;
	}

	/** The last lines said in the round, oldest first: {@code orderly.spotted}, {@code announcer.white_hospital.hint}. */
	public List<String> spoken() {
		return List.copyOf(this.log);
	}

	/** How many lines were said in the round. */
	public int said() {
		return this.said;
	}

	/** How many times an accent went out (to anyone). */
	public int cues(SoundCue cue) {
		return this.cueCounts.getOrDefault(cue, 0);
	}

	/** The lines of the voices with no place that wait for their turn. */
	public int waiting() {
		return this.air.size();
	}

	/** Whether a voice with no place — the announcer, a loudspeaker — is speaking now. */
	public boolean onAir() {
		return this.ticks < this.airBusyUntil - AIR_GAP;
	}

	/**
	 * The client test: while muted, the voices with no place say nothing new — the lines that wait are dropped and the
	 * script's next ones are not taken (the line being said is said to its end). A frame of an enemy's words is then a
	 * frame of those words alone.
	 */
	public void muteAir(boolean muted) {
		this.airMuted = muted;

		if (muted) {
			this.air.clear();
		}
	}

	/** How many voice noises the players' microphones made. */
	public int micNoises() {
		return this.micNoises;
	}

	/** What a client is told about the acoustics of the round. */
	public AcousticsPayload acoustics() {
		return new AcousticsPayload(this.round.map().id().toString(), this.round.instance().map(instance -> instance.origin()).orElseThrow(),
				(float) this.round.balance().stealth().doorCost(), (float) this.round.balance().stealth().wallCost());
	}

	// --- The round's calls -------------------------------------------------------------------------------

	void start() {
		this.playing = true;
	}

	/** A player came into the pavilion (or back into it): the acoustics of the map and the mood as it is. */
	void enter(ServerPlayer player) {
		if (this.round.instance().isPresent()) {
			PolnochNetwork.send(player, acoustics());
		}

		Scene scene = this.scenes.computeIfAbsent(player.getUUID(), id -> new Scene());
		scene.sentMood = null;
		send(player, scene);
	}

	/** One playing tick. */
	void tick() {
		this.ticks++;

		if (this.ticks % MOOD_EVERY == 0) {
			trace();
			moods();
		}

		talk();
		air();
	}

	/** A tick of the finale: the play is over, the voices finish what they were saying. */
	void tickFinale() {
		this.ticks++;
		air();
	}

	/** The play is over: the music of the round stops for everyone. */
	void stop() {
		this.playing = false;
		this.voices.clear();
		this.answerAt = -1;

		for (ServerPlayer player : this.round.connectedPlayers()) {
			Scene scene = this.scenes.computeIfAbsent(player.getUUID(), id -> new Scene());
			scene.mood = Mood.CALM;
			scene.tension = 0.0F;
			scene.lowerSince = -1;
			send(player, scene);
		}
	}

	/** The end of the round, for everyone: won or lost. */
	void finished(boolean success) {
		this.pending.remove(SoundCue.TASK);
		this.pending.remove(SoundCue.STAGE);
		cue(success ? SoundCue.WIN : SoundCue.LOSE);
	}

	// --- Moods -------------------------------------------------------------------------------------------

	/** What each enemy is after: kept while it searches, when its brain has already let the target go. */
	private void trace() {
		List<EnemyBrain> brains = this.round.enemies().brains();
		this.voices.keySet().removeIf(id -> brains.stream().noneMatch(brain -> brain.mob().getId() == id));

		for (EnemyBrain brain : brains) {
			Voice voice = voice(brain);
			EnemyState state = brain.state();
			Optional<UUID> target = brain.target();

			switch (state) {
				case CHASE, AMBUSH, LOST, HIDING_SEARCH, SEARCH -> {
					// Searching, the brain has let its target go: whoever it was after before is still looked for.
					if (target.isPresent()) {
						voice.quarry = target.get();
						voice.hunt = true;
					}
				}
				case ALERT, INVESTIGATE -> {
					Optional<UUID> who = brain.interestOf();

					if (who.isPresent()) {
						voice.quarry = who.get();
						voice.hunt = false;
					}
				}
				default -> {
					voice.quarry = null;
					voice.hunt = false;
				}
			}
		}
	}

	private void moods() {
		List<ServerPlayer> inPlay = this.round.playersInPlay();
		List<EnemyBrain> brains = this.round.enemies().brains();
		Mood worst = Mood.CALM;
		float highest = 0.0F;

		for (ServerPlayer player : inPlay) {
			Scene scene = this.scenes.computeIfAbsent(player.getUUID(), id -> new Scene());
			scene.tension = (float) tensionOf(player, brains);
			shift(player, scene, moodOf(player, scene.tension, brains));
			send(player, scene);

			Mood watched = scene.mood == Mood.GRABBED ? Mood.CHASE : scene.mood == Mood.DOWNED ? Mood.CALM : scene.mood;

			if (watched.ordinal() > worst.ordinal()) {
				worst = watched;
			}

			highest = Math.max(highest, scene.tension);
		}

		// Whoever watches hears the round of those who play: the worst of their moods (a held teammate is a chase).
		for (ServerPlayer player : this.round.connectedPlayers()) {
			if (inPlay.contains(player)) {
				continue;
			}

			Scene scene = this.scenes.computeIfAbsent(player.getUUID(), id -> new Scene());
			scene.tension = highest;
			scene.mood = worst;
			scene.lowerSince = -1;
			send(player, scene);
		}
	}

	/** The mood that applies to a player in play this moment, before any holding. */
	private Mood moodOf(ServerPlayer player, double tension, List<EnemyBrain> brains) {
		Optional<Participant> participant = this.round.participant(player.getUUID());

		if (participant.isPresent() && participant.get().role() == PlayerRole.DOWNED) {
			return Mood.DOWNED;
		}

		if (participant.isPresent() && participant.get().body().grabbed()) {
			return Mood.GRABBED;
		}

		UUID id = player.getUUID();
		boolean search = false;

		for (EnemyBrain brain : brains) {
			EnemyState state = brain.state();
			Voice voice = this.voices.get(brain.mob().getId());

			if ((state == EnemyState.CHASE || state == EnemyState.AMBUSH) && brain.target().filter(id::equals).isPresent()) {
				return Mood.CHASE;
			}

			if (voice != null && voice.hunt && id.equals(voice.quarry)
					&& (state == EnemyState.LOST || state == EnemyState.HIDING_SEARCH || state == EnemyState.SEARCH)) {
				search = true;
			}
		}

		if (search) {
			return Mood.SEARCH;
		}

		return tension >= Mood.TENSION_AT ? Mood.TENSION : Mood.CALM;
	}

	/** How close the danger is to a player: what the enemies have seen of them, look into, or simply how near they are. */
	private double tensionOf(ServerPlayer player, List<EnemyBrain> brains) {
		UUID id = player.getUUID();
		Vec3 at = player.position();
		double tension = 0.0;

		for (EnemyBrain brain : brains) {
			EnemyState state = brain.state();
			Voice voice = this.voices.get(brain.mob().getId());
			Vec3 enemy = brain.mob().position();
			double dy = (enemy.y - at.y) * 2.0;
			double distance = Math.sqrt((enemy.x - at.x) * (enemy.x - at.x) + dy * dy + (enemy.z - at.z) * (enemy.z - at.z));
			// Near: the nearer, the more; an enemy on the hunt for someone else counts from farther away.
			double reach = state.hunting() ? NEAR * 1.5 : NEAR;
			tension = Math.max(tension, 0.8 * Math.max(0.0, 1.0 - distance / reach));
			// It has half seen them.
			tension = Math.max(tension, brain.awareness(id));

			// It looks into something they did.
			if (voice != null && id.equals(voice.quarry) && (state == EnemyState.ALERT || state == EnemyState.INVESTIGATE || state == EnemyState.SEARCH)) {
				tension = Math.max(tension, SUSPECT_TENSION);
			}
		}

		return Math.clamp(tension, 0.0, 1.0);
	}

	/** Moves a player's mood towards what applies now: up at once, down after the mood has held. */
	private void shift(ServerPlayer player, Scene scene, Mood now) {
		if (now == scene.mood) {
			scene.lowerSince = -1;
			return;
		}

		if (now.ordinal() < scene.mood.ordinal()) {
			if (scene.lowerSince < 0) {
				scene.lowerSince = this.ticks;
			}

			if (this.ticks - scene.lowerSince < hold(scene.mood)) {
				return;
			}
		}

		Mood previous = scene.mood;
		scene.mood = now;
		scene.lowerSince = -1;

		if ((previous == Mood.CHASE || previous == Mood.GRABBED) && now == Mood.SEARCH) {
			cue(player, SoundCue.LOST);
		} else if (previous.hunted() && (now == Mood.CALM || now == Mood.TENSION)) {
			cue(player, SoundCue.CLEAR);
		}
	}

	private static int hold(Mood mood) {
		return switch (mood) {
			case CHASE -> HOLD_CHASE;
			case SEARCH -> HOLD_SEARCH;
			case TENSION -> HOLD_TENSION;
			default -> 0;
		};
	}

	private void send(ServerPlayer player, Scene scene) {
		if (scene.sentMood == scene.mood && scene.sentPlaying == this.playing && Math.abs(scene.sentTension - scene.tension) < TENSION_STEP) {
			return;
		}

		scene.sentMood = scene.mood;
		scene.sentTension = scene.tension;
		scene.sentPlaying = this.playing;
		PolnochNetwork.send(player, new MoodPayload(this.playing, scene.mood, scene.tension));
	}

	// --- Accents -----------------------------------------------------------------------------------------

	/** An accent for one player, now. */
	public void cue(ServerPlayer player, SoundCue cue) {
		this.cueCounts.merge(cue, 1, Integer::sum);
		PolnochNetwork.send(player, new SoundCuePayload(cue));
	}

	/** An accent for everyone in the round, now. */
	public void cue(SoundCue cue) {
		this.cueCounts.merge(cue, 1, Integer::sum);
		SoundCuePayload payload = new SoundCuePayload(cue);

		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, payload);
		}
	}

	void onEvent(TrialEvent event) {
		switch (event.kind()) {
			case ENEMY_STATE -> brain(event.enemy()).ifPresent(brain -> stateChanged(brain, event.id()));
			case DETECTED -> {
				brain(event.enemy()).ifPresent(brain -> bark(brain, "spotted"));
				event.player().flatMap(this.round::player).ifPresent(player -> cue(player, SoundCue.SPOTTED));
			}
			case GRABBED -> {
				brain(event.enemy()).ifPresent(brain -> bark(brain, "grab"));
				event.player().flatMap(this.round::player).ifPresent(player -> cue(player, SoundCue.GRAB));
			}
			case BROKE_FREE -> brain(event.enemy()).ifPresent(brain -> bark(brain, "stunned"));
			case STOLEN -> brain(event.enemy()).ifPresent(brain -> bark(brain, "steal"));
			case ROLE_CHANGED -> {
				if (event.id().equals(PlayerRole.DOWNED.id())) {
					for (ServerPlayer player : this.round.connectedPlayers()) {
						cue(player, event.player().filter(player.getUUID()::equals).isPresent() ? SoundCue.DOWN : SoundCue.TEAMMATE_DOWN);
					}
				}
			}
			case REVIVED -> event.player().flatMap(this.round::player).ifPresent(player -> cue(player, SoundCue.REVIVE));
			case TASK_COMPLETED -> this.pending.add(SoundCue.TASK);
			case STAGE_COMPLETED -> this.pending.add(SoundCue.STAGE);
			case POWER_ON -> {
				if (this.ticks - this.powerOnAt >= POWER_EVERY) {
					this.powerOnAt = this.ticks;
					this.pending.add(SoundCue.POWER_ON);
				}
			}
			case POWER_OFF -> {
				if (this.ticks - this.powerOffAt >= POWER_EVERY) {
					this.powerOffAt = this.ticks;
					this.pending.add(SoundCue.POWER_OFF);
				}
			}
			default -> {
			}
		}
	}

	/** An enemy changed its state: it says so, and whoever it turned to is told. */
	private void stateChanged(EnemyBrain brain, String id) {
		Voice voice = voice(brain);
		EnemyState previous = voice.state;
		EnemyState next = brain.state();

		for (EnemyState state : EnemyState.values()) {
			if (state.id().equals(id)) {
				next = state;
			}
		}

		voice.state = next;
		String cue = switch (next) {
			case ALERT -> "alert";
			case INVESTIGATE -> "investigate";
			case CHASE -> "chase";
			case LOST -> "lost";
			case SEARCH -> "search";
			case HIDING_SEARCH -> "hiding_search";
			case BREAKER -> "breaker";
			case LISTEN -> "listen";
			case FLEE -> "flee";
			case PATROL -> previous == EnemyState.ALERT || previous == EnemyState.INVESTIGATE || previous == EnemyState.SEARCH
					|| previous == EnemyState.HIDING_SEARCH || previous == EnemyState.LOST ? "give_up" : null;
			default -> null;
		};

		if (cue != null) {
			bark(brain, cue);
		}

		voice.nextTalk = this.ticks + SEARCH_EVERY + this.random.nextInt(SEARCH_SPREAD);

		if (next == EnemyState.ALERT || next == EnemyState.INVESTIGATE) {
			brain.interestOf().flatMap(this.round::player).ifPresent(player -> {
				Scene scene = this.scenes.computeIfAbsent(player.getUUID(), key -> new Scene());

				if (!scene.mood.hunted() && scene.mood != Mood.DOWNED && this.ticks - scene.heardAt >= HEARD_EVERY) {
					scene.heardAt = this.ticks;
					cue(player, SoundCue.HEARD);
				}
			});
		}
	}

	// --- Voices ------------------------------------------------------------------------------------------

	/**
	 * A line of the script. A voice with no place (the announcer, the loudspeakers) waits for its turn on the air; a
	 * host's line is said by the host where it stands when a player is near enough to hear it — otherwise on the air
	 * too. The line is in everyone's chat when it is said. A line that already waits for the air is not asked for twice.
	 */
	public void say(String lineId) {
		Optional<SoundCatalog.Line> line = SoundCatalog.line(lineId);

		if (line.isEmpty()) {
			Polnoch.LOGGER.warn("Round #{}: no voice line '{}'", this.round.id(), lineId);
			return;
		}

		SoundCatalog.Speaker speaker = SoundCatalog.speakerOf(line.get());

		if (speaker.positional()) {
			List<ServerPlayer> players = this.round.playersInPlay();

			for (EnemyBrain brain : this.round.enemies().brains()) {
				if (brain.definition().voice().filter(speaker.id()::equals).isPresent() && near(brain, players, speaker.reach())) {
					int variant = speak(brain, line.get(), PRIORITY_SCRIPT);

					if (variant >= 0) {
						chat(line.get(), variant);
						return;
					}
				}
			}
		}

		// Nobody is near enough to hear the host where it stands (or it is not in the round yet): its voice comes over
		// the loudspeakers, like the announcer's. The same line does not wait twice: three players down within seconds
		// are one remark.
		if (!this.airMuted && this.air.stream().noneMatch(waiting -> waiting.id().equals(lineId))) {
			this.air.addLast(line.get());
		}
	}

	/**
	 * An enemy says what its voice has for a moment ({@code spotted}, {@code alert}, {@code idle}...): nothing when it has
	 * no voice, no such line, or is saying something at least as important.
	 *
	 * @return whether it spoke
	 */
	public boolean bark(EnemyBrain brain, String cue) {
		Optional<String> voice = brain.definition().voice();

		if (voice.isEmpty()) {
			return false;
		}

		Optional<SoundCatalog.Line> line = SoundCatalog.line(voice.get() + "." + cue);
		return line.isPresent() && speak(brain, line.get(), priority(cue)) >= 0;
	}

	private static int priority(String cue) {
		return switch (cue) {
			case "found", "grab", "spotted", "stunned" -> PRIORITY_MOMENT;
			case "idle", "roll_call", "roll_answer", "whisper" -> PRIORITY_IDLE;
			case "chase", "search", "hiding_search" -> PRIORITY_TALK;
			default -> PRIORITY_STATE;
		};
	}

	/** The enemy says the line, for everyone near enough to hear it; −1 when it is busy with something as important. */
	private int speak(EnemyBrain brain, SoundCatalog.Line line, int priority) {
		Voice voice = voice(brain);

		if (this.ticks < voice.busyUntil && priority <= voice.priority) {
			return -1;
		}

		int variant = variant(line);
		voice.busyUntil = this.ticks + line.ticks().get(variant) + VOICE_GAP;
		voice.priority = priority;
		VoiceLinePayload payload = new VoiceLinePayload(line.id(), variant, brain.mob().getId());
		double reach = SoundCatalog.speakerOf(line).reach() + VOICE_MARGIN;
		Vec3 at = brain.mob().position();

		for (ServerPlayer player : inside()) {
			if (player.position().distanceTo(at) <= reach) {
				PolnochNetwork.send(player, payload);
			}
		}

		record(line);
		return variant;
	}

	/** A variant of the line, not the one it had the last time. */
	private int variant(SoundCatalog.Line line) {
		int count = line.variants();
		int variant = this.random.nextInt(count);
		Integer last = this.lastVariant.get(line.id());

		if (count > 1 && last != null && last == variant) {
			variant = (variant + 1 + this.random.nextInt(count - 1)) % count;
		}

		this.lastVariant.put(line.id(), variant);
		return variant;
	}

	private void record(SoundCatalog.Line line) {
		this.said++;
		this.log.addLast(line.id());

		while (this.log.size() > LOG) {
			this.log.removeFirst();
		}
	}

	/** The line in everyone's chat: whose words they are. An enemy's wordless sounds are not written down. */
	private void chat(SoundCatalog.Line line, int variant) {
		if (!line.words()) {
			return;
		}

		SoundCatalog.Speaker speaker = SoundCatalog.speakerOf(line);
		this.round.broadcast(Component.translatable("message.polnoch.said", Component.translatable(speaker.nameKey()),
				Component.translatable(line.textKey(variant))));
	}

	/** The voices with no place: the next line when the last one has been said. */
	private void air() {
		if (!this.pending.isEmpty()) {
			if (this.pending.contains(SoundCue.STAGE)) {
				this.pending.remove(SoundCue.TASK);
			}

			for (SoundCue cue : List.copyOf(this.pending)) {
				cue(cue);
			}

			this.pending.clear();
		}

		if (this.air.isEmpty() || this.ticks < this.airBusyUntil) {
			return;
		}

		SoundCatalog.Line line = this.air.pollFirst();
		int variant = variant(line);
		this.airBusyUntil = this.ticks + line.ticks().get(variant) + AIR_GAP;
		VoiceLinePayload payload = new VoiceLinePayload(line.id(), variant, -1);

		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, payload);
		}

		record(line);
		chat(line, variant);
	}

	/** What the enemies say unasked: muttering on patrol, calls of the chase, talk of the search, the roll call. */
	private void talk() {
		List<EnemyBrain> brains = this.round.enemies().brains();
		List<ServerPlayer> players = this.round.playersInPlay();
		boolean quiet = true;

		for (EnemyBrain brain : brains) {
			EnemyState state = brain.state();
			quiet &= state == EnemyState.PATROL || state == EnemyState.IDLE || state == EnemyState.ROUND;

			if (brain.definition().voice().isEmpty()) {
				continue;
			}

			Voice voice = voice(brain);

			if (this.ticks < voice.nextTalk || this.ticks < voice.busyUntil) {
				continue;
			}

			switch (state) {
				case PATROL, ROUND -> {
					voice.nextTalk = this.ticks + MUTTER_EVERY + this.random.nextInt(MUTTER_SPREAD);

					if (near(brain, players, SoundCatalog.speaker(brain.definition().voice().get()).map(SoundCatalog.Speaker::reach).orElse(0.0F))) {
						bark(brain, "idle");
					}
				}
				case CHASE -> {
					voice.nextTalk = this.ticks + CHASE_EVERY + this.random.nextInt(CHASE_SPREAD);
					bark(brain, "chase");
				}
				case SEARCH, LOST -> {
					voice.nextTalk = this.ticks + SEARCH_EVERY + this.random.nextInt(SEARCH_SPREAD);
					bark(brain, "search");
				}
				case HIDING_SEARCH -> {
					voice.nextTalk = this.ticks + SEARCH_EVERY + this.random.nextInt(SEARCH_SPREAD);
					bark(brain, "hiding_search");
				}
				default -> voice.nextTalk = this.ticks + MUTTER_EVERY;
			}
		}

		if (this.answerAt >= 0 && this.ticks >= this.answerAt) {
			this.answerAt = -1;

			if (quiet) {
				brain(this.answerBy).ifPresent(brain -> bark(brain, "roll_answer"));
			}
		}

		if (this.ticks >= this.rollAt) {
			this.rollAt = this.ticks + ROLL_EVERY + this.random.nextInt(ROLL_SPREAD);

			if (quiet) {
				rollCall(brains);
			}
		}
	}

	/** One enemy calls the roll, another of the same voice answers when it has finished. */
	private void rollCall(List<EnemyBrain> brains) {
		List<EnemyBrain> callers = new ArrayList<>();

		for (EnemyBrain brain : brains) {
			Optional<String> voice = brain.definition().voice();

			if (voice.isPresent() && SoundCatalog.line(voice.get() + ".roll_call").isPresent() && this.ticks >= voice(brain).busyUntil) {
				callers.add(brain);
			}
		}

		if (callers.size() < 2) {
			return;
		}

		EnemyBrain caller = callers.remove(this.random.nextInt(callers.size()));
		String voice = caller.definition().voice().orElseThrow();
		List<EnemyBrain> others = callers.stream().filter(brain -> brain.definition().voice().filter(voice::equals).isPresent()).toList();

		if (others.isEmpty() || !bark(caller, "roll_call")) {
			return;
		}

		this.answerBy = others.get(this.random.nextInt(others.size())).mob().getId();
		this.answerAt = voice(caller).busyUntil + 10;
	}

	private static boolean near(EnemyBrain brain, List<ServerPlayer> players, double range) {
		Vec3 at = brain.mob().position();

		for (ServerPlayer player : players) {
			if (player.position().distanceTo(at) <= range) {
				return true;
			}
		}

		return false;
	}

	// --- The microphone ----------------------------------------------------------------------------------

	/**
	 * A player's microphone is this loud (0–1 over their threshold): a voice noise where they stand, as far as the
	 * loudness carries. Only a player on their feet in the round is heard, and not more often than every
	 * {@value #MIC_EVERY} ticks.
	 */
	public void micLevel(ServerPlayer player, float level) {
		if (!this.playing || !(level > 0.0F) || !this.round.playersAble().contains(player) || Round.ghost(player)) {
			return;
		}

		Integer last = this.micAt.get(player.getUUID());

		if (last != null && this.ticks - last < MIC_EVERY) {
			return;
		}

		this.micAt.put(player.getUUID(), this.ticks);
		this.micNoises++;
		this.round.senses().voice(player, Math.min(1.0F, level));
	}

	// --- Helpers -----------------------------------------------------------------------------------------

	private Voice voice(EnemyBrain brain) {
		return this.voices.computeIfAbsent(brain.mob().getId(), id -> {
			Voice voice = new Voice();
			voice.state = brain.state();
			voice.nextTalk = this.ticks + 60 + this.random.nextInt(MUTTER_SPREAD);
			return voice;
		});
	}

	private Optional<EnemyBrain> brain(int entityId) {
		if (entityId < 0) {
			return Optional.empty();
		}

		for (EnemyBrain brain : this.round.enemies().brains()) {
			if (brain.mob().getId() == entityId) {
				return Optional.of(brain);
			}
		}

		return Optional.empty();
	}

	/** The online players in the pavilion, whatever their role: the watchers hear the round too. */
	private List<ServerPlayer> inside() {
		List<ServerPlayer> players = new ArrayList<>();
		this.round.instance().ifPresent(instance -> {
			for (ServerPlayer player : this.round.connectedPlayers()) {
				if (player.level() == instance.level()) {
					players.add(player);
				}
			}
		});
		return players;
	}
}
