package dev.polnoch.trial;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.gear.LootTable;

/**
 * A difficulty of a round (stage 7, «масштабирование под уровень сложности»): content type {@code difficulty}, files
 * {@code data/<ns>/polnoch/difficulty/<id>.json} — {@code polnoch:easy}, {@code polnoch:normal} (every round without
 * another), {@code polnoch:hard}. The number of players scales a round by the trial's own rules ({@code enemy_count},
 * {@code tripwires}, {@code threat.traps}); the difficulty on top of them:
 *
 * @param name     lang key of its name for the players
 * @param enemies  {@code extra} enemies of the trial's list besides those the players bring, and × their speeds, sight
 *                 and hearing
 * @param traps    × the traps of every kind (tripwires too), rounded
 * @param director {@code max_extra} enemies more the threat director may bring at a time, × how fast the tension grows
 * @param loot     the pools of the loot tables (empty: the trial's own)
 * @param objectiveGlow v0.5.1: 0–1, how strong the soft glow round the things the tasks want is (1 by default; «высокая»
 *                 halves it); the player's own setting multiplies it
 */
public record DifficultyDefinition(String name, Enemies enemies, double traps, Director director, Optional<LootTable.Difficulty> loot,
		double objectiveGlow) {
	public static final Identifier NORMAL = Polnoch.id("normal");
	public static final Identifier EASY = Polnoch.id("easy");
	public static final Identifier HARD = Polnoch.id("hard");
	/** The difficulties in the order the lobby offers them. */
	public static final List<Identifier> ORDER = List.of(EASY, NORMAL, HARD);
	/** For a round whose difficulty file is not loaded: the trial as it is. */
	public static final DifficultyDefinition PLAIN = new DifficultyDefinition("trial.polnoch.difficulty.normal", new Enemies(0, 1.0, 1.0, 1.0), 1.0,
			new Director(0, 1.0), Optional.empty(), 1.0);

	public static final Codec<DifficultyDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<DifficultyDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("name", Codec.STRING).forGetter(DifficultyDefinition::name),
			PolnochCodecs.field("enemies", Enemies.CODEC).forGetter(DifficultyDefinition::enemies),
			PolnochCodecs.optional("traps", Codec.DOUBLE, 1.0).forGetter(DifficultyDefinition::traps),
			PolnochCodecs.optional("director", Director.CODEC, new Director(0, 1.0)).forGetter(DifficultyDefinition::director),
			PolnochCodecs.optional("loot", LootTable.Difficulty.CODEC).forGetter(DifficultyDefinition::loot),
			PolnochCodecs.optional("objective_glow", Codec.DOUBLE, 1.0).forGetter(DifficultyDefinition::objectiveGlow)
	).apply(instance, DifficultyDefinition::new)));

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.require(!this.name.isBlank(), "name", "must not be empty");
		checks.range("enemies.extra", this.enemies.extra(), 0, 16)
				.range("enemies.speed", this.enemies.speed(), 0.25, 3)
				.range("enemies.sight", this.enemies.sight(), 0, 4)
				.range("enemies.hearing", this.enemies.hearing(), 0, 4)
				.range("traps", this.traps, 0, 4)
				.range("director.max_extra", this.director.maxExtra(), 0, 8)
				.range("director.tension", this.director.tension(), 0.1, 4)
				.range("objective_glow", this.objectiveGlow, 0, 1);
		return checks.problems();
	}

	/** {@code count} traps (of a kind) at this difficulty. */
	public int traps(int count) {
		return Math.max(0, (int) Math.round(count * this.traps));
	}

	/**
	 * @param extra   enemies of the trial's list besides those the players bring
	 * @param speed   × every speed
	 * @param sight   × the range of sight
	 * @param hearing × how strongly noises reach them
	 */
	public record Enemies(int extra, double speed, double sight, double hearing) {
		public static final Codec<Enemies> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Enemies>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("extra", Codec.INT, 0).forGetter(Enemies::extra),
				PolnochCodecs.optional("speed", Codec.DOUBLE, 1.0).forGetter(Enemies::speed),
				PolnochCodecs.optional("sight", Codec.DOUBLE, 1.0).forGetter(Enemies::sight),
				PolnochCodecs.optional("hearing", Codec.DOUBLE, 1.0).forGetter(Enemies::hearing)
		).apply(instance, Enemies::new)));
	}

	/**
	 * @param maxExtra enemies more the director may bring in at a time
	 * @param tension  × how fast the team's tension grows (and with it «рейтинг эфира»)
	 */
	public record Director(int maxExtra, double tension) {
		public static final Codec<Director> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Director>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("max_extra", Codec.INT, 0).forGetter(Director::maxExtra),
				PolnochCodecs.optional("tension", Codec.DOUBLE, 1.0).forGetter(Director::tension)
		).apply(instance, Director::new)));
	}
}
