package dev.polnoch.enemy;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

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
 * @param body     its body in the world (stage 15): {@code polnoch:orderly} (by default) or {@code polnoch:shelest}
 * @param lamp     a lamp it carries (stage 15, Доктор Шелест): its beam lights the players and sees into hiding spots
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
		Optional<Lamp> lamp
) {
	/** «Санитар», the enemy of Полигон-0. */
	public static final Identifier ORDERLY = Polnoch.id("orderly");
	/** Доктор Шелест, the host of «Корпус «Белый» (stage 15). */
	public static final Identifier SHELEST = Polnoch.id("shelest");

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
			PolnochCodecs.optional("lamp", Lamp.CODEC).forGetter(EnemyDefinition::lamp)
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
				.range("senses.dark_hearing_multiplier", this.senses.darkHearingMultiplier(), 0, 4);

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
				.range("attacks.hit_respite_seconds", attacks.hitRespiteSeconds(), 0, 30);

		checks.range("shout_radius", this.shoutRadius, 0, 128)
				.range("patrol_pause_seconds", this.patrolPauseSeconds, 0, 60);
		checks.require(this.body.equals(ORDERLY) || this.body.equals(SHELEST), "body", "must be " + ORDERLY + " or " + SHELEST + ", got " + this.body);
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
	 */
	public record Senses(double sightMultiplier, double fieldOfView, double touchRange, double hearingMultiplier, double hearingThreshold,
			double darkHearingMultiplier) {
		public static final Codec<Senses> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Senses>mapCodec(instance -> instance.group(
				PolnochCodecs.field("sight_multiplier", Codec.DOUBLE).forGetter(Senses::sightMultiplier),
				PolnochCodecs.field("field_of_view", Codec.DOUBLE).forGetter(Senses::fieldOfView),
				PolnochCodecs.field("touch_range", Codec.DOUBLE).forGetter(Senses::touchRange),
				PolnochCodecs.field("hearing_multiplier", Codec.DOUBLE).forGetter(Senses::hearingMultiplier),
				PolnochCodecs.field("hearing_threshold", Codec.DOUBLE).forGetter(Senses::hearingThreshold),
				PolnochCodecs.optional("dark_hearing_multiplier", Codec.DOUBLE, 1.0).forGetter(Senses::darkHearingMultiplier)
		).apply(instance, Senses::new)));
	}

	/** Blocks per second. */
	public record Speeds(double patrol, double search, double chase) {
		public static final Codec<Speeds> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Speeds>mapCodec(instance -> instance.group(
				PolnochCodecs.field("patrol", Codec.DOUBLE).forGetter(Speeds::patrol),
				PolnochCodecs.field("search", Codec.DOUBLE).forGetter(Speeds::search),
				PolnochCodecs.field("chase", Codec.DOUBLE).forGetter(Speeds::chase)
		).apply(instance, Speeds::new)));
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
	 */
	public record Attacks(double reach, double windupSeconds, double hitDamagePercent, double hitCooldownSeconds, double grabCooldownSeconds,
			double grabSeconds, double strugglePerPress, double throwSpeed, double throwDamagePercent, double stunSeconds,
			double grabRespiteSeconds, double hitRespiteSeconds) {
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
				PolnochCodecs.optional("hit_respite_seconds", Codec.DOUBLE, 0.0).forGetter(Attacks::hitRespiteSeconds)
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
	 */
	public record Behavior(boolean opensDoors, boolean breaksBoards, boolean searchesHidingSpots, boolean shouts, boolean followsBlood, boolean grabs) {
		public static final Behavior ALL = new Behavior(true, true, true, true, true, true);

		public static final Codec<Behavior> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Behavior>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("opens_doors", Codec.BOOL, true).forGetter(Behavior::opensDoors),
				PolnochCodecs.optional("breaks_boards", Codec.BOOL, true).forGetter(Behavior::breaksBoards),
				PolnochCodecs.optional("searches_hiding_spots", Codec.BOOL, true).forGetter(Behavior::searchesHidingSpots),
				PolnochCodecs.optional("shouts", Codec.BOOL, true).forGetter(Behavior::shouts),
				PolnochCodecs.optional("follows_blood", Codec.BOOL, true).forGetter(Behavior::followsBlood),
				PolnochCodecs.optional("grabs", Codec.BOOL, true).forGetter(Behavior::grabs)
		).apply(instance, Behavior::new)));
	}
}
