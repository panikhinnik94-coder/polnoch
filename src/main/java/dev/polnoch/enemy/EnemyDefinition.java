package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.sound.SoundCatalog;

/**
 * An enemy: content type {@code enemy}, files {@code data/<namespace>/polnoch/enemy/<name>.json}. The file
 * {@code data/polnoch/polnoch/enemy/orderly.json} is «Санитар», {@code polnoch:orderly}. What the enemy perceives, how
 * fast it moves, how it grows suspicious, what it remembers, what it does with doors and hiding spots and how it
 * attacks (docs/BIBLE.md, «Числа врагов»).
 *
 * @param name     lang key of the enemy's name
 * @param senses   sight and hearing
 * @param speeds   blocks per second when patrolling, searching and chasing
 * @param suspicion how a glimpse or a noise turns into alertness
 * @param memory   how long it chases what it no longer sees, searches, and how many hiding spots it checks
 * @param doors    how long it takes to open a door and to break boards off one
 * @param attacks  hit, grab and throw
 * @param behavior what this kind of enemy does at all
 * @param shoutRadius how far the alarm shout carries, blocks
 * @param patrolPauseSeconds how long it stands at each point of its route
 * @param tree     its behavior tree ({@link BehaviorTree}, stage 22): what it does with all that, by default the orderly's
 * @param body     its body in the world (stage 15): {@code polnoch:orderly} (by default), {@code polnoch:shelest}; stage 7 —
 *                 {@code polnoch:brute}, {@code polnoch:listener}, {@code polnoch:crawler}, {@code polnoch:whisperer}
 * @param lamp     a lamp it carries (stage 15, Доктор Шелест): its beam lights the players and sees into hiding spots
 * @param look     how it looks (stage 7): the orderly's dress of a zone ({@link #LOOKS}); a trial may give its own
 * @param steal    what it steals (stage 7, «Шептун»): battery charge, or a thing from a player's pockets
 * @param voice    whose voice it speaks with (stage 10): a speaker of the sound catalog ({@code orderly}, {@code shelest},
 *                 {@code brute}...) — its lines {@code <voice>.<moment>} are what it says when it hears, spots, loses,
 *                 searches; silent by default
 */
public record EnemyDefinition(
		String name,
		Senses senses,
		Speeds speeds,
		Suspicion suspicion,
		Memory memory,
		Doors doors,
		Attacks attacks,
		Behavior behavior,
		double shoutRadius,
		double patrolPauseSeconds,
		Identifier tree,
		Identifier body,
		Optional<Lamp> lamp,
		String look,
		Optional<Steal> steal,
		Optional<String> voice
) {
	/** «Санитар», the enemy of Полигон-0. */
	public static final Identifier ORDERLY = Polnoch.id("orderly");
	/** Доктор Шелест, the host of «Корпус «Белый» (stage 15). */
	public static final Identifier SHELEST = Polnoch.id("shelest");
	/** Stage 7: the enemies of the roster («Рядовые враги» of the Bible). */
	public static final Identifier BRUTE = Polnoch.id("brute");
	public static final Identifier LISTENER = Polnoch.id("listener");
	public static final Identifier CRAWLER = Polnoch.id("crawler");
	public static final Identifier WHISPERER = Polnoch.id("whisperer");
	/**
	 * Stage 8: the bodies of the hosts of stages 16–19 — Кочегар of «Ржавчина», Библиотекарша of «Тишина», Машинист of
	 * «Глубина», Егерь of «Сосны» and his dogs. Their models are ready; their behaviour comes with their zones (Кочегар —
	 * stage 16, Библиотекарша — stage 17).
	 */
	public static final Identifier STOKER = Polnoch.id("stoker");
	public static final Identifier LIBRARIAN = Polnoch.id("librarian");
	public static final Identifier MACHINIST = Polnoch.id("machinist");
	public static final Identifier HUNTSMAN = Polnoch.id("huntsman");
	public static final Identifier HOUND = Polnoch.id("hound");
	/**
	 * The bodies an enemy may have: each is an entity type of its own ({@code PolnochEntities.enemyBody}) and wears the
	 * model of {@code assets/polnoch/bodies/<body>.json} (stage 8).
	 */
	public static final List<Identifier> BODIES = List.of(ORDERLY, SHELEST, BRUTE, LISTENER, CRAWLER, WHISPERER, STOKER, LIBRARIAN, MACHINIST,
			HUNTSMAN, HOUND);
	/**
	 * Stage 7, «облики санитара»: the orderly of each zone dresses as its zone — white (the hospital), a worker (the foundry),
	 * an archivist (the archive), a lineman (the underground), a forester (the settlement).
	 */
	public static final List<String> LOOKS = List.of("white", "rust", "silence", "depth", "pines");
	public static final String DEFAULT_LOOK = "white";

	public static final Codec<EnemyDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<EnemyDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("name", Codec.STRING).forGetter(EnemyDefinition::name),
			PolnochCodecs.field("senses", Senses.CODEC).forGetter(EnemyDefinition::senses),
			PolnochCodecs.field("speeds", Speeds.CODEC).forGetter(EnemyDefinition::speeds),
			PolnochCodecs.field("suspicion", Suspicion.CODEC).forGetter(EnemyDefinition::suspicion),
			PolnochCodecs.field("memory", Memory.CODEC).forGetter(EnemyDefinition::memory),
			PolnochCodecs.field("doors", Doors.CODEC).forGetter(EnemyDefinition::doors),
			PolnochCodecs.field("attacks", Attacks.CODEC).forGetter(EnemyDefinition::attacks),
			PolnochCodecs.optional("behavior", Behavior.CODEC, Behavior.ALL).forGetter(EnemyDefinition::behavior),
			PolnochCodecs.field("shout_radius", Codec.DOUBLE).forGetter(EnemyDefinition::shoutRadius),
			PolnochCodecs.field("patrol_pause_seconds", Codec.DOUBLE).forGetter(EnemyDefinition::patrolPauseSeconds),
			PolnochCodecs.optional("tree", Identifier.CODEC, BehaviorTree.ORDERLY).forGetter(EnemyDefinition::tree),
			PolnochCodecs.optional("body", Identifier.CODEC, ORDERLY).forGetter(EnemyDefinition::body),
			PolnochCodecs.optional("lamp", Lamp.CODEC).forGetter(EnemyDefinition::lamp),
			PolnochCodecs.optional("look", Codec.STRING, DEFAULT_LOOK).forGetter(EnemyDefinition::look),
			PolnochCodecs.optional("steal", Steal.CODEC).forGetter(EnemyDefinition::steal),
			PolnochCodecs.optional("voice", Codec.STRING).forGetter(EnemyDefinition::voice)
	).apply(instance, EnemyDefinition::new)));

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.require(!this.name.isBlank(), "name", "must not be empty");

		checks.range("senses.sight_multiplier", this.senses.sightMultiplier(), 0, 4)
				.range("senses.field_of_view", this.senses.fieldOfView(), 10, 360)
				.range("senses.touch_range", this.senses.touchRange(), 0, 8)
				.range("senses.hearing_multiplier", this.senses.hearingMultiplier(), 0, 4)
				.range("senses.hearing_threshold", this.senses.hearingThreshold(), 0, 1)
				.range("senses.dark_hearing_multiplier", this.senses.darkHearingMultiplier(), 0, 4)
				.range("senses.voice_multiplier", this.senses.voiceMultiplier(), 0, 4);

		checks.range("speeds.patrol", this.speeds.patrol(), 0.1, 20)
				.range("speeds.search", this.speeds.search(), 0.1, 20)
				.range("speeds.chase", this.speeds.chase(), 0.1, 20);

		checks.range("suspicion.alert", this.suspicion.alert(), 0.01, 1)
				.range("suspicion.investigate", this.suspicion.investigate(), 0.01, 1)
				.atMost("suspicion.alert", this.suspicion.alert(), "suspicion.investigate", this.suspicion.investigate())
				.range("suspicion.alert_seconds", this.suspicion.alertSeconds(), 0, 30)
				.range("suspicion.forget_seconds", this.suspicion.forgetSeconds(), 0.5, 120);

		checks.range("memory.chase_seconds", this.memory.chaseSeconds(), 0, 60)
				.range("memory.lose_seconds", this.memory.loseSeconds(), 1, 120)
				.atMost("memory.chase_seconds", this.memory.chaseSeconds(), "memory.lose_seconds", this.memory.loseSeconds())
				.range("memory.search_seconds", this.memory.searchSeconds(), 0, 300)
				.range("memory.search_radius", this.memory.searchRadius(), 1, 64)
				.range("memory.hiding_spots", this.memory.hidingSpots(), 0, 16);

		checks.range("doors.open_seconds", this.doors.openSeconds(), 0, 10)
				.range("doors.break_seconds", this.doors.breakSeconds(), 0, 60);

		Attacks attacks = this.attacks;
		checks.range("attacks.reach", attacks.reach(), 0.5, 6)
				.range("attacks.windup_seconds", attacks.windupSeconds(), 0, 5)
				.range("attacks.hit_damage_percent", attacks.hitDamagePercent(), 0, 100)
				.range("attacks.hit_cooldown_seconds", attacks.hitCooldownSeconds(), 0, 30)
				.range("attacks.grab_cooldown_seconds", attacks.grabCooldownSeconds(), 0, 300)
				.range("attacks.grab_seconds", attacks.grabSeconds(), 0.5, 30)
				.range("attacks.struggle_per_press", attacks.strugglePerPress(), 0.01, 1)
				.range("attacks.throw_speed", attacks.throwSpeed(), 0, 4)
				.range("attacks.throw_damage_percent", attacks.throwDamagePercent(), 0, 100)
				.range("attacks.stun_seconds", attacks.stunSeconds(), 0, 30)
				.range("attacks.grab_respite_seconds", attacks.grabRespiteSeconds(), 0, 120)
				.range("attacks.hit_respite_seconds", attacks.hitRespiteSeconds(), 0, 30)
				.range("attacks.stun_slow_factor", attacks.stunSlowFactor(), 0, 1);

		checks.range("shout_radius", this.shoutRadius, 0, 128)
				.range("patrol_pause_seconds", this.patrolPauseSeconds, 0, 60);
		checks.require(BODIES.contains(this.body), "body", "must be one of " + BODIES + ", got " + this.body);
		checks.require(this.behavior.climbs() == this.body.equals(CRAWLER), "behavior.climbs",
				"a crawler's body climbs and no other does: body " + this.body + ", climbs " + this.behavior.climbs());
		checks.require(LOOKS.contains(this.look), "look", "must be one of " + LOOKS + ", got '" + this.look + "'");
		this.steal.ifPresent(steal -> checks.range("steal.battery_percent", steal.batteryPercent(), 1, 100)
				.range("steal.min_battery_percent", steal.minBatteryPercent(), 0, 100));
		this.voice.ifPresent(voice -> checks.require(SoundCatalog.speaker(voice).map(SoundCatalog.Speaker::positional).orElse(false), "voice",
				"must be a speaker of the sound catalog whose voice has a place, got '" + voice + "'"));
		this.lamp.ifPresent(lamp -> checks.range("lamp.level", lamp.level(), 1, 15)
				.range("lamp.range", lamp.range(), 1, 32)
				.range("lamp.half_angle", lamp.halfAngle(), 5, 80)
				.range("lamp.block_light", lamp.blockLight(), 0, 15));
		return checks.problems();
	}

	/**
	 * A lamp the enemy carries (stage 15): a beam of {@code level} light within {@code half_angle} of where it looks and
	 * {@code range} blocks — the field of light of the round ({@code stealth.LightField}) has it as a cone source, so the
	 * players in it are seen from afar, and a hiding spot it shines into hides nobody from this enemy. {@code block_light}:
	 * the light of the blocks it puts round itself as it goes (what the players see coming; 0 — none).
	 */
	public record Lamp(int level, double range, double halfAngle, int blockLight) {
		public static final Codec<Lamp> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Lamp>mapCodec(instance -> instance.group(
				PolnochCodecs.field("level", Codec.INT).forGetter(Lamp::level),
				PolnochCodecs.field("range", Codec.DOUBLE).forGetter(Lamp::range),
				PolnochCodecs.field("half_angle", Codec.DOUBLE).forGetter(Lamp::halfAngle),
				PolnochCodecs.optional("block_light", Codec.INT, 0).forGetter(Lamp::blockLight)
		).apply(instance, Lamp::new)));
	}

	/**
	 * @param sightMultiplier   × the range at which a player's visibility lets them be seen (24 blocks in full light)
	 * @param fieldOfView       the full angle of the cone of sight, degrees
	 * @param touchRange        anyone in the open this close is noticed whatever the direction, blocks
	 * @param hearingMultiplier × how strongly a noise reaches the enemy
	 * @param hearingThreshold  quieter noises (strength 0–1 where the enemy stands) go unnoticed
	 * @param darkHearingMultiplier × how strongly a noise made in the dark reaches it (stage 15: Доктор Шелест «в темноте
	 *                          идёт на звук»); 1 by default
	 * @param voiceMultiplier   × how strongly a voice reaches it (stage 7: «Слухач» «реагирует на голос»); 1 by default
	 */
	public record Senses(double sightMultiplier, double fieldOfView, double touchRange, double hearingMultiplier, double hearingThreshold,
			double darkHearingMultiplier, double voiceMultiplier) {
		public static final Codec<Senses> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Senses>mapCodec(instance -> instance.group(
				PolnochCodecs.field("sight_multiplier", Codec.DOUBLE).forGetter(Senses::sightMultiplier),
				PolnochCodecs.field("field_of_view", Codec.DOUBLE).forGetter(Senses::fieldOfView),
				PolnochCodecs.field("touch_range", Codec.DOUBLE).forGetter(Senses::touchRange),
				PolnochCodecs.field("hearing_multiplier", Codec.DOUBLE).forGetter(Senses::hearingMultiplier),
				PolnochCodecs.field("hearing_threshold", Codec.DOUBLE).forGetter(Senses::hearingThreshold),
				PolnochCodecs.optional("dark_hearing_multiplier", Codec.DOUBLE, 1.0).forGetter(Senses::darkHearingMultiplier),
				PolnochCodecs.optional("voice_multiplier", Codec.DOUBLE, 1.0).forGetter(Senses::voiceMultiplier)
		).apply(instance, Senses::new)));

		/** The same senses with sight and hearing multiplied (stage 7: the difficulty of a round). */
		public Senses scaled(double sight, double hearing) {
			return new Senses(this.sightMultiplier * sight, this.fieldOfView, this.touchRange, this.hearingMultiplier * hearing, this.hearingThreshold,
					this.darkHearingMultiplier, this.voiceMultiplier);
		}
	}

	/** Blocks per second. */
	public record Speeds(double patrol, double search, double chase) {
		public static final Codec<Speeds> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Speeds>mapCodec(instance -> instance.group(
				PolnochCodecs.field("patrol", Codec.DOUBLE).forGetter(Speeds::patrol),
				PolnochCodecs.field("search", Codec.DOUBLE).forGetter(Speeds::search),
				PolnochCodecs.field("chase", Codec.DOUBLE).forGetter(Speeds::chase)
		).apply(instance, Speeds::new)));

		/** Every speed times {@code factor} (stage 7: the difficulty of a round). */
		public Speeds scaled(double factor) {
			return new Speeds(this.patrol * factor, this.search * factor, this.chase * factor);
		}
	}

	/**
	 * @param alert         suspicion (0–1) at which a patrolling enemy stops and turns to look
	 * @param investigate   suspicion at which it goes to see what it was
	 * @param alertSeconds  how long it stands and looks before deciding
	 * @param forgetSeconds a full glimpse fades in this long when nothing new comes
	 */
	public record Suspicion(double alert, double investigate, double alertSeconds, double forgetSeconds) {
		public static final Codec<Suspicion> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Suspicion>mapCodec(instance -> instance.group(
				PolnochCodecs.field("alert", Codec.DOUBLE).forGetter(Suspicion::alert),
				PolnochCodecs.field("investigate", Codec.DOUBLE).forGetter(Suspicion::investigate),
				PolnochCodecs.field("alert_seconds", Codec.DOUBLE).forGetter(Suspicion::alertSeconds),
				PolnochCodecs.field("forget_seconds", Codec.DOUBLE).forGetter(Suspicion::forgetSeconds)
		).apply(instance, Suspicion::new)));
	}

	/**
	 * @param chaseSeconds  out of sight this long, a chase becomes a hunt for the last known place («потеря цели»)
	 * @param loseSeconds   out of sight and unheard this long, the target is lost for good
	 * @param searchSeconds how long an area is searched
	 * @param searchRadius  how far from the last known place it looks, blocks
	 * @param hidingSpots   how many hiding spots it checks after losing a target
	 */
	public record Memory(double chaseSeconds, double loseSeconds, double searchSeconds, double searchRadius, int hidingSpots) {
		public static final Codec<Memory> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Memory>mapCodec(instance -> instance.group(
				PolnochCodecs.field("chase_seconds", Codec.DOUBLE).forGetter(Memory::chaseSeconds),
				PolnochCodecs.field("lose_seconds", Codec.DOUBLE).forGetter(Memory::loseSeconds),
				PolnochCodecs.field("search_seconds", Codec.DOUBLE).forGetter(Memory::searchSeconds),
				PolnochCodecs.field("search_radius", Codec.DOUBLE).forGetter(Memory::searchRadius),
				PolnochCodecs.field("hiding_spots", Codec.INT).forGetter(Memory::hidingSpots)
		).apply(instance, Memory::new)));
	}

	/**
	 * @param openSeconds  opening a closed door when nothing hurries it (when it hunts, it bursts through at once)
	 * @param breakSeconds tearing the boards off a boarded door while hunting
	 */
	public record Doors(double openSeconds, double breakSeconds) {
		public static final Codec<Doors> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Doors>mapCodec(instance -> instance.group(
				PolnochCodecs.field("open_seconds", Codec.DOUBLE).forGetter(Doors::openSeconds),
				PolnochCodecs.field("break_seconds", Codec.DOUBLE).forGetter(Doors::breakSeconds)
		).apply(instance, Doors::new)));
	}

	/**
	 * @param reach              how close the target must be, blocks between the enemy and the player's body
	 * @param windupSeconds      the swing before a hit or a grab lands (a player who steps back in time is missed)
	 * @param hitDamagePercent   a hit takes this share of full health
	 * @param hitCooldownSeconds pause between hits
	 * @param grabCooldownSeconds pause between grabs (the first contact is a grab, then hits until it is ready again)
	 * @param grabSeconds        how long a grabbed player has to break free before being thrown
	 * @param strugglePerPress   each press of the jump key frees this share
	 * @param throwSpeed         a thrown player flies away at this speed, blocks per tick
	 * @param throwDamagePercent the throw takes this share of full health
	 * @param stunSeconds        a player who broke free leaves the enemy stunned this long
	 * @param grabRespiteSeconds after a grab ends (free or thrown) no enemy grabs that player again this long (0 — no
	 *                           respite): several enemies do not hold a player in turns
	 * @param hitRespiteSeconds  after a hit lands or a grab ends no enemy hits that player this long: a player among
	 *                           several enemies takes the hits one at a time
	 * @param stunSlowFactor     stage 7, «Громила»: a stun does not stop it, only slows it to this share of its speed and
	 *                           makes it let go of whoever it holds; 0 (by default) — a stun stops it
	 */
	public record Attacks(double reach, double windupSeconds, double hitDamagePercent, double hitCooldownSeconds, double grabCooldownSeconds,
			double grabSeconds, double strugglePerPress, double throwSpeed, double throwDamagePercent, double stunSeconds,
			double grabRespiteSeconds, double hitRespiteSeconds, double stunSlowFactor) {
		public static final Codec<Attacks> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Attacks>mapCodec(instance -> instance.group(
				PolnochCodecs.field("reach", Codec.DOUBLE).forGetter(Attacks::reach),
				PolnochCodecs.field("windup_seconds", Codec.DOUBLE).forGetter(Attacks::windupSeconds),
				PolnochCodecs.field("hit_damage_percent", Codec.DOUBLE).forGetter(Attacks::hitDamagePercent),
				PolnochCodecs.field("hit_cooldown_seconds", Codec.DOUBLE).forGetter(Attacks::hitCooldownSeconds),
				PolnochCodecs.field("grab_cooldown_seconds", Codec.DOUBLE).forGetter(Attacks::grabCooldownSeconds),
				PolnochCodecs.field("grab_seconds", Codec.DOUBLE).forGetter(Attacks::grabSeconds),
				PolnochCodecs.field("struggle_per_press", Codec.DOUBLE).forGetter(Attacks::strugglePerPress),
				PolnochCodecs.field("throw_speed", Codec.DOUBLE).forGetter(Attacks::throwSpeed),
				PolnochCodecs.field("throw_damage_percent", Codec.DOUBLE).forGetter(Attacks::throwDamagePercent),
				PolnochCodecs.field("stun_seconds", Codec.DOUBLE).forGetter(Attacks::stunSeconds),
				PolnochCodecs.optional("grab_respite_seconds", Codec.DOUBLE, 0.0).forGetter(Attacks::grabRespiteSeconds),
				PolnochCodecs.optional("hit_respite_seconds", Codec.DOUBLE, 0.0).forGetter(Attacks::hitRespiteSeconds),
				PolnochCodecs.optional("stun_slow_factor", Codec.DOUBLE, 0.0).forGetter(Attacks::stunSlowFactor)
		).apply(instance, Attacks::new)));
	}

	/**
	 * What this kind of enemy does at all (every field defaults to {@code true}).
	 *
	 * @param opensDoors         opens closed doors (else they are walls to it)
	 * @param breaksBoards       tears the boards off boarded doors while hunting
	 * @param searchesHidingSpots checks lockers, crates, beds and niches near where it lost a target
	 * @param shouts             raises the alarm for other enemies when it spots someone
	 * @param followsBlood       follows fresh blood drops of a wounded player
	 * @param grabs              grabs (and throws) instead of only hitting
	 * @param wide               stage 7, «Громила»: too broad for a passage one block wide — a single door is a wall to it
	 * @param breaksHidingSpots  stage 7, «Громила»: smashes a locker or a crate it checks; whoever is inside is found
	 * @param climbs             stage 7, «Ползун»: crawls over floors, walls and ceilings and through the ducts, by its own ways
	 * @param drags              stage 7, «Ползун»: drags a player it grabbed away into its duct instead of throwing them
	 * @param hearsPipes         stage 16, «Кочегар»: hears a knock on a pipe ({@code NoiseKind.PIPE}) wherever it is — «удар
	 *                           по трубе слышен ему по всей сети»
	 * @param embers             stage 16, «Кочегар»: its red-hot poker leaves burning embers on the floor behind it
	 * @param hearsSilence       stage 17, «Библиотекарша»: the full scale of silence calls it to the noise from anywhere on the
	 *                           map; while all is quiet it wanders slowly, the louder it is the faster; it hushes whoever is
	 *                           near
	 */
	public record Behavior(boolean opensDoors, boolean breaksBoards, boolean searchesHidingSpots, boolean shouts, boolean followsBlood, boolean grabs,
			boolean wide, boolean breaksHidingSpots, boolean climbs, boolean drags, boolean hearsPipes, boolean embers, boolean hearsSilence) {
		public static final Behavior ALL = new Behavior(true, true, true, true, true, true, false, false, false, false, false, false, false);

		public static final Codec<Behavior> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Behavior>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("opens_doors", Codec.BOOL, true).forGetter(Behavior::opensDoors),
				PolnochCodecs.optional("breaks_boards", Codec.BOOL, true).forGetter(Behavior::breaksBoards),
				PolnochCodecs.optional("searches_hiding_spots", Codec.BOOL, true).forGetter(Behavior::searchesHidingSpots),
				PolnochCodecs.optional("shouts", Codec.BOOL, true).forGetter(Behavior::shouts),
				PolnochCodecs.optional("follows_blood", Codec.BOOL, true).forGetter(Behavior::followsBlood),
				PolnochCodecs.optional("grabs", Codec.BOOL, true).forGetter(Behavior::grabs),
				PolnochCodecs.optional("wide", Codec.BOOL, false).forGetter(Behavior::wide),
				PolnochCodecs.optional("breaks_hiding_spots", Codec.BOOL, false).forGetter(Behavior::breaksHidingSpots),
				PolnochCodecs.optional("climbs", Codec.BOOL, false).forGetter(Behavior::climbs),
				PolnochCodecs.optional("drags", Codec.BOOL, false).forGetter(Behavior::drags),
				PolnochCodecs.optional("hears_pipes", Codec.BOOL, false).forGetter(Behavior::hearsPipes),
				PolnochCodecs.optional("embers", Codec.BOOL, false).forGetter(Behavior::embers),
				PolnochCodecs.optional("hears_silence", Codec.BOOL, false).forGetter(Behavior::hearsSilence)
		).apply(instance, Behavior::new)));
	}

	/**
	 * What «Шептун» takes from a player who is alone (stage 7): {@code battery_percent} of the night vision battery while it
	 * has more than {@code min_battery_percent}; otherwise one thing from the pockets.
	 */
	public record Steal(double batteryPercent, double minBatteryPercent) {
		public static final Codec<Steal> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Steal>mapCodec(instance -> instance.group(
				PolnochCodecs.field("battery_percent", Codec.DOUBLE).forGetter(Steal::batteryPercent),
				PolnochCodecs.optional("min_battery_percent", Codec.DOUBLE, 15.0).forGetter(Steal::minBatteryPercent)
		).apply(instance, Steal::new)));
	}

	/**
	 * This enemy for a round of a difficulty (stage 7): its speeds times {@code speed}, its sight and hearing times
	 * {@code sight} and {@code hearing}. Everything else is its file's.
	 */
	public EnemyDefinition scaled(double speed, double sight, double hearing) {
		if (speed == 1.0 && sight == 1.0 && hearing == 1.0) {
			return this;
		}

		return new EnemyDefinition(this.name, this.senses.scaled(sight, hearing), this.speeds.scaled(speed), this.suspicion, this.memory, this.doors,
				this.attacks, this.behavior, this.shoutRadius, this.patrolPauseSeconds, this.tree, this.body, this.lamp, this.look, this.steal,
				this.voice);
	}
}
