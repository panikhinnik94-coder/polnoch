package dev.polnoch.client.atmosphere;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.fx.ScreenEffects;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.sound.Sfx;
import dev.polnoch.trial.Atmosphere;
import dev.polnoch.trial.RoundState;

/**
 * The least atmosphere a round needs (stage 6; the real sound and picture come at stage 12):
 *
 * <ul>
 * <li><b>sounds of the building</b>: every 12–30 seconds something drips, hums or creaks somewhere near the player —
 *     since stage 10 the building's own sounds, carried through the rooms like any other; some come from far off (a
 *     boom floors away, metal dragged along metal in the walls). None of them is a sound the game uses to tell the
 *     player something (steps, doors, glass): the building may frighten, it does not lie. Since v0.6.1 each department
 *     of a map sounds its own way (the trial's {@code department_sounds}, sent with the atmosphere): the wind at the
 *     doors of admission, the floors of the wards, the buzz of the laboratory, the drips and the boiler of the morgue;</li>
 * <li><b>the vignette</b>: the edges of the picture are darkened while the player is inside the pavilion.</li>
 * </ul>
 * The heartbeat near an enemy is the stealth's ({@code ClientStealth}, {@code StealthHud}).
 */
public final class ClientAtmosphere {
	public static final Identifier VIGNETTE_ID = Polnoch.id("vignette");

	/** Ticks until the first sound of a round, and between two sounds: from, to. */
	private static final int FIRST_MIN = 100;
	private static final int FIRST_MAX = 260;
	private static final int PAUSE_MIN = 240;
	private static final int PAUSE_MAX = 600;
	private static final int STRIPS = 14;
	/** How far from the player a sound of the building is put, blocks: from, and how much more at most. */
	private static final double NEAR_FROM = 4.0;
	private static final double NEAR_SPREAD = 5.0;
	private static final double FAR_FROM = 12.0;
	private static final double FAR_SPREAD = 8.0;

	/** Stage 10: the building's own sounds ({@code tools/sound_music.py}, the {@code amb.*} events). */
	private static final List<Ambient> SOUNDS = List.of(
			new Ambient(Sfx.AMB_DRIP, 1.0F, 0.92F, 1.08F, 5, false),
			new Ambient(Sfx.AMB_PIPE_TICK, 1.0F, 0.94F, 1.06F, 4, false),
			new Ambient(Sfx.AMB_PIPE_GROAN, 1.0F, 0.92F, 1.04F, 3, false),
			new Ambient(Sfx.AMB_VENT, 1.0F, 0.95F, 1.05F, 3, false),
			new Ambient(Sfx.AMB_CREAK, 1.0F, 0.92F, 1.06F, 3, false),
			new Ambient(Sfx.AMB_BOOM, 1.0F, 0.9F, 1.02F, 2, true),
			new Ambient(Sfx.AMB_SCRAPE, 1.0F, 0.92F, 1.04F, 2, true),
			new Ambient(Sfx.AMB_BUZZ, 1.0F, 0.96F, 1.04F, 2, false),
			new Ambient(Sfx.AMB_WIND, 1.0F, 0.94F, 1.04F, 2, false),
			new Ambient(Sfx.AMB_STATIC, 1.0F, 0.96F, 1.04F, 1, false),
			new Ambient(Sfx.AMB_PHONE, 1.0F, 1.0F, 1.0F, 1, true),
			// Stage 17: the archive's own — heard only where a department names them (a weight of nothing elsewhere).
			new Ambient(Sfx.AMB_PAGES, 1.0F, 0.94F, 1.04F, 0, true),
			new Ambient(Sfx.AMB_TUBE, 1.0F, 0.94F, 1.04F, 0, true));

	/** v0.6.1: the sounds by the names a department weighs them by: {@code amb.drip} is {@code drip}. */
	private static final Map<String, Ambient> BY_NAME = SOUNDS.stream().collect(Collectors.toUnmodifiableMap(
			ambient -> ambient.sound().location().getPath().substring(Atmosphere.BUILDING_SOUND.length()), ambient -> ambient));

	private static final RandomSource RANDOM = RandomSource.create();
	private static int wait = -1;
	private static int played;

	private ClientAtmosphere() {
	}

	/**
	 * A sound of the building.
	 *
	 * @param sound    the sound
	 * @param volume   how loud
	 * @param pitchMin the lowest pitch
	 * @param pitchMax the highest pitch
	 * @param weight   how often it is picked
	 * @param far      it comes from far off (12–20 blocks), not from round the corner (4–9)
	 */
	private record Ambient(SoundEvent sound, float volume, float pitchMin, float pitchMax, int weight, boolean far) {
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(ClientAtmosphere::tick);
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, VIGNETTE_ID, ClientAtmosphere::vignette);
	}

	/** Sounds of the building played so far (the client test waits for one). */
	public static int played() {
		return played;
	}

	/** Inside the pavilion and on one's feet or down: the round plays and the player is not a spectator. */
	private static boolean inside(Minecraft client) {
		LocalPlayer player = client.player;
		TrialHudPayload hud = ClientTrialState.hud();
		return player != null && hud.active() && hud.state() == RoundState.PLAYING.ordinal() && !player.isSpectator();
	}

	private static void tick(Minecraft client) {
		if (!inside(client)) {
			wait = -1;
			return;
		}

		if (wait < 0) {
			wait = FIRST_MIN + RANDOM.nextInt(FIRST_MAX - FIRST_MIN);
		}

		if (--wait > 0) {
			return;
		}

		wait = PAUSE_MIN + RANDOM.nextInt(PAUSE_MAX - PAUSE_MIN);
		Ambient ambient = pick();
		LocalPlayer player = client.player;
		// Somewhere near, not at the player: round a corner, behind a wall — or far off, where the building is empty.
		double angle = RANDOM.nextDouble() * Math.PI * 2.0;
		double distance = ambient.far() ? FAR_FROM + RANDOM.nextDouble() * FAR_SPREAD : NEAR_FROM + RANDOM.nextDouble() * NEAR_SPREAD;
		float pitch = ambient.pitchMin() + RANDOM.nextFloat() * (ambient.pitchMax() - ambient.pitchMin());
		client.getSoundManager().play(new SimpleSoundInstance(ambient.sound(), SoundSource.AMBIENT, ambient.volume(), pitch, RANDOM,
				player.getX() + Math.cos(angle) * distance, player.getY() + 1.0, player.getZ() + Math.sin(angle) * distance));
		played++;
	}

	private static Ambient pick() {
		// v0.6.1: the department's own sounds, by its weights; the ones it does not name are not heard there.
		Map<String, Integer> department = ClientZone.atmosphere().sounds();

		if (!department.isEmpty()) {
			List<Map.Entry<String, Integer>> named = department.entrySet().stream()
					.filter(entry -> entry.getValue() > 0 && BY_NAME.containsKey(entry.getKey())).sorted(Map.Entry.comparingByKey()).toList();
			int weights = named.stream().mapToInt(Map.Entry::getValue).sum();

			if (weights > 0) {
				int roll = RANDOM.nextInt(weights);

				for (Map.Entry<String, Integer> entry : named) {
					roll -= entry.getValue();

					if (roll < 0) {
						return BY_NAME.get(entry.getKey());
					}
				}
			}
		}

		int total = SOUNDS.stream().mapToInt(Ambient::weight).sum();
		int roll = RANDOM.nextInt(total);

		for (Ambient ambient : SOUNDS) {
			roll -= ambient.weight();

			if (roll < 0) {
				return ambient;
			}
		}

		return SOUNDS.getFirst();
	}

	/** Dark edges: the picture closes in on the player. Drawn under the rest of the HUD. */
	private static void vignette(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft client = Minecraft.getInstance();

		// Stage 9: the edges sink in the post effect polnoch:world; the HUD draws them only when the effects do not.
		if (!inside(client) || ScreenEffects.drawing()) {
			return;
		}

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int band = height / 4;
		graphics.fillGradient(0, 0, width, band, 0x8C000000, 0x00000000);
		graphics.fillGradient(0, height - band, width, height, 0x00000000, 0x8C000000);
		int side = width / 6;

		for (int i = 0; i < STRIPS; i++) {
			float share = 1.0F - i / (float) STRIPS;
			int color = Math.round(0x80 * share * share) << 24;
			int from = side * i / STRIPS;
			int to = side * (i + 1) / STRIPS;
			graphics.fill(from, 0, to, height, color);
			graphics.fill(width - to, 0, width - from, height, color);
		}
	}
}
