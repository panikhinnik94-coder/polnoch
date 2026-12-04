package dev.polnoch.data.balance;

import java.util.List;

import com.mojang.serialization.Codec;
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
		RatingS ratingS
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
			PolnochCodecs.field("rating_s", RatingS.CODEC).forGetter(BalanceDefinition::ratingS)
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
				.positive("stamina.full_recovery_seconds", this.stamina.fullRecoverySeconds());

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
				.range("downed.health_after_revive_percent", this.downed.healthAfterRevivePercent(), 1, 100);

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

	/** Sprint stamina, in seconds. */
	public record Stamina(double sprintSeconds, double fullRecoverySeconds) {
		public static final Codec<Stamina> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Stamina>mapCodec(instance -> instance.group(
				PolnochCodecs.field("sprint_seconds", Codec.DOUBLE).forGetter(Stamina::sprintSeconds),
				PolnochCodecs.field("full_recovery_seconds", Codec.DOUBLE).forGetter(Stamina::fullRecoverySeconds)
		).apply(instance, Stamina::new)));
	}

	/** How far each sound carries, in blocks. Voice scales between voice_min and voice_max with loudness. */
	public record NoiseRadius(double crouchStep, double walk, double run, double landing, double door, double doorSlam,
			double glassUnderfoot, double thrownItem, double voiceMin, double voiceMax) {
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
				PolnochCodecs.field("voice_max", Codec.DOUBLE).forGetter(NoiseRadius::voiceMax)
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

	/** Unconscious state: time to be revived, revive duration, health after revive. */
	public record Downed(double reviveWindowSeconds, double reviveDurationSeconds, int healthAfterRevivePercent) {
		public static final Codec<Downed> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Downed>mapCodec(instance -> instance.group(
				PolnochCodecs.field("revive_window_seconds", Codec.DOUBLE).forGetter(Downed::reviveWindowSeconds),
				PolnochCodecs.field("revive_duration_seconds", Codec.DOUBLE).forGetter(Downed::reviveDurationSeconds),
				PolnochCodecs.field("health_after_revive_percent", Codec.INT).forGetter(Downed::healthAfterRevivePercent)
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

	/** Requirements for the S broadcast rating. */
	public record RatingS(double maxMinutes, int maxDetections) {
		public static final Codec<RatingS> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<RatingS>mapCodec(instance -> instance.group(
				PolnochCodecs.field("max_minutes", Codec.DOUBLE).forGetter(RatingS::maxMinutes),
				PolnochCodecs.field("max_detections", Codec.INT).forGetter(RatingS::maxDetections)
		).apply(instance, RatingS::new)));
	}
}
