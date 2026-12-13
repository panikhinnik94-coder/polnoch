package dev.polnoch.registry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import dev.polnoch.Polnoch;
import dev.polnoch.sound.SoundCatalog;

/**
 * Sound events of the mod. Stage 8 registered the sounds the enemies' animations play; since stage 10 every sound of
 * the mod is its own ({@code tools/gen_sounds.py}) and listed in the catalog ({@link SoundCatalog}): each event is
 * registered with the range it is heard at, so the server sends it to exactly those who can hear it and the client
 * fades it over the same distance ({@code attenuation_distance} of sounds.json). A wordless line of an enemy is an event
 * per variant; a line of text has no sound of its own — it plays a carrier of its speaker, an event of the catalog.
 * The code names the events through {@code dev.polnoch.sound.Sfx}.
 */
public final class PolnochSounds {
	/** The sounds the enemies' animations play at their keyframes (stage 8, {@code tools/entity_anims.py}, {@code SOUNDS}). */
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

	/** A sound event of the mod by its name in the catalog ({@code door.open}); the game does not start without it. */
	public static SoundEvent require(String name) {
		SoundEvent event = EVENTS.get(Polnoch.id(name));

		if (event == null) {
			throw new IllegalStateException("sound event polnoch:" + name + " is not in the catalog " + SoundCatalog.PATH);
		}

		return event;
	}

	/** How many sound events the mod has. */
	public static int count() {
		return EVENTS.size();
	}

	static int init() {
		SoundCatalog.load();

		for (SoundCatalog.Event event : SoundCatalog.events()) {
			register(event.name(), event.reach());
		}

		for (SoundCatalog.Line line : SoundCatalog.lines()) {
			if (!line.ownEvents()) {
				continue;
			}

			float reach = SoundCatalog.speakerOf(line).reach();

			for (int variant = 0; variant < line.variants(); variant++) {
				register(line.event(variant), reach);
			}
		}

		return EVENTS.size();
	}

	private static void register(String name, float reach) {
		Identifier id = Polnoch.id(name);
		SoundEvent event = reach > 0.0F ? SoundEvent.createFixedRangeEvent(id, reach) : SoundEvent.createVariableRangeEvent(id);
		EVENTS.put(id, Registry.register(BuiltInRegistries.SOUND_EVENT, id, event));
	}
}
