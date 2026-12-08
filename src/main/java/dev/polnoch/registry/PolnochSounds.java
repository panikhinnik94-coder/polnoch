package dev.polnoch.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import dev.polnoch.Polnoch;

/**
 * Sound events of the mod (stage 8): the sounds the enemies' animations play at their keyframes — steps, the creak of a
 * joint, the clang of a blow, the swish of a swing. Each points at a sound of the game in {@code assets/polnoch/sounds.json}
 * ({@code tools/entity_anims.py}, {@code SOUNDS}); stage 10 gives them sounds of their own, the animations stay as they are.
 */
public final class PolnochSounds {
	/** The names, as in sounds.json: {@code polnoch:enemy.step} ... */
	public static final List<String> ENEMY = List.of("enemy.step", "enemy.step_heavy", "enemy.step_iron", "enemy.step_soft", "enemy.step_boot",
			"enemy.skitter", "enemy.paw", "enemy.creak", "enemy.bones", "enemy.clang", "enemy.swish", "enemy.cloth", "enemy.sniff", "enemy.growl",
			"enemy.hiss");

	private static final Map<Identifier, SoundEvent> EVENTS = new LinkedHashMap<>();

	private PolnochSounds() {
	}

	/** A sound event of the mod by its id, or null. */
	public static SoundEvent get(Identifier id) {
		return EVENTS.get(id);
	}

	static int init() {
		for (String name : ENEMY) {
			Identifier id = Polnoch.id(name);
			EVENTS.put(id, Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id)));
		}

		return EVENTS.size();
	}
}
