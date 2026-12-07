package dev.polnoch.gear;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.netty.buffer.ByteBuf;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.player.Habit;
import dev.polnoch.player.HabitDefinition;
import dev.polnoch.player.Stat;
import dev.polnoch.player.Stats;

/**
 * What a player takes into a round (stage 5, the temporary loadout screen before a round): a module and its level, up to
 * {@link Habit#SLOTS} habits and the consumables to start with (one item of a kind per slot). Unlocking comes at stage
 * 14; until then everything is open.
 *
 * @param module      the module, empty for none
 * @param level       its level, 0 (base) to 3
 * @param habits      chosen habits
 * @param consumables items to start with, one per slot
 */
public record Loadout(Optional<Identifier> module, int level, List<Identifier> habits, List<Identifier> consumables) {
	/** What a player who chose nothing gets: «Искра», a bottle, a brick and a bandage. */
	public static final Loadout DEFAULT = new Loadout(Optional.of(Polnoch.id("spark")), 0, List.of(),
			List.of(Polnoch.id("bottle"), Polnoch.id("brick"), Polnoch.id("bandage")));

	public static final StreamCodec<ByteBuf, Loadout> STREAM_CODEC = StreamCodec.of(Loadout::write, Loadout::read);

	private static void write(ByteBuf buf, Loadout loadout) {
		ByteBufCodecs.STRING_UTF8.encode(buf, loadout.module.map(Identifier::toString).orElse(""));
		ByteBufCodecs.VAR_INT.encode(buf, loadout.level);
		writeIds(buf, loadout.habits);
		writeIds(buf, loadout.consumables);
	}

	private static Loadout read(ByteBuf buf) {
		String module = ByteBufCodecs.STRING_UTF8.decode(buf);
		int level = ByteBufCodecs.VAR_INT.decode(buf);
		return new Loadout(Optional.ofNullable(module.isEmpty() ? null : Identifier.tryParse(module)), level, readIds(buf), readIds(buf));
	}

	/** A list of ids on the wire (at most 16). */
	public static void writeIds(ByteBuf buf, List<Identifier> ids) {
		ByteBufCodecs.VAR_INT.encode(buf, Math.min(ids.size(), 16));

		for (int i = 0; i < Math.min(ids.size(), 16); i++) {
			ByteBufCodecs.STRING_UTF8.encode(buf, ids.get(i).toString());
		}
	}

	public static List<Identifier> readIds(ByteBuf buf) {
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), 16);
		List<Identifier> ids = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			Identifier id = Identifier.tryParse(ByteBufCodecs.STRING_UTF8.decode(buf));

			if (id != null) {
				ids.add(id);
			}
		}

		return List.copyOf(ids);
	}

	/**
	 * The loadout cut down to what is allowed: a known module at a level 0–3, known habits (no more than the slots, no
	 * repeats), known consumables (no more than the slots the chosen habits give).
	 */
	public Loadout sanitized(BalanceDefinition balance) {
		Optional<Identifier> knownModule = this.module.filter(id -> ContentManager.MODULE.get(id).isPresent());
		List<Identifier> knownHabits = new ArrayList<>();

		for (Identifier habit : this.habits) {
			Optional<HabitDefinition> definition = ContentManager.HABIT.get(habit);

			if (definition.isPresent() && !knownHabits.contains(habit) && knownHabits.size() < Habit.SLOTS) {
				knownHabits.add(habit);
			}
		}

		int slots = slots(balance, knownHabits);
		List<Identifier> knownConsumables = new ArrayList<>();

		for (Identifier item : this.consumables) {
			if (ContentManager.CONSUMABLE.get(item).filter(ConsumableDefinition::loadout).isPresent() && BuiltInRegistries.ITEM.containsKey(item)
					&& knownConsumables.size() < slots) {
				knownConsumables.add(item);
			}
		}

		return new Loadout(knownModule, Math.clamp(this.level, 0, ModuleDefinition.LEVELS - 1), List.copyOf(knownHabits), List.copyOf(knownConsumables));
	}

	/** Consumable slots with these habits. */
	public static int slots(BalanceDefinition balance, List<Identifier> habits) {
		return balance.gear().consumableSlots() + Stats.of(habits).count(Stat.CONSUMABLE_SLOTS);
	}
}
