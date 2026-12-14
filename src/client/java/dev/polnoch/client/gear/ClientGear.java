package dev.polnoch.client.gear;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.lobby.LobbyScreen;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.gear.GearRules;
import dev.polnoch.gear.GearState;
import dev.polnoch.gear.Lockpicking;
import dev.polnoch.net.EchoPayload;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.net.GearRulesPayload;
import dev.polnoch.net.HandsPayload;
import dev.polnoch.net.LoadoutScreenPayload;
import dev.polnoch.net.LockpickInputPayload;
import dev.polnoch.net.LockpickPayload;
import dev.polnoch.player.PolnochAttachments;

/**
 * Gear on the client (stage 5): the keys of the night vision device ({@value #NIGHT_VISION_KEY}, N), of the module
 * ({@value #MODULE_KEY}, R) and of the loadout screen ({@value #LOADOUT_KEY}, K); the lock pick's game (the marker runs
 * by the client's clock; the attack button presses, the use button gives up); the marks of «Эхо»; the numbers the
 * server sends. Inside a round the ordinary inventory is closed: the swap key does nothing, the drop key throws away one
 * of the consumable in the hand, and — v0.5.1 — the inventory key (E) is the hands key: held, it does slow work by hand
 * (an armed bear trap sprung, {@link HandsPayload}).
 */
public final class ClientGear {
	public static final String NIGHT_VISION_KEY = "key.polnoch.night_vision";
	public static final String MODULE_KEY = "key.polnoch.module";
	public static final String LOADOUT_KEY = "key.polnoch.loadout";

	private static KeyMapping nightVisionKey;
	private static KeyMapping moduleKey;
	private static KeyMapping loadoutKey;
	private static long ticks;
	private static LockpickPayload lockpick = new LockpickPayload(false, 0, 0, 0.5F, 0.2F, 24, 0, 3, Lockpicking.Result.NONE.ordinal());
	private static long lockpickSince;
	private static long resultAt = -1000;
	private static int presses;
	private static final List<Echo> ECHOES = new ArrayList<>();
	private static int echoes;
	/** v0.5.1: the hands key is sent again this often while it stays down (the server lets go of a hold after 8 quiet ticks). */
	private static final int HANDS_EVERY = 4;
	private static boolean handsDown;
	private static long handsSent;

	private ClientGear() {
	}

	/**
	 * A mark of «Эхо» on the client.
	 *
	 * @param kind    {@link EchoPayload#ENEMY}, {@link EchoPayload#THING} or {@link EchoPayload#TRAP}
	 * @param entity  the entity it follows, or −1
	 * @param pos     where it was
	 * @param expires client tick when it goes away
	 */
	public record Echo(int kind, int entity, BlockPos pos, long expires) {
		/** The box to outline now: the entity's, or the block's. */
		public AABB box(Minecraft client, float partialTick) {
			if (this.entity >= 0 && client.level != null) {
				Entity followed = client.level.getEntity(this.entity);

				if (followed != null) {
					return followed.getBoundingBox().move(followed.getPosition(partialTick).subtract(followed.position()));
				}
			}

			return new AABB(this.pos);
		}
	}

	public static void init() {
		nightVisionKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(NIGHT_VISION_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_N,
				ClientPings.category()));
		moduleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(MODULE_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_R, ClientPings.category()));
		loadoutKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(LOADOUT_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_K,
				ClientPings.category()));
		ClientPlayNetworking.registerGlobalReceiver(GearRulesPayload.TYPE, (payload, context) -> GearRules.setClient(payload.useTicks()));
		ClientPlayNetworking.registerGlobalReceiver(LockpickPayload.TYPE, (payload, context) -> {
			if (!lockpick.active() || payload.pin() != lockpick.pin() || !payload.active()) {
				lockpickSince = ticks;
			}

			lockpick = payload;
			resultAt = ticks;
		});
		ClientPlayNetworking.registerGlobalReceiver(EchoPayload.TYPE, (payload, context) -> {
			ECHOES.clear();

			for (EchoPayload.Mark mark : payload.marks()) {
				ECHOES.add(new Echo(mark.kind(), mark.entity(), mark.pos(), ticks + payload.ticks()));
			}

			echoes++;
		});
		// Opened from the lobby screen (stage 6), the loadout screen comes back to it.
		ClientPlayNetworking.registerGlobalReceiver(LoadoutScreenPayload.TYPE, (payload, context) -> context.client().gui.setScreen(
				new LoadoutScreen(payload, context.client().gui.screen() instanceof LobbyScreen lobby ? lobby : null)));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> reset());
		ClientTickEvents.START_CLIENT_TICK.register(ClientGear::beforeTick);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			ticks++;
			ECHOES.removeIf(echo -> echo.expires() <= ticks);
		});
	}

	private static void reset() {
		lockpick = new LockpickPayload(false, 0, 0, 0.5F, 0.2F, 24, 0, 3, Lockpicking.Result.NONE.ordinal());
		ECHOES.clear();
		GearRules.setClient(java.util.Map.of());
	}

	public static KeyMapping nightVisionKey() {
		return nightVisionKey;
	}

	public static KeyMapping moduleKey() {
		return moduleKey;
	}

	public static KeyMapping loadoutKey() {
		return loadoutKey;
	}

	/** The local player's gear as the server last sent it. */
	public static GearState state(LocalPlayer player) {
		GearState state = player.getAttached(PolnochAttachments.GEAR);
		return state == null ? GearState.NONE : state;
	}

	/** In play in a round: the gear attachment is there. */
	public static boolean inPlay(LocalPlayer player) {
		return player != null && ClientTrialState.inRound() && player.getAttached(PolnochAttachments.GEAR) != null;
	}

	public static LockpickPayload lockpick() {
		return lockpick;
	}

	/** Client ticks since the last word of the lock pick's game (the flash of a lifted pin or a miss). */
	public static float sinceResult(float partialTick) {
		return ticks - resultAt + partialTick;
	}

	/** Where the marker of the lock pick's game is now, 0–1: across the lock and back, by the client's clock. */
	public static float marker(float partialTick) {
		double sweep = Math.max(4, lockpick.sweepTicks());
		double phase = ((ticks - lockpickSince + partialTick) / sweep) % 2.0;
		return (float) (phase <= 1.0 ? phase : 2.0 - phase);
	}

	/** Presses sent in the lock pick's game (the client test checks them). */
	public static int presses() {
		return presses;
	}

	/** The marks of «Эхо» shown now. */
	public static List<Echo> echoes() {
		return List.copyOf(ECHOES);
	}

	/** How many times «Эхо» was shown (the client test waits for it). */
	public static int echoCount() {
		return echoes;
	}

	/**
	 * Before the game handles the keys: inside a round the inventory and swap keys are swallowed, the drop key goes to
	 * the server; the lock pick's game takes the attack and use buttons; the gear keys go to the server.
	 */
	private static void beforeTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.gui.screen() != null) {
			return;
		}

		if (inPlay(player)) {
			boolean tapped = false;

			while (client.options.keyInventory.consumeClick()) {
				// v0.5.1: in a round the inventory key is the hands key (the inventory is shut): it is held, not clicked.
				tapped = true;
			}

			boolean down = client.options.keyInventory.isDown();

			if (tapped && !down && !handsDown) {
				// Pressed and let go between two ticks: still a press the server answers (no backpack, or nothing to do).
				hands(true);
			}

			hands(down);

			int drops = 0;

			while (client.options.keyDrop.consumeClick()) {
				drops++;
			}

			if (drops > 0) {
				// The round throws one of the consumable in the hand away (and nothing else). The game reads the slot keys
				// later in this tick and tells the server the selected slot a tick after that: a slot key and the drop key
				// pressed one after the other would drop from the slot selected before. So the slot keys are read here, and
				// the slot goes to the server ahead of the drop.
				for (int slot = 0; slot < client.options.keyHotbarSlots.length; slot++) {
					while (client.options.keyHotbarSlots[slot].consumeClick()) {
						player.getInventory().setSelectedSlot(slot);
					}
				}

				if (client.getConnection() != null) {
					client.getConnection().send(new ServerboundSetCarriedItemPacket(player.getInventory().getSelectedSlot()));
				}

				for (int drop = 0; drop < drops; drop++) {
					send(GearKeyPayload.Key.DROP);
				}
			}

			while (client.options.keySwapOffhand.consumeClick()) {
				// The off hand stays empty.
			}

			while (nightVisionKey.consumeClick()) {
				send(GearKeyPayload.Key.NIGHT_VISION);
			}

			while (moduleKey.consumeClick()) {
				send(GearKeyPayload.Key.MODULE);
			}

			if (lockpick.active()) {
				while (client.options.keyAttack.consumeClick()) {
					if (ClientPlayNetworking.canSend(LockpickInputPayload.TYPE)) {
						ClientPlayNetworking.send(new LockpickInputPayload(marker(0.0F), false));
						presses++;
					}
				}

				while (client.options.keyUse.consumeClick()) {
					if (ClientPlayNetworking.canSend(LockpickInputPayload.TYPE)) {
						ClientPlayNetworking.send(new LockpickInputPayload(0.0F, true));
					}
				}
			}
		} else {
			hands(false);
			// Out of play in a round (stage 7): the same keys switch the cameras the player watches; outside, nothing.
			boolean watching = ClientTrialState.inRound();

			while (nightVisionKey.consumeClick()) {
				if (watching) {
					send(GearKeyPayload.Key.CAMERA_PREVIOUS);
				}
			}

			while (moduleKey.consumeClick()) {
				if (watching) {
					send(GearKeyPayload.Key.CAMERA_NEXT);
				}
			}
		}

		while (loadoutKey.consumeClick()) {
			if (ClientTrialState.inRound() && client.getConnection() != null) {
				client.getConnection().sendCommand("polnoch trial loadout");
			}
		}
	}

	/** v0.5.1: tells the server the hands key is down (again every {@value #HANDS_EVERY} ticks) or went up. */
	private static void hands(boolean down) {
		if (down && (!handsDown || ticks - handsSent >= HANDS_EVERY) || !down && handsDown) {
			if (ClientPlayNetworking.canSend(HandsPayload.TYPE)) {
				ClientPlayNetworking.send(new HandsPayload(down));
			}

			handsSent = ticks;
		}

		handsDown = down;
	}

	/** Whether the hands key is held in play (the client test). */
	public static boolean handsDown() {
		return handsDown;
	}

	private static void send(GearKeyPayload.Key key) {
		if (ClientPlayNetworking.canSend(GearKeyPayload.TYPE)) {
			ClientPlayNetworking.send(new GearKeyPayload(key));
		}
	}
}
