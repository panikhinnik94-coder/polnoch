package dev.polnoch.client.stealth;

import java.util.List;
import java.util.Optional;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.body.BodyState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.net.HoldBreathPayload;
import dev.polnoch.net.StealthDebugPayload;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.StealthState;

/**
 * Stealth on the client: the «hold breath» key ({@value #BREATH_KEY}, B by default), the heartbeat while an enemy is
 * near the hiding spot, the view of a player shut in a locker or crate (they look out of its front, within
 * {@value #LOOK_YAW}° to the sides), and what the debug overlay shows. The server decides everything; this only shows
 * it and sends the key.
 */
public final class ClientStealth {
	public static final String BREATH_KEY = "key.polnoch.hold_breath";
	/** How far a shut-in player can turn their head from the front of the hiding spot. */
	public static final float LOOK_YAW = 55.0F;
	public static final float LOOK_UP = -25.0F;
	public static final float LOOK_DOWN = 35.0F;
	/** Ticks the overlay takes to close when the player gets in (the door shutting). */
	public static final int SHUT_TICKS = 8;
	/** The heartbeat in the open is this much of its volume in a hiding spot. */
	public static final float OPEN_HEARTBEAT_VOLUME = 0.6F;

	private static KeyMapping breathKey;
	private static boolean breathSent;
	private static long ticks;
	private static HidingKind lastHiding = HidingKind.NONE;
	private static long hiddenAt = -1000;
	private static int lastNoiseSerial;
	private static long noiseAt = -1000;
	private static long nextBeat;
	private static int beats;
	private static long beatAt = -1000;
	private static StealthDebugPayload debug = StealthDebugPayload.EMPTY;
	private static long debugAt = -1000;

	private ClientStealth() {
	}

	public static void init() {
		breathKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(BREATH_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_B, ClientPings.category()));
		ClientPlayNetworking.registerGlobalReceiver(StealthDebugPayload.TYPE, (payload, context) -> {
			debug = payload;
			debugAt = ticks;
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> reset());
		ClientTickEvents.END_CLIENT_TICK.register(ClientStealth::tick);
	}

	public static KeyMapping breathKey() {
		return breathKey;
	}

	/** The local player's stealth as the server last sent it. */
	public static StealthState state(LocalPlayer player) {
		StealthState state = player.getAttached(PolnochAttachments.STEALTH);
		return state == null ? StealthState.NONE : state;
	}

	/** Where the local player hides. */
	public static HidingKind hiding(LocalPlayer player) {
		return ClientBody.state(player).map(BodyState::hiding).orElse(HidingKind.NONE);
	}

	/** Client ticks since the player got into their hiding spot (large when not hidden). */
	public static float hiddenFor(float partialTick) {
		return ticks - hiddenAt + partialTick;
	}

	/** Client ticks since the player last made a noise. */
	public static float sinceNoise(float partialTick) {
		return ticks - noiseAt + partialTick;
	}

	/** Client ticks since the last heartbeat. */
	public static float sinceBeat(float partialTick) {
		return ticks - beatAt + partialTick;
	}

	/** Heartbeats played so far (tests check that the heart beats). */
	public static int beats() {
		return beats;
	}

	/** The debug overlay's data, if it is fresh. */
	public static Optional<StealthDebugPayload> debug() {
		return ticks - debugAt <= 40 && !debug.players().isEmpty() ? Optional.of(debug) : Optional.empty();
	}

	public static List<StealthDebugPayload.PlayerLine> debugPlayers() {
		return debug().map(StealthDebugPayload::players).orElse(List.of());
	}

	private static void tick(Minecraft client) {
		ticks++;
		LocalPlayer player = client.player;

		if (player == null || !ClientTrialState.inRound()) {
			lastHiding = HidingKind.NONE;
			sendBreath(false);
			return;
		}

		HidingKind hiding = hiding(player);

		if (hiding != lastHiding) {
			if (hiding.hidden() && !lastHiding.hidden() || hiding.enclosed() && !lastHiding.enclosed()) {
				hiddenAt = ticks;
			}

			lastHiding = hiding;
		}

		StealthState state = state(player);

		if (state.noiseSerial() != lastNoiseSerial) {
			lastNoiseSerial = state.noiseSerial();
			noiseAt = ticks;
		}

		sendBreath(hiding.hidden() && breathKey.isDown());

		while (breathKey.consumeClick()) {
			// Held state is read above; clicks are only drained.
		}

		clampLook(player, state, hiding);
		heartbeat(client, state, hiding);
	}

	private static void sendBreath(boolean holding) {
		if (holding != breathSent && ClientPlayNetworking.canSend(HoldBreathPayload.TYPE)) {
			breathSent = holding;
			ClientPlayNetworking.send(new HoldBreathPayload(holding));
		}
	}

	/** A player shut in looks out of the front of the hiding spot: the head turns only so far. */
	public static void clampLook(LocalPlayer player, StealthState state, HidingKind hiding) {
		if (!hiding.enclosed() || state.facing() < 0) {
			return;
		}

		float front = Direction.from2DDataValue(state.facing()).toYRot();
		float offset = Mth.wrapDegrees(player.getYRot() - front);
		float clamped = Math.clamp(offset, -LOOK_YAW, LOOK_YAW);

		if (clamped != offset) {
			player.setYRot(front + clamped);
			player.setYHeadRot(front + clamped);
		}

		float pitch = Math.clamp(player.getXRot(), LOOK_UP, LOOK_DOWN);

		if (pitch != player.getXRot()) {
			player.setXRot(pitch);
		}
	}

	/**
	 * The heart beats while an enemy is near: faster the nearer, a little slower with the breath held. In a hiding spot it
	 * is loud; in the open (stage 6) it is quieter and the enemy has to be nearer to start it.
	 */
	private static void heartbeat(Minecraft client, StealthState state, HidingKind hiding) {
		if (state.threat() <= 0) {
			nextBeat = ticks;
			return;
		}

		if (ticks < nextBeat) {
			return;
		}

		int interval = switch (state.threat()) {
			case 3 -> 9;
			case 2 -> 13;
			default -> 18;
		};
		nextBeat = ticks + interval + (state.holding() ? 3 : 0);
		beats++;
		beatAt = ticks;
		float volume = (0.45F + 0.15F * state.threat()) * (hiding.hidden() ? 1.0F : OPEN_HEARTBEAT_VOLUME);
		client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_HEARTBEAT, state.holding() ? 0.9F : 1.0F, volume));
	}

	private static void reset() {
		breathSent = false;
		lastHiding = HidingKind.NONE;
		debug = StealthDebugPayload.EMPTY;
		debugAt = -1000;
	}
}
