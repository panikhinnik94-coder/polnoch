package dev.polnoch.gear;

import java.util.List;
import java.util.Locale;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A consumable («расходник»): content type {@code consumable}, files {@code data/<namespace>/polnoch/consumable/<item>.json};
 * the id of the entry is the id of its item ({@code consumable/bandage.json} is the item {@code polnoch:bandage}). What it
 * does and its numbers (docs/BIBLE.md, «Снаряжение» and «Числа снаряжения»). A player carries consumables in the slots
 * of the round inventory ({@link Kit}), up to {@code stack} of one kind in a slot.
 *
 * <pre>
 * {"effect": "heal", "use_seconds": 3, "stack": 1, "noise": 2, "heal_stages": 1}
 * </pre>
 *
 * @param effect      what it does
 * @param useSeconds  how long applying it takes (holding the use button; 0 — at once)
 * @param stack       how many of it one slot holds
 * @param noise       radius of the noise of using it, blocks (0 — silent)
 * @param healStages  {@code heal}: wound stages it heals (3 — all of them)
 * @param stunSeconds {@code stun}: how long the enemy is stunned; {@code throw}: how long an enemy it hits is stunned
 *                    (0 — it only makes its noise: a bottle)
 * @param reach       {@code stun}: how close the enemy must be, blocks
 * @param loadout     whether a player may take it into a round on the loadout screen (a cracked brick is only ever
 *                    found on the floor)
 */
public record ConsumableDefinition(Effect effect, double useSeconds, int stack, double noise, int healStages, double stunSeconds, double reach,
		boolean loadout) {
	public static final Codec<ConsumableDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<ConsumableDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("effect", Effect.CODEC).forGetter(ConsumableDefinition::effect),
			PolnochCodecs.optional("use_seconds", Codec.DOUBLE, 0.0).forGetter(ConsumableDefinition::useSeconds),
			PolnochCodecs.optional("stack", Codec.INT, 1).forGetter(ConsumableDefinition::stack),
			PolnochCodecs.optional("noise", Codec.DOUBLE, 0.0).forGetter(ConsumableDefinition::noise),
			PolnochCodecs.optional("heal_stages", Codec.INT, 0).forGetter(ConsumableDefinition::healStages),
			PolnochCodecs.optional("stun_seconds", Codec.DOUBLE, 0.0).forGetter(ConsumableDefinition::stunSeconds),
			PolnochCodecs.optional("reach", Codec.DOUBLE, 0.0).forGetter(ConsumableDefinition::reach),
			PolnochCodecs.optional("loadout", Codec.BOOL, true).forGetter(ConsumableDefinition::loadout)
	).apply(instance, ConsumableDefinition::new)));

	/** Ticks applying it takes (at least one for an item that is applied at all). */
	public int useTicks() {
		return this.useSeconds <= 0 ? 0 : Math.max(1, (int) Math.round(this.useSeconds * 20));
	}

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.range("use_seconds", this.useSeconds, 0, 30)
				.range("stack", this.stack, 1, 16)
				.range("noise", this.noise, 0, 64);

		switch (this.effect) {
			case HEAL -> checks.range("heal_stages", this.healStages, 1, 3).positive("use_seconds", this.useSeconds);
			case CURE, BATTERY -> checks.positive("use_seconds", this.useSeconds);
			case STUN -> checks.positive("stun_seconds", this.stunSeconds).range("reach", this.reach, 1, 6);
			case THROW -> checks.range("stun_seconds", this.stunSeconds, 0, 30);
			case LOCKPICK -> {
			}
		}

		if (this.effect != Effect.HEAL) {
			checks.require(this.healStages == 0, "heal_stages", "is only used by effect 'heal'");
		}

		if (this.effect != Effect.STUN) {
			checks.require(this.reach == 0, "reach", "is only used by effect 'stun'");
		}

		if (this.effect != Effect.STUN && this.effect != Effect.THROW) {
			checks.require(this.stunSeconds == 0, "stun_seconds", "is only used by the effects 'stun' and 'throw'");
		}

		return checks.problems();
	}

	/** What a consumable does. */
	public enum Effect {
		/** Heals wound stages: «бинт», «шприц-стимулятор». */
		HEAL,
		/** Ends the clouding: «антидот». */
		CURE,
		/** Recharges the night vision device: «батарейка». */
		BATTERY,
		/** Thrown to make a noise where it lands: «бутылка», «кирпич» (a brick that hits an enemy stuns it). */
		THROW,
		/** Stuns an enemy within reach, or the one that holds the player: «шокер-кастет». */
		STUN,
		/** Opens locks with a little game: «отмычка». */
		LOCKPICK;

		public static final Codec<Effect> CODEC = PolnochCodecs.enumCodec(Effect.class, Effect::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}
}
