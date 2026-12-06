package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.gear.Loadout;

/**
 * Server → client (stage 5): opens the loadout screen with what there is to choose — the modules (their names, what
 * they do, the cooldown and charges of each level), the habits, the consumables — and what the player has chosen.
 *
 * @param modules     the modules
 * @param habits      the habits
 * @param consumables the consumables (item ids)
 * @param baseSlots   consumable slots without habits
 * @param maxHabits   how many habits a player takes
 * @param current     what the player has chosen so far
 */
public record LoadoutScreenPayload(List<ModuleOption> modules, List<HabitOption> habits, List<Identifier> consumables, int baseSlots, int maxHabits,
		Loadout current) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<LoadoutScreenPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("loadout_screen"));
	public static final StreamCodec<ByteBuf, LoadoutScreenPayload> STREAM_CODEC = StreamCodec.of(LoadoutScreenPayload::write, LoadoutScreenPayload::read);
	private static final int MAX = 64;

	/**
	 * @param id          the module
	 * @param name        lang key of its name
	 * @param description lang key of what it does
	 * @param cooldowns   seconds of the cooldown at each level
	 * @param charges     charges at each level
	 */
	public record ModuleOption(Identifier id, String name, String description, List<Integer> cooldowns, List<Integer> charges) {
	}

	/**
	 * @param id          the habit
	 * @param name        lang key of its name
	 * @param description lang key of what it does
	 * @param extraSlots  consumable slots it adds
	 */
	public record HabitOption(Identifier id, String name, String description, int extraSlots) {
	}

	private static void write(ByteBuf buf, LoadoutScreenPayload payload) {
		ByteBufCodecs.VAR_INT.encode(buf, Math.min(payload.modules.size(), MAX));

		for (ModuleOption module : payload.modules.subList(0, Math.min(payload.modules.size(), MAX))) {
			ByteBufCodecs.STRING_UTF8.encode(buf, module.id().toString());
			ByteBufCodecs.STRING_UTF8.encode(buf, module.name());
			ByteBufCodecs.STRING_UTF8.encode(buf, module.description());
			writeInts(buf, module.cooldowns());
			writeInts(buf, module.charges());
		}

		ByteBufCodecs.VAR_INT.encode(buf, Math.min(payload.habits.size(), MAX));

		for (HabitOption habit : payload.habits.subList(0, Math.min(payload.habits.size(), MAX))) {
			ByteBufCodecs.STRING_UTF8.encode(buf, habit.id().toString());
			ByteBufCodecs.STRING_UTF8.encode(buf, habit.name());
			ByteBufCodecs.STRING_UTF8.encode(buf, habit.description());
			ByteBufCodecs.VAR_INT.encode(buf, habit.extraSlots());
		}

		Loadout.writeIds(buf, payload.consumables);
		ByteBufCodecs.VAR_INT.encode(buf, payload.baseSlots);
		ByteBufCodecs.VAR_INT.encode(buf, payload.maxHabits);
		Loadout.STREAM_CODEC.encode(buf, payload.current);
	}

	private static LoadoutScreenPayload read(ByteBuf buf) {
		int moduleCount = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<ModuleOption> modules = new ArrayList<>(moduleCount);

		for (int i = 0; i < moduleCount; i++) {
			modules.add(new ModuleOption(id(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), readInts(buf), readInts(buf)));
		}

		int habitCount = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<HabitOption> habits = new ArrayList<>(habitCount);

		for (int i = 0; i < habitCount; i++) {
			habits.add(new HabitOption(id(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.VAR_INT.decode(buf)));
		}

		List<Identifier> consumables = Loadout.readIds(buf);
		int baseSlots = ByteBufCodecs.VAR_INT.decode(buf);
		int maxHabits = ByteBufCodecs.VAR_INT.decode(buf);
		return new LoadoutScreenPayload(List.copyOf(modules), List.copyOf(habits), consumables, baseSlots, maxHabits, Loadout.STREAM_CODEC.decode(buf));
	}

	private static Identifier id(ByteBuf buf) {
		Identifier id = Identifier.tryParse(ByteBufCodecs.STRING_UTF8.decode(buf));
		return id == null ? Polnoch.id("unknown") : id;
	}

	private static void writeInts(ByteBuf buf, List<Integer> values) {
		ByteBufCodecs.VAR_INT.encode(buf, Math.min(values.size(), 8));

		for (int i = 0; i < Math.min(values.size(), 8); i++) {
			ByteBufCodecs.VAR_INT.encode(buf, values.get(i));
		}
	}

	private static List<Integer> readInts(ByteBuf buf) {
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), 8);
		List<Integer> values = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			values.add(ByteBufCodecs.VAR_INT.decode(buf));
		}

		return List.copyOf(values);
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
