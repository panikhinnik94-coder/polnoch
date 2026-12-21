package dev.polnoch.data.balance;

import java.util.List;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * Starting balance numbers ("Стартовые числа баланса" in docs/BIBLE.md).
 * The mod ships them in {@code data/polnoch/polnoch/balance/default.json}; a data pack can
 * override that file. Final tuning happens at stage 21.
 */
public record BalanceDefinition(
		Players players,
		Enemies enemies,
		TrialMinutes trialMinutes,
		Stamina stamina,
		NoiseRadius noiseRadius,
		Visibility visibility,
		NightVision nightVision,
		Downed downed,
		HidingSearch hidingSearch,
		RatingS ratingS,
		Health health,
		Moves moves,
		Doors doors,
		Pings pings,
		Stealth stealth,
		Gear gear
) {
	/** The balance used by trials unless a trial names another one. */
	public static final Identifier DEFAULT_ID = Polnoch.id("default");

	public static final Codec<BalanceDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<BalanceDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("players", Players.CODEC).forGetter(BalanceDefinition::players),
			PolnochCodecs.field("enemies", Enemies.CODEC).forGetter(BalanceDefinition::enemies),
			PolnochCodecs.field("trial_minutes", TrialMinutes.CODEC).forGetter(BalanceDefinition::trialMinutes),
			PolnochCodecs.field("stamina", Stamina.CODEC).forGetter(BalanceDefinition::stamina),
			PolnochCodecs.field("noise_radius", NoiseRadius.CODEC).forGetter(BalanceDefinition::noiseRadius),
			PolnochCodecs.field("visibility", Visibility.CODEC).forGetter(BalanceDefinition::visibility),
			PolnochCodecs.field("night_vision", NightVision.CODEC).forGetter(BalanceDefinition::nightVision),
			PolnochCodecs.field("downed", Downed.CODEC).forGetter(BalanceDefinition::downed),
			PolnochCodecs.field("hiding_search", HidingSearch.CODEC).forGetter(BalanceDefinition::hidingSearch),
			PolnochCodecs.field("rating_s", RatingS.CODEC).forGetter(BalanceDefinition::ratingS),
			PolnochCodecs.field("health", Health.CODEC).forGetter(BalanceDefinition::health),
			PolnochCodecs.field("moves", Moves.CODEC).forGetter(BalanceDefinition::moves),
			PolnochCodecs.field("doors", Doors.CODEC).forGetter(BalanceDefinition::doors),
			PolnochCodecs.field("pings", Pings.CODEC).forGetter(BalanceDefinition::pings),
			PolnochCodecs.field("stealth", Stealth.CODEC).forGetter(BalanceDefinition::stealth),
			PolnochCodecs.field("gear", Gear.CODEC).forGetter(BalanceDefinition::gear)
	).apply(instance, BalanceDefinition::new)));

	/** Enemies at the start of a trial for the given number of players. */
	public int enemiesFor(int playerCount) {
		return this.enemies.base() + this.enemies.perPlayer() * playerCount;
	}

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();

		checks.range("players.min", this.players.min(), 1, 16)
				.range("players.max", this.players.max(), 1, 16)
				.atMost("players.min", this.players.min(), "players.max", this.players.max());

		checks.range("enemies.base", this.enemies.base(), 0, 64)
				.range("enemies.per_player", this.enemies.perPlayer(), 0, 16)
				.range("enemies.host_appears_at_stage", this.enemies.hostAppearsAtStage(), 1, 16);

		checks.positive("trial_minutes.target_min", this.trialMinutes.targetMin())
				.atMost("trial_minutes.target_min", this.trialMinutes.targetMin(), "trial_minutes.target_max", this.trialMinutes.targetMax())
				.atMost("trial_minutes.target_max", this.trialMinutes.targetMax(), "trial_minutes.limit", this.trialMinutes.limit());

		checks.positive("stamina.sprint_seconds", this.stamina.sprintSeconds())
				.positive("stamina.full_recovery_seconds", this.stamina.fullRecoverySeconds())
				.range("stamina.recovery_delay_seconds", this.stamina.recoveryDelaySeconds(), 0, 10)
				.range("stamina.sprint_again_percent", this.stamina.sprintAgainPercent(), 0, 100)
				.range("stamina.vault_cost_percent", this.stamina.vaultCostPercent(), 0, 100)
				.range("stamina.slide_cost_percent", this.stamina.slideCostPercent(), 0, 100);

		NoiseRadius noise = this.noiseRadius;
		checks.range("noise_radius.crouch_step", noise.crouchStep(), 0, 128)
				.range("noise_radius.walk", noise.walk(), 0, 128)
				.range("noise_radius.run", noise.run(), 0, 128)
				.range("noise_radius.landing", noise.landing(), 0, 128)
				.range("noise_radius.door", noise.door(), 0, 128)
				.range("noise_radius.door_slam", noise.doorSlam(), 0, 128)
				.range("noise_radius.glass_underfoot", noise.glassUnderfoot(), 0, 128)
				.range("noise_radius.thrown_item", noise.thrownItem(), 0, 128)
				.range("noise_radius.voice_min", noise.voiceMin(), 0, 128)
				.range("noise_radius.voice_max", noise.voiceMax(), 0, 128)
				.range("noise_radius.creak", noise.creak(), 0, 128)
				.range("noise_radius.drawer", noise.drawer(), 0, 128)
				.range("noise_radius.stacks", noise.stacks(), 0, 128)
				.range("noise_radius.collapse", noise.collapse(), 0, 128)
				.range("noise_radius.post", noise.post(), 0, 128)
				.atMost("noise_radius.voice_min", noise.voiceMin(), "noise_radius.voice_max", noise.voiceMax());

		Visibility visibility = this.visibility;
		checks.positive("visibility.range_full_light", visibility.rangeFullLight())
				.range("visibility.full_light_level", visibility.fullLightLevel(), 0, 15)
				.range("visibility.dark_light_threshold", visibility.darkLightThreshold(), 0, 15)
				.lessThan("visibility.dark_light_threshold", visibility.darkLightThreshold(), "visibility.full_light_level", visibility.fullLightLevel())
				.range("visibility.dark_multiplier", visibility.darkMultiplier(), 0, 1)
				.range("visibility.crouch_multiplier", visibility.crouchMultiplier(), 0, 1)
				.range("visibility.cover_multiplier", visibility.coverMultiplier(), 0, 1)
				.positive("visibility.full_detection_seconds", visibility.fullDetectionSeconds());

		checks.positive("night_vision.full_charge_seconds", this.nightVision.fullChargeSeconds())
				.range("night_vision.battery_restore_percent", this.nightVision.batteryRestorePercent(), 1, 100)
				.range("night_vision.flicker_below_percent", this.nightVision.flickerBelowPercent(), 0, 100);

		checks.positive("downed.revive_window_seconds", this.downed.reviveWindowSeconds())
				.positive("downed.revive_duration_seconds", this.downed.reviveDurationSeconds())
				.lessThan("downed.revive_duration_seconds", this.downed.reviveDurationSeconds(), "downed.revive_window_seconds", this.downed.reviveWindowSeconds())
				.range("downed.health_after_revive_percent", this.downed.healthAfterRevivePercent(), 1, 100)
				.range("downed.revive_range", this.downed.reviveRange(), 1, 8);

		Health health = this.health;
		checks.range("health.wounded_below_percent", health.woundedBelowPercent(), 1, 100)
				.range("health.badly_wounded_below_percent", health.badlyWoundedBelowPercent(), 1, 100)
				.lessThan("health.badly_wounded_below_percent", health.badlyWoundedBelowPercent(), "health.wounded_below_percent", health.woundedBelowPercent())
				.range("health.wounded_slowdown_percent", health.woundedSlowdownPercent(), 0, 90)
				.range("health.badly_wounded_slowdown_percent", health.badlyWoundedSlowdownPercent(), 0, 90)
				.positive("health.blood_wounded_seconds", health.bloodWoundedSeconds())
				.positive("health.blood_badly_wounded_seconds", health.bloodBadlyWoundedSeconds());

		Moves moves = this.moves;
		checks.range("moves.vault_seconds", moves.vaultSeconds(), 0.2, 3)
				.range("moves.vault_max_height", moves.vaultMaxHeight(), 0.5, 2.5)
				.range("moves.slide_seconds", moves.slideSeconds(), 0.2, 3)
				.range("moves.slide_speed", moves.slideSpeed(), 1, 20);

		Doors doors = this.doors;
		checks.range("doors.open_seconds", doors.openSeconds(), 0.1, 10)
				.range("doors.close_seconds", doors.closeSeconds(), 0.1, 10)
				.range("doors.ajar_percent", doors.ajarPercent(), 1, 99)
				.range("doors.unlock_seconds", doors.unlockSeconds(), 0.1, 10)
				.range("doors.unboard_seconds", doors.unboardSeconds(), 0.1, 30);

		checks.range("pings.lifetime_seconds", this.pings.lifetimeSeconds(), 1, 120)
				.range("pings.range", this.pings.range(), 8, 256);

		Stealth stealth = this.stealth;
		checks.range("stealth.still_multiplier", stealth.stillMultiplier(), 0, 1)
				.range("stealth.sprint_multiplier", stealth.sprintMultiplier(), 1, 4)
				.range("stealth.step_blocks", stealth.stepBlocks(), 0.5, 8)
				.range("stealth.floors.carpet", stealth.carpetMultiplier(), 0, 4)
				.range("stealth.floors.linoleum", stealth.linoleumMultiplier(), 0, 4)
				.range("stealth.floors.tile", stealth.tileMultiplier(), 0, 4)
				.range("stealth.floors.metal", stealth.metalMultiplier(), 0, 4)
				.range("stealth.floors.glass", stealth.glassMultiplier(), 0, 4)
				.range("stealth.floors.water", stealth.waterMultiplier(), 0, 4)
				.range("stealth.wall_cost", stealth.wallCost(), 0, 64)
				.range("stealth.door_cost", stealth.doorCost(), 0, 64)
				.range("stealth.hide_seconds", stealth.hideSeconds(), 0.1, 10)
				.range("stealth.hold_breath_seconds", stealth.holdBreathSeconds(), 1, 60)
				.range("stealth.breath_recovery_seconds", stealth.breathRecoverySeconds(), 1, 60)
				.range("stealth.heartbeat_range", stealth.heartbeatRange(), 1, 64)
				.range("stealth.throw_speed", stealth.throwSpeed(), 0.2, 4)
				.range("stealth.tripwire_disarm_seconds", stealth.tripwireDisarmSeconds(), 0.05, 60);

		Gear gear = this.gear;
		checks.range("gear.consumable_slots", gear.consumableSlots(), 1, 4)
				.range("gear.lockpick.pins", gear.lockpick().pins(), 1, 8)
				.range("gear.lockpick.zone", gear.lockpick().zone(), 0.02, 0.9)
				.range("gear.lockpick.sweep_seconds", gear.lockpick().sweepSeconds(), 0.2, 10)
				.range("gear.lockpick.mistakes", gear.lockpick().mistakes(), 1, 10)
				.range("gear.lockpick.noise", gear.lockpick().noise(), 0, 64)
				.range("gear.lockpick.range", gear.lockpick().range(), 1, 6)
				.range("gear.pickup_range", gear.pickupRange(), 0.5, 4);

		checks.range("hiding_search.base_find_chance", this.hidingSearch.baseFindChance(), 0, 1)
				.range("hiding_search.seen_entering_bonus", this.hidingSearch.seenEnteringBonus(), 0, 1)
				.range("hiding_search.hold_breath_find_chance", this.hidingSearch.holdBreathFindChance(), 0, 1)
				.atMost("hiding_search.hold_breath_find_chance", this.hidingSearch.holdBreathFindChance(), "hiding_search.base_find_chance", this.hidingSearch.baseFindChance());

		checks.positive("rating_s.max_minutes", this.ratingS.maxMinutes())
				.atMost("rating_s.max_minutes", this.ratingS.maxMinutes(), "trial_minutes.limit", this.trialMinutes.limit())
				.range("rating_s.max_detections", this.ratingS.maxDetections(), 0, 1000);

		return checks.problems();
	}

	/** Players per trial: 1–4. */
	public record Players(int min, int max) {
		public static final Codec<Players> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Players>mapCodec(instance -> instance.group(
				PolnochCodecs.field("min", Codec.INT).forGetter(Players::min),
				PolnochCodecs.field("max", Codec.INT).forGetter(Players::max)
		).apply(instance, Players::new)));
	}

	/** Enemies at the start: base + per_player × players; the host appears at the given trial stage. */
	public record Enemies(int base, int perPlayer, int hostAppearsAtStage) {
		public static final Codec<Enemies> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Enemies>mapCodec(instance -> instance.group(
				PolnochCodecs.field("base", Codec.INT).forGetter(Enemies::base),
				PolnochCodecs.field("per_player", Codec.INT).forGetter(Enemies::perPlayer),
				PolnochCodecs.field("host_appears_at_stage", Codec.INT).forGetter(Enemies::hostAppearsAtStage)
		).apply(instance, Enemies::new)));
	}

	/** Trial length: target range and hard limit, in minutes. */
	public record TrialMinutes(double targetMin, double targetMax, double limit) {
		public static final Codec<TrialMinutes> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<TrialMinutes>mapCodec(instance -> instance.group(
				PolnochCodecs.field("target_min", Codec.DOUBLE).forGetter(TrialMinutes::targetMin),
				PolnochCodecs.field("target_max", Codec.DOUBLE).forGetter(TrialMinutes::targetMax),
				PolnochCodecs.field("limit", Codec.DOUBLE).forGetter(TrialMinutes::limit)
		).apply(instance, TrialMinutes::new)));
	}

	/**
	 * Sprint stamina: a full bar lasts sprint_seconds of running and refills in full_recovery_seconds, starting
	 * recovery_delay_seconds after the sprint stops. An empty bar locks sprinting until it is back at
	 * sprint_again_percent. A vault and a slide cost a share of the bar. Since v0.6.1 (Issue #20: jumping along on the run
	 * outran everyone) a jump costs it too — jump_cost_percent standing, run_jump_cost_percent on the run (as much as a
	 * slide) — and the landing of a running jump slows the legs by stumble_percent for stumble_seconds.
	 */
	public record Stamina(double sprintSeconds, double fullRecoverySeconds, double recoveryDelaySeconds, int sprintAgainPercent,
			int vaultCostPercent, int slideCostPercent, int jumpCostPercent, int runJumpCostPercent, double stumbleSeconds,
			int stumblePercent) {
		/** v0.6.1: what a jump costs when a balance file does not say. */
		public static final int JUMP_COST = 5;
		public static final int RUN_JUMP_COST = 25;
		public static final double STUMBLE_SECONDS = 0.5;
		public static final int STUMBLE = 40;

		public static final Codec<Stamina> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Stamina>mapCodec(instance -> instance.group(
				PolnochCodecs.field("sprint_seconds", Codec.DOUBLE).forGetter(Stamina::sprintSeconds),
				PolnochCodecs.field("full_recovery_seconds", Codec.DOUBLE).forGetter(Stamina::fullRecoverySeconds),
				PolnochCodecs.field("recovery_delay_seconds", Codec.DOUBLE).forGetter(Stamina::recoveryDelaySeconds),
				PolnochCodecs.field("sprint_again_percent", Codec.INT).forGetter(Stamina::sprintAgainPercent),
				PolnochCodecs.field("vault_cost_percent", Codec.INT).forGetter(Stamina::vaultCostPercent),
				PolnochCodecs.field("slide_cost_percent", Codec.INT).forGetter(Stamina::slideCostPercent),
				PolnochCodecs.optional("jump_cost_percent", Codec.INT, JUMP_COST).forGetter(Stamina::jumpCostPercent),
				PolnochCodecs.optional("run_jump_cost_percent", Codec.INT, RUN_JUMP_COST).forGetter(Stamina::runJumpCostPercent),
				PolnochCodecs.optional("stumble_seconds", Codec.DOUBLE, STUMBLE_SECONDS).forGetter(Stamina::stumbleSeconds),
				PolnochCodecs.optional("stumble_percent", Codec.INT, STUMBLE).forGetter(Stamina::stumblePercent)
		).apply(instance, Stamina::new)));
	}

	/** How far each sound carries, in blocks. Voice scales between voice_min and voice_max with loudness. */
	public record NoiseRadius(double crouchStep, double walk, double run, double landing, double door, double doorSlam,
			double glassUnderfoot, double thrownItem, double voiceMin, double voiceMax, double ivStand, double gurney, double winch, double breaker,
			Zones zones) {
		/** Stage 15: the noises of the hospital's things, when a balance file does not give its own. */
		public static final double IV_STAND = 16;
		public static final double GURNEY = 8;
		public static final double WINCH = 14;
		public static final double BREAKER = 8;
		/** Stage 16: a knock on a pipe (around it; the Stoker hears it through the pipes anywhere), a bucket of coal. */
		public static final double PIPE = 8;
		public static final double BUCKET = 10;
		/**
		 * Stage 17: a creaky board under an upright step (creeping: half of it), a drawer of the catalogue slammed for nothing,
		 * a carriage of the mobile stacks rolling, a rack coming down, a capsule of the pneumatic post going.
		 */
		public static final double CREAK = 12;
		public static final double DRAWER = 10;
		public static final double STACKS = 18;
		public static final double COLLAPSE = 24;
		public static final double POST = 24;

		/**
		 * The noises of the things of the zones since stage 16, in the same object of the file: a record codec takes sixteen
		 * fields at most, so they are a group of their own.
		 */
		public record Zones(double pipe, double bucket, double creak, double drawer, double stacks, double collapse, double post) {
			public static final MapCodec<Zones> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
					PolnochCodecs.optional("pipe", Codec.DOUBLE, PIPE).forGetter(Zones::pipe),
					PolnochCodecs.optional("bucket", Codec.DOUBLE, BUCKET).forGetter(Zones::bucket),
					PolnochCodecs.optional("creak", Codec.DOUBLE, CREAK).forGetter(Zones::creak),
					PolnochCodecs.optional("drawer", Codec.DOUBLE, DRAWER).forGetter(Zones::drawer),
					PolnochCodecs.optional("stacks", Codec.DOUBLE, STACKS).forGetter(Zones::stacks),
					PolnochCodecs.optional("collapse", Codec.DOUBLE, COLLAPSE).forGetter(Zones::collapse),
					PolnochCodecs.optional("post", Codec.DOUBLE, POST).forGetter(Zones::post)
			).apply(instance, Zones::new));
		}

		public double pipe() {
			return this.zones.pipe();
		}

		public double bucket() {
			return this.zones.bucket();
		}

		public double creak() {
			return this.zones.creak();
		}

		public double drawer() {
			return this.zones.drawer();
		}

		public double stacks() {
			return this.zones.stacks();
		}

		public double collapse() {
			return this.zones.collapse();
		}

		public double post() {
			return this.zones.post();
		}

		public static final Codec<NoiseRadius> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<NoiseRadius>mapCodec(instance -> instance.group(
				PolnochCodecs.field("crouch_step", Codec.DOUBLE).forGetter(NoiseRadius::crouchStep),
				PolnochCodecs.field("walk", Codec.DOUBLE).forGetter(NoiseRadius::walk),
				PolnochCodecs.field("run", Codec.DOUBLE).forGetter(NoiseRadius::run),
				PolnochCodecs.field("landing", Codec.DOUBLE).forGetter(NoiseRadius::landing),
				PolnochCodecs.field("door", Codec.DOUBLE).forGetter(NoiseRadius::door),
				PolnochCodecs.field("door_slam", Codec.DOUBLE).forGetter(NoiseRadius::doorSlam),
				PolnochCodecs.field("glass_underfoot", Codec.DOUBLE).forGetter(NoiseRadius::glassUnderfoot),
				PolnochCodecs.field("thrown_item", Codec.DOUBLE).forGetter(NoiseRadius::thrownItem),
				PolnochCodecs.field("voice_min", Codec.DOUBLE).forGetter(NoiseRadius::voiceMin),
				PolnochCodecs.field("voice_max", Codec.DOUBLE).forGetter(NoiseRadius::voiceMax),
				PolnochCodecs.optional("iv_stand", Codec.DOUBLE, IV_STAND).forGetter(NoiseRadius::ivStand),
				PolnochCodecs.optional("gurney", Codec.DOUBLE, GURNEY).forGetter(NoiseRadius::gurney),
				PolnochCodecs.optional("winch", Codec.DOUBLE, WINCH).forGetter(NoiseRadius::winch),
				PolnochCodecs.optional("breaker", Codec.DOUBLE, BREAKER).forGetter(NoiseRadius::breaker),
				Zones.MAP_CODEC.forGetter(NoiseRadius::zones)
		).apply(instance, NoiseRadius::new)));
	}

	/**
	 * How far enemies see a player: range_full_light at light full_light_level, multiplied in darkness
	 * (light ≤ dark_light_threshold), crouching and cover. Full detection after full_detection_seconds of line of sight.
	 */
	public record Visibility(double rangeFullLight, int fullLightLevel, double darkMultiplier, int darkLightThreshold,
			double crouchMultiplier, double coverMultiplier, double fullDetectionSeconds) {
		public static final Codec<Visibility> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Visibility>mapCodec(instance -> instance.group(
				PolnochCodecs.field("range_full_light", Codec.DOUBLE).forGetter(Visibility::rangeFullLight),
				PolnochCodecs.field("full_light_level", Codec.INT).forGetter(Visibility::fullLightLevel),
				PolnochCodecs.field("dark_multiplier", Codec.DOUBLE).forGetter(Visibility::darkMultiplier),
				PolnochCodecs.field("dark_light_threshold", Codec.INT).forGetter(Visibility::darkLightThreshold),
				PolnochCodecs.field("crouch_multiplier", Codec.DOUBLE).forGetter(Visibility::crouchMultiplier),
				PolnochCodecs.field("cover_multiplier", Codec.DOUBLE).forGetter(Visibility::coverMultiplier),
				PolnochCodecs.field("full_detection_seconds", Codec.DOUBLE).forGetter(Visibility::fullDetectionSeconds)
		).apply(instance, Visibility::new)));
	}

	/** Night vision device "Филин": battery life, battery pickup, flicker threshold. */
	public record NightVision(double fullChargeSeconds, int batteryRestorePercent, int flickerBelowPercent) {
		public static final Codec<NightVision> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<NightVision>mapCodec(instance -> instance.group(
				PolnochCodecs.field("full_charge_seconds", Codec.DOUBLE).forGetter(NightVision::fullChargeSeconds),
				PolnochCodecs.field("battery_restore_percent", Codec.INT).forGetter(NightVision::batteryRestorePercent),
				PolnochCodecs.field("flicker_below_percent", Codec.INT).forGetter(NightVision::flickerBelowPercent)
		).apply(instance, NightVision::new)));
	}

	/** Unconscious state: time to be revived, revive duration, health after revive, how close the helper must stay. */
	public record Downed(double reviveWindowSeconds, double reviveDurationSeconds, int healthAfterRevivePercent, double reviveRange) {
		public static final Codec<Downed> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Downed>mapCodec(instance -> instance.group(
				PolnochCodecs.field("revive_window_seconds", Codec.DOUBLE).forGetter(Downed::reviveWindowSeconds),
				PolnochCodecs.field("revive_duration_seconds", Codec.DOUBLE).forGetter(Downed::reviveDurationSeconds),
				PolnochCodecs.field("health_after_revive_percent", Codec.INT).forGetter(Downed::healthAfterRevivePercent),
				PolnochCodecs.field("revive_range", Codec.DOUBLE).forGetter(Downed::reviveRange)
		).apply(instance, Downed::new)));
	}

	/** Chance that an enemy finds a player while searching a hiding spot. */
	public record HidingSearch(double baseFindChance, double seenEnteringBonus, double holdBreathFindChance) {
		public static final Codec<HidingSearch> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<HidingSearch>mapCodec(instance -> instance.group(
				PolnochCodecs.field("base_find_chance", Codec.DOUBLE).forGetter(HidingSearch::baseFindChance),
				PolnochCodecs.field("seen_entering_bonus", Codec.DOUBLE).forGetter(HidingSearch::seenEnteringBonus),
				PolnochCodecs.field("hold_breath_find_chance", Codec.DOUBLE).forGetter(HidingSearch::holdBreathFindChance)
		).apply(instance, HidingSearch::new)));
	}

	/**
	 * Health stages (stage 2): below wounded_below_percent of max health a player is wounded, below
	 * badly_wounded_below_percent badly wounded. Each stage slows walking (the limp) and leaves a blood drop every
	 * blood_*_seconds while moving.
	 */
	public record Health(int woundedBelowPercent, int badlyWoundedBelowPercent, int woundedSlowdownPercent, int badlyWoundedSlowdownPercent,
			double bloodWoundedSeconds, double bloodBadlyWoundedSeconds) {
		public static final Codec<Health> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Health>mapCodec(instance -> instance.group(
				PolnochCodecs.field("wounded_below_percent", Codec.INT).forGetter(Health::woundedBelowPercent),
				PolnochCodecs.field("badly_wounded_below_percent", Codec.INT).forGetter(Health::badlyWoundedBelowPercent),
				PolnochCodecs.field("wounded_slowdown_percent", Codec.INT).forGetter(Health::woundedSlowdownPercent),
				PolnochCodecs.field("badly_wounded_slowdown_percent", Codec.INT).forGetter(Health::badlyWoundedSlowdownPercent),
				PolnochCodecs.field("blood_wounded_seconds", Codec.DOUBLE).forGetter(Health::bloodWoundedSeconds),
				PolnochCodecs.field("blood_badly_wounded_seconds", Codec.DOUBLE).forGetter(Health::bloodBadlyWoundedSeconds)
		).apply(instance, Health::new)));
	}

	/** Movement moves (stage 2): vaulting over obstacles up to vault_max_height blocks, sliding at slide_speed blocks per second. */
	public record Moves(double vaultSeconds, double vaultMaxHeight, double slideSeconds, double slideSpeed) {
		public static final Codec<Moves> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Moves>mapCodec(instance -> instance.group(
				PolnochCodecs.field("vault_seconds", Codec.DOUBLE).forGetter(Moves::vaultSeconds),
				PolnochCodecs.field("vault_max_height", Codec.DOUBLE).forGetter(Moves::vaultMaxHeight),
				PolnochCodecs.field("slide_seconds", Codec.DOUBLE).forGetter(Moves::slideSeconds),
				PolnochCodecs.field("slide_speed", Codec.DOUBLE).forGetter(Moves::slideSpeed)
		).apply(instance, Moves::new)));
	}

	/** Doors (stage 2): how long holding takes to open, close, unlock with a key card and tear the boards off. */
	public record Doors(double openSeconds, double closeSeconds, int ajarPercent, double unlockSeconds, double unboardSeconds) {
		public static final Codec<Doors> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Doors>mapCodec(instance -> instance.group(
				PolnochCodecs.field("open_seconds", Codec.DOUBLE).forGetter(Doors::openSeconds),
				PolnochCodecs.field("close_seconds", Codec.DOUBLE).forGetter(Doors::closeSeconds),
				PolnochCodecs.field("ajar_percent", Codec.INT).forGetter(Doors::ajarPercent),
				PolnochCodecs.field("unlock_seconds", Codec.DOUBLE).forGetter(Doors::unlockSeconds),
				PolnochCodecs.field("unboard_seconds", Codec.DOUBLE).forGetter(Doors::unboardSeconds)
		).apply(instance, Doors::new)));
	}

	/** Team marks (stage 2): how long a mark stays and how far a player can put one. */
	public record Pings(double lifetimeSeconds, double range) {
		public static final Codec<Pings> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Pings>mapCodec(instance -> instance.group(
				PolnochCodecs.field("lifetime_seconds", Codec.DOUBLE).forGetter(Pings::lifetimeSeconds),
				PolnochCodecs.field("range", Codec.DOUBLE).forGetter(Pings::range)
		).apply(instance, Pings::new)));
	}

	/**
	 * Stealth (stage 3; decisions of the stage, not numbers of the Bible's starting table). Visibility: standing still
	 * multiplies it by still_multiplier, sprinting by sprint_multiplier. Footsteps: one step noise every step_blocks
	 * blocks on the ground, its radius (noise_radius.crouch_step, walk, run) multiplied by the surface underfoot.
	 * Noise through walls: a sound's way through a solid block costs wall_cost blocks of its radius, through a closed
	 * door door_cost. Hiding spots take hide_seconds of holding to get in and out; breath can be held for
	 * hold_breath_seconds and comes back in breath_recovery_seconds; the heart beats when an enemy is within
	 * heartbeat_range of a hidden player (and, since stage 6, within two thirds of it of a player in the open). Thrown
	 * items fly at throw_speed blocks per tick. A tripwire (stage 6) is cut in tripwire_disarm_seconds of holding; set off,
	 * it is as loud as a thrown bottle (noise_radius.thrown_item).
	 */
	public record Stealth(double stillMultiplier, double sprintMultiplier, double stepBlocks, Floors floors, double wallCost, double doorCost,
			double hideSeconds, double holdBreathSeconds, double breathRecoverySeconds, double heartbeatRange, double throwSpeed,
			double tripwireDisarmSeconds) {
		public static final Codec<Stealth> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Stealth>mapCodec(instance -> instance.group(
				PolnochCodecs.field("still_multiplier", Codec.DOUBLE).forGetter(Stealth::stillMultiplier),
				PolnochCodecs.field("sprint_multiplier", Codec.DOUBLE).forGetter(Stealth::sprintMultiplier),
				PolnochCodecs.field("step_blocks", Codec.DOUBLE).forGetter(Stealth::stepBlocks),
				PolnochCodecs.field("floors", Floors.CODEC).forGetter(Stealth::floors),
				PolnochCodecs.field("wall_cost", Codec.DOUBLE).forGetter(Stealth::wallCost),
				PolnochCodecs.field("door_cost", Codec.DOUBLE).forGetter(Stealth::doorCost),
				PolnochCodecs.field("hide_seconds", Codec.DOUBLE).forGetter(Stealth::hideSeconds),
				PolnochCodecs.field("hold_breath_seconds", Codec.DOUBLE).forGetter(Stealth::holdBreathSeconds),
				PolnochCodecs.field("breath_recovery_seconds", Codec.DOUBLE).forGetter(Stealth::breathRecoverySeconds),
				PolnochCodecs.field("heartbeat_range", Codec.DOUBLE).forGetter(Stealth::heartbeatRange),
				PolnochCodecs.field("throw_speed", Codec.DOUBLE).forGetter(Stealth::throwSpeed),
				PolnochCodecs.field("tripwire_disarm_seconds", Codec.DOUBLE).forGetter(Stealth::tripwireDisarmSeconds)
		).apply(instance, Stealth::new)));

		public double carpetMultiplier() {
			return this.floors.carpet();
		}

		public double linoleumMultiplier() {
			return this.floors.linoleum();
		}

		public double tileMultiplier() {
			return this.floors.tile();
		}

		public double metalMultiplier() {
			return this.floors.metal();
		}

		public double glassMultiplier() {
			return this.floors.glass();
		}

		public double waterMultiplier() {
			return this.floors.water();
		}
	}

	/**
	 * How loud a footstep is on a floor, against tile and concrete (stage 3; stage 23 moved them here and added the
	 * floors of the Institute): carpet, linoleum (quiet), floor tile (ringing), metal, glass, water.
	 */
	public record Floors(double carpet, double linoleum, double tile, double metal, double glass, double water) {
		public static final Codec<Floors> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Floors>mapCodec(instance -> instance.group(
				PolnochCodecs.field("carpet", Codec.DOUBLE).forGetter(Floors::carpet),
				PolnochCodecs.field("linoleum", Codec.DOUBLE).forGetter(Floors::linoleum),
				PolnochCodecs.field("tile", Codec.DOUBLE).forGetter(Floors::tile),
				PolnochCodecs.field("metal", Codec.DOUBLE).forGetter(Floors::metal),
				PolnochCodecs.field("glass", Codec.DOUBLE).forGetter(Floors::glass),
				PolnochCodecs.field("water", Codec.DOUBLE).forGetter(Floors::water)
		).apply(instance, Floors::new)));
	}

	/**
	 * Gear (stage 5; decisions of the stage, docs/BIBLE.md «Числа снаряжения»): consumable slots of the round inventory
	 * (habits may add more), how far a player picks up a consumable lying on the floor, and the lock pick's game.
	 */
	public record Gear(int consumableSlots, double pickupRange, Lockpick lockpick) {
		public static final Codec<Gear> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Gear>mapCodec(instance -> instance.group(
				PolnochCodecs.field("consumable_slots", Codec.INT).forGetter(Gear::consumableSlots),
				PolnochCodecs.field("pickup_range", Codec.DOUBLE).forGetter(Gear::pickupRange),
				PolnochCodecs.field("lockpick", Lockpick.CODEC).forGetter(Gear::lockpick)
		).apply(instance, Gear::new)));
	}

	/**
	 * The lock pick's game: {@code pins} pins to lift one after another; a marker runs across the lock in
	 * {@code sweep_seconds} and back, and a press lifts the pin when the marker is in its zone, {@code zone} of the width
	 * of the lock wide. A miss clicks ({@code noise} blocks); after {@code mistakes} misses the pick breaks. The player
	 * must stay within {@code range} blocks of the lock.
	 */
	public record Lockpick(int pins, double zone, double sweepSeconds, int mistakes, double noise, double range) {
		public static final Codec<Lockpick> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Lockpick>mapCodec(instance -> instance.group(
				PolnochCodecs.field("pins", Codec.INT).forGetter(Lockpick::pins),
				PolnochCodecs.field("zone", Codec.DOUBLE).forGetter(Lockpick::zone),
				PolnochCodecs.field("sweep_seconds", Codec.DOUBLE).forGetter(Lockpick::sweepSeconds),
				PolnochCodecs.field("mistakes", Codec.INT).forGetter(Lockpick::mistakes),
				PolnochCodecs.field("noise", Codec.DOUBLE).forGetter(Lockpick::noise),
				PolnochCodecs.field("range", Codec.DOUBLE).forGetter(Lockpick::range)
		).apply(instance, Lockpick::new)));
	}

	/** Requirements for the S broadcast rating. */
	public record RatingS(double maxMinutes, int maxDetections) {
		public static final Codec<RatingS> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<RatingS>mapCodec(instance -> instance.group(
				PolnochCodecs.field("max_minutes", Codec.DOUBLE).forGetter(RatingS::maxMinutes),
				PolnochCodecs.field("max_detections", Codec.INT).forGetter(RatingS::maxDetections)
		).apply(instance, RatingS::new)));
	}
}
