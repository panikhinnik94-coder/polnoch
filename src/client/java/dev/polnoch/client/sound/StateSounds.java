package dev.polnoch.client.sound;

import java.util.Optional;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;

import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.gear.GearState;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.StealthState;
import dev.polnoch.trial.instance.InstancePool;

/**
 * What the player's own state sounds like (stage 10) — loops with no place, heard by the player alone:
 *
 * <ul>
 * <li><b>the building</b>: the hum of the mains where lamps burn and the wind in the ducts where they do not, one
 *     fading into the other with the brightest light within a few steps of the player — a floor that lost its power is
 *     heard at once, and a spot between two lamps of a lit corridor still hums;</li>
 * <li><b>the breath</b>: quick and held back in a hiding spot (silent while the breath is held: an inhale when it is
 *     taken, an exhale when it is let go); laboured when wounded, rattling when badly wounded;</li>
 * <li><b>the night vision device</b>: its thin hum while it is on, and a tick when the battery is low.</li>
 * </ul>
 * The heartbeat near an enemy is the stealth's ({@code ClientStealth}); the music is {@link MusicDirector}'s.
 */
public final class StateSounds {
	/** The brightest light near the player from which the building hums, and below which the wind takes over. */
	private static final int LIT = 9;
	private static final int DARK = 4;
	/** The light around the player is looked at this often, ticks, and this far to each side, blocks. */
	private static final int LOOK_EVERY = 10;
	private static final int LOOK_RANGE = 4;
	/** The low battery ticks this often, ticks. */
	private static final int LOW_EVERY = 30;

	private static Loop lit;
	private static Loop dark;
	private static Loop hiding;
	private static Loop wounded;
	private static Loop bad;
	private static Loop hum;
	private static boolean held;
	private static long ticks;
	private static int breaths;
	private static int light;

	private StateSounds() {
	}

	/** Inhales and exhales of the held breath played so far. */
	public static int breaths() {
		return breaths;
	}

	/** The brightest light of the blocks within a few steps of the player, 0–15, as it was last looked at. */
	public static int light() {
		return light;
	}

	/** How loud the bed of the lit building is now, 0–1. */
	public static float lit() {
		return lit == null ? 0.0F : lit.gain();
	}

	/** How loud the bed of the dark is now, 0–1. */
	public static float dark() {
		return dark == null ? 0.0F : dark.gain();
	}

	/** How loud the breath of the hiding spot is now, 0–1. */
	public static float hidingBreath() {
		return hiding == null ? 0.0F : hiding.gain();
	}

	/** How loud the hum of the night vision device is now, 0–1. */
	public static float hum() {
		return hum == null ? 0.0F : hum.gain();
	}

	/**
	 * The brightest light of the blocks around the player's head: the light of the lamps themselves, not of whatever
	 * shines on the player (the lamp of a host, a spotlight and the emergency lamps are sources of the light field, not
	 * of the blocks: in a blackout they do not bring the hum back).
	 */
	private static int lightAround(ClientLevel level, LocalPlayer player) {
		BlockPos eye = BlockPos.containing(player.getEyePosition());
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		int brightest = 0;

		for (int dy = 0; dy <= 2; dy++) {
			for (int dx = -LOOK_RANGE; dx <= LOOK_RANGE; dx += 2) {
				for (int dz = -LOOK_RANGE; dz <= LOOK_RANGE; dz += 2) {
					brightest = Math.max(brightest, level.getMaxLocalRawBrightness(cursor.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz)));
				}
			}
		}

		return brightest;
	}

	static void reset(Minecraft client) {
		for (Loop loop : new Loop[] {lit, dark, hiding, wounded, bad, hum}) {
			if (loop != null) {
				loop.stop(client);
			}
		}

		held = false;
	}

	static void tick(Minecraft client) {
		ticks++;

		if (lit == null) {
			lit = new Loop(Sfx.AMB_LIT, SoundSource.AMBIENT, 50, 70);
			dark = new Loop(Sfx.AMB_DARK, SoundSource.AMBIENT, 50, 70);
			hiding = new Loop(Sfx.BREATH_HIDING, SoundSource.PLAYERS, 16, 12);
			wounded = new Loop(Sfx.BREATH_WOUNDED, SoundSource.PLAYERS, 30, 30);
			bad = new Loop(Sfx.BREATH_BAD, SoundSource.PLAYERS, 30, 30);
			hum = new Loop(Sfx.NV_HUM, SoundSource.PLAYERS, 6, 5);
		}

		LocalPlayer player = client.player;
		boolean inside = player != null && client.level != null && ClientTrialState.inRound() && InstancePool.isInstance(client.level.dimension())
				&& MusicDirector.playing();

		if (!inside) {
			for (Loop loop : new Loop[] {lit, dark, hiding, wounded, bad, hum}) {
				loop.tick(client, 0.0F, 1.0F);
			}

			held = false;
			return;
		}

		StealthState stealth = ClientStealth.state(player);
		Optional<BodyState> body = ClientBody.state(player);
		GearState gear = ClientGear.state(player);
		boolean spectating = player.isSpectator();
		boolean downed = body.map(BodyState::downed).orElse(false);
		boolean hidden = ClientStealth.hiding(player).hidden();
		HealthStage stage = body.map(BodyState::stage).orElse(HealthStage.INTACT);

		// The building: the mains where lamps burn near, the wind in the ducts where they do not.
		if (ticks % LOOK_EVERY == 0) {
			light = lightAround(client.level, player);
		}

		float darkness = Math.clamp((LIT - light) / (float) (LIT - DARK), 0.0F, 1.0F);
		lit.tick(client, spectating ? 0.5F : 1.0F - darkness, 0.6F);
		dark.tick(client, spectating ? 0.5F : darkness, 0.7F);

		// The breath.
		boolean holding = stealth.holding();
		boolean alive = !spectating && !downed;
		hiding.tick(client, alive && hidden && !holding && stage != HealthStage.BADLY_WOUNDED ? 1.0F : 0.0F, 0.5F + 0.1F * stealth.threat());
		wounded.tick(client, alive && !hidden && stage == HealthStage.WOUNDED ? 1.0F : 0.0F, 0.45F);
		bad.tick(client, alive && !holding && stage == HealthStage.BADLY_WOUNDED ? 1.0F : 0.0F, hidden ? 0.45F : 0.65F);

		if (holding != held) {
			held = holding;

			if (alive && (holding || !stealth.breathless())) {
				// Out of breath, the gasp is the round's: everyone near hears it.
				ClientSound.own(client, holding ? Sfx.BREATH_HOLD : Sfx.BREATH_OUT, SoundSource.PLAYERS, 0.8F, 1.0F);
				breaths++;
			}
		}

		// The night vision device.
		boolean device = !spectating && gear.nightVision();
		hum.tick(client, device ? 1.0F : 0.0F, 0.3F);

		if (device && gear.flicker() && ticks % LOW_EVERY == 0) {
			ClientSound.own(client, Sfx.NV_LOW, SoundSource.PLAYERS, 0.8F, 1.0F);
		}
	}
}
