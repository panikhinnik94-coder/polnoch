package dev.polnoch.client.sound;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.net.MoodPayload;
import dev.polnoch.net.SoundCuePayload;
import dev.polnoch.net.VoiceLinePayload;

/**
 * The sound of the mod on the client (stage 10), its parts wired together:
 *
 * <ul>
 * <li>{@link MusicDirector} — the music follows the mood the round sends, the accents play over it;</li>
 * <li>{@link ClientVoice} — the announcer, the loudspeakers and the enemies speak, with subtitles ({@link SoundHud});</li>
 * <li>{@link ClientAcoustics} — sound goes through doorways, is muffled by walls and rings in each room its own way;</li>
 * <li>{@link StateSounds} — the hum of the building, the player's breath, the night vision device;</li>
 * <li>{@link MicInput} — the microphone as a source of noise;</li>
 * <li>{@link SoundSettings} and their screen ({@link SoundSettingsScreen}, the key {@code key.polnoch.sound}).</li>
 * </ul>
 */
public final class ClientSound {
	public static final String SETTINGS_KEY = "key.polnoch.sound";

	private static KeyMapping settingsKey;

	private ClientSound() {
	}

	public static void init() {
		SoundSettings.load();
		settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(SETTINGS_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_Y,
				ClientPings.category()));
		ClientPlayNetworking.registerGlobalReceiver(MoodPayload.TYPE, (payload, context) -> MusicDirector.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(SoundCuePayload.TYPE, (payload, context) -> MusicDirector.cue(context.client(), payload.cue()));
		ClientPlayNetworking.registerGlobalReceiver(VoiceLinePayload.TYPE, (payload, context) -> ClientVoice.receive(context.client(), payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			MusicDirector.reset(client);
			ClientVoice.reset(client);
			StateSounds.reset(client);
			MicInput.reset();
		});
		ClientAcoustics.init();
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			MusicDirector.tick(client);
			ClientVoice.tick(client);
			StateSounds.tick(client);
			MicInput.tick(client);

			while (settingsKey.consumeClick()) {
				if (client.gui.screen() == null) {
					client.gui.setScreen(new SoundSettingsScreen(null));
				}
			}
		});
		SoundHud.register();
	}

	/** The key of the sound settings (Y). */
	public static KeyMapping settingsKey() {
		return settingsKey;
	}

	/**
	 * A sound only this player hears, with no place in the world: their own breath, their heart, a tick of their
	 * device.
	 */
	public static void own(Minecraft client, SoundEvent sound, SoundSource source, float volume, float pitch) {
		Identifier id = BuiltInRegistries.SOUND_EVENT.getKey(sound);

		if (id != null) {
			client.getSoundManager().play(new SimpleSoundInstance(id, source, volume, pitch, SoundInstance.createUnseededRandom(), false, 0,
					SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true));
		}
	}
}
