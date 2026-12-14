package dev.polnoch.client.fx;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.client.atmosphere.ClientZone;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.light.ClientLights;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.gear.GearState;
import dev.polnoch.net.AtmospherePayload;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.StealthState;

/**
 * The post effects of the mod (stage 9): every frame it works out what the player's picture needs, writes the numbers
 * ({@link FxParams}) and asks the game for the chains that run — in this order:
 *
 * <ol>
 * <li>{@code polnoch:world} — inside a trial: the darkness swallows what is dim, the zone's grade, red near an
 *     emergency lamp, grain in the dark, sinking edges;</li>
 * <li>{@code polnoch:hiding} — the view from a locker through its louvres, from a crate between its boards, from under a
 *     bed;</li>
 * <li>{@code polnoch:night_vision} — the device «Филин» (it is on the face: it sees the louvres too): green phosphor,
 *     bloom of what is bright, grain, the tube's lines, the eyepiece, interference and dropouts on a low battery;</li>
 * <li>{@code polnoch:clouding} — the gas, in the head: everything seen swims, doubles, leaves trails, a sick tint;</li>
 * <li>{@code polnoch:senses} — the body: colour draining with the wounds, the chase closing the picture in, the tunnel of
 *     a held breath, the heart's red edges, the flash of a blow or a grab, the dark of being down.</li>
 * </ol>
 *
 * The chains are the game's own post effect system ({@code assets/polnoch/post_effect}, shaders in
 * {@code shaders/post}): no calls to OpenGL, the same code draws on OpenGL and on Vulkan. When they cannot run — a shader
 * pack of Iris is on, a chain failed to load, or the player chose the simple effects — the HUD draws the overlays it drew
 * before stage 9 instead ({@link #fallback()}).
 */
public final class ScreenEffects {
	public static final Identifier WORLD = Polnoch.id("world");
	public static final Identifier CLOUDING = Polnoch.id("clouding");
	public static final Identifier HIDING = Polnoch.id("hiding");
	public static final Identifier NIGHT_VISION = Polnoch.id("night_vision");
	public static final Identifier SENSES = Polnoch.id("senses");
	/** Every chain of the mod, in the order they run. */
	private static final List<Identifier> ALL = List.of(WORLD, HIDING, NIGHT_VISION, CLOUDING, SENSES);
	public static final String SETTINGS_KEY = "key.polnoch.effects";
	private static KeyMapping settingsKey;
	/** A chain asked for this many frames and still not applied has failed: the HUD takes over. */
	private static final int FAIL_FRAMES = 40;

	private static final List<Identifier> active = new ArrayList<>();
	/** The chains of the last frame, for the game's preparation of its chains (any thread). */
	private static volatile List<Identifier> requested = List.of();
	private static final int[] missing = new int[ALL.size()];
	private static boolean failed;
	private static boolean ready;
	private static boolean iris;
	private static int irisCheck;
	private static boolean disabled;
	private static long lastNanos;

	// Smoothed values, frame to frame.
	private static float desaturation;
	private static float chase;
	private static float tunnel;
	private static float heart;
	private static float flash;
	private static float flashRed;
	private static float down;
	private static float emergency;
	private static float emergencyShown;
	private static int emergencyColor = 0xFF2614;
	private static int lastHurtTime;
	/** The player's health at the last tick (−1 before the first): a drop of it is a blow. */
	private static float lastHealth = -1.0F;
	private static boolean wasGrabbed;
	private static long frames;
	private static int blows;

	private ScreenEffects() {
	}

	public static void init() {
		FxSettings.load();
		settingsKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(SETTINGS_KEY, InputConstants.Type.KEYBOARD, InputConstants.KEY_U,
				ClientPings.category()));
		ClientLifecycleEvents.CLIENT_STARTED.register(FxParams::register);
		ClientTickEvents.END_CLIENT_TICK.register(ScreenEffects::tick);
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (settingsKey.consumeClick()) {
				if (client.gui.screen() == null) {
					client.gui.setScreen(new FxSettingsScreen(null));
				}
			}
		});
	}

	/**
	 * The key of the settings of the effects (U: O opens the game's own list of friends in 26.x, the client test found).
	 */
	public static KeyMapping settingsKey() {
		return settingsKey;
	}

	// --- What the rest of the client asks -----------------------------------------------------------------

	/**
	 * The HUD draws the overlays instead of the post effects: the player chose the simple effects, a shader pack of Iris
	 * is on, or a chain of the mod failed to load.
	 */
	public static boolean fallback() {
		return disabled || FxSettings.simple() || iris || failed;
	}

	/**
	 * Whether the post effects draw the player's picture now: inside a trial, not falling back. The HUD's old overlays
	 * (the device's green filter, the view from a hiding spot, the beating edges, the sinking edges) are drawn only when
	 * this is false — outside a trial they are what there is.
	 */
	public static boolean drawing() {
		return !fallback() && ClientZone.inside(Minecraft.getInstance());
	}

	/** Why the effects fall back (the client test and the settings screen): "", "simple", "iris" or "failed". */
	public static String fallbackReason() {
		return FxSettings.simple() ? "simple" : iris ? "iris" : failed ? "failed" : "";
	}

	/** The chains asked for in the last frame, in order (the client test). */
	public static List<Identifier> active() {
		return List.copyOf(active);
	}

	/** Whether the game applied every chain the mod asked for in the last frame (the client test). */
	public static boolean applied() {
		Minecraft minecraft = Minecraft.getInstance();
		List<Identifier> applied = minecraft.gameRenderer.getAppliedPostEffects();
		return !active.isEmpty() && applied.containsAll(active);
	}

	/**
	 * The client test turns every effect of the mod off to take the "before" frame, and on again for "after". Not a
	 * setting: the darkness and the device are part of the game.
	 */
	public static void disable(boolean value) {
		disabled = value;
	}

	/** Whether the client test has turned the effects off ({@link #disable(boolean)}): no overlay of the HUD either. */
	static boolean disabled() {
		return disabled;
	}

	// --- Every tick: edges that start effects ----------------------------------------------------------------

	private static void tick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;

		if (player == null) {
			wasGrabbed = false;
			lastHurtTime = 0;
			lastHealth = -1.0F;
			Shake.reset();
			return;
		}

		if (++irisCheck % 20 == 1) {
			iris = irisShadersOn();
		}

		if (!FxParams.registered(minecraft) && irisCheck % 20 == 1) {
			FxParams.register(minecraft);
		}

		long now = player.tickCount;
		BodyState body = ClientBody.state(player).orElse(null);
		boolean grabbed = body != null && body.grabbed();

		// A blow: a red flash and a kick of the camera. The hurt animation of the game, or the health going down (a hit the
		// game shows no animation for — within the cooldown of the one before — still hurts).
		float health = player.getHealth();
		boolean blow = player.hurtTime > lastHurtTime || lastHealth >= 0.0F && health < lastHealth - 0.01F;

		if (blow && ClientGear.inPlay(player)) {
			flash = Math.max(flash, 0.75F);
			flashRed = 1.0F;
			Shake.kick(0.6F, now);
			blows++;
		}

		lastHurtTime = player.hurtTime;
		lastHealth = health;

		// A grab: a white flash and a hard kick; the hold keeps shaking.
		if (grabbed && !wasGrabbed) {
			flash = 1.0F;
			flashRed = 0.15F;
			Shake.kick(1.0F, now);
		}

		wasGrabbed = grabbed;
		Shake.hold(grabbed ? 0.5F + 0.5F * Math.clamp(body.struggle() / 100.0F, 0.0F, 1.0F) : 0.0F);

		if (ClientZone.inside(minecraft)) {
			int[] color = {emergencyColor};
			float near = ClientLights.tint(player.getEyePosition(), color);
			emergencyColor = color[0];
			emergency = near;
		} else {
			emergency = 0.0F;
		}
	}

	// --- Every frame: the numbers and the chains -------------------------------------------------------------

	/**
	 * After the game extracted the frame ({@code GameRendererMixin}): works out the effects of this frame, writes their
	 * numbers to the GPU and asks for their chains.
	 */
	public static void extract(GameRenderer renderer) {
		Minecraft minecraft = Minecraft.getInstance();
		long nanos = System.nanoTime();
		float seconds = lastNanos == 0 ? 0.016F : Math.min(0.25F, (nanos - lastNanos) / 1.0e9F);
		lastNanos = nanos;
		frames++;
		active.clear();

		frame(minecraft, seconds);

		if (fallback()) {
			// The numbers stay (the HUD's overlays read them), the chains are not asked for.
			active.clear();
		}

		active.sort(Comparator.comparingInt(ALL::indexOf));
		requested = List.copyOf(active);
		FxParams.upload();
		request(renderer.getRequestedPostEffects());
		request(renderer.gameRenderState().requestedPostEffects);
		watch(renderer);
	}

	/**
	 * The list the game prepares its chains of a frame from ({@code GameRendererMixin}), with the mod's chains of the
	 * frame in it, once each, after the game's own.
	 */
	public static List<Identifier> withRequested(List<Identifier> list) {
		List<Identifier> ours = requested;
		int start = list.size() - ours.size();

		if (start >= 0 && list.subList(start, list.size()).equals(ours) && list.subList(0, start).stream().noneMatch(ScreenEffects::ours)) {
			return list;
		}

		List<Identifier> with = new ArrayList<>(list.size() + ours.size());

		for (Identifier id : list) {
			if (!ours(id)) {
				with.add(id);
			}
		}

		with.addAll(ours);
		return with;
	}

	private static boolean ours(Identifier id) {
		return id.getNamespace().equals(Polnoch.MOD_ID);
	}

	/** The mod's chains in a list the game reads: the ones of this frame, once each, after the game's own. */
	private static void request(List<Identifier> list) {
		try {
			list.removeIf(ScreenEffects::ours);
			list.addAll(active);
		} catch (UnsupportedOperationException e) {
			// A list the game does not let us add to: the effects cannot be asked for this way — the HUD takes over.
			if (!failed) {
				failed = true;
				Polnoch.LOGGER.warn("Polnoch post effects cannot be requested ({}); the HUD draws the effects instead", e.toString());
			}
		}
	}

	/** A chain asked for and never applied has failed to load (its shader, its file): the HUD takes over. */
	private static void watch(GameRenderer renderer) {
		List<Identifier> applied = renderer.getAppliedPostEffects();

		if (!ready && applied.contains(WORLD)) {
			// CI looks for this line: the chains of the mod load and run on the game's pipeline.
			Polnoch.LOGGER.info("Polnoch post effects applied: {}", applied);
			ready = true;
		}

		for (int i = 0; i < ALL.size(); i++) {
			Identifier id = ALL.get(i);

			if (!active.contains(id) || applied.contains(id)) {
				missing[i] = 0;
			} else if (++missing[i] == FAIL_FRAMES && !failed) {
				failed = true;
				Polnoch.LOGGER.warn("Polnoch post effect {} did not apply; the HUD draws the effects instead", id);
			}
		}
	}

	private static void frame(Minecraft minecraft, float seconds) {
		LocalPlayer player = minecraft.player;

		if (player == null || !ClientZone.inside(minecraft)) {
			FxParams.clear();
			return;
		}

		float strength = FxSettings.strength();
		boolean calm = FxSettings.noFlicker();
		float partialTick = minecraft.getDeltaTracker().getGameTimeDeltaPartialTick(false);
		AtmospherePayload zone = ClientZone.atmosphere();
		GearState gear = ClientGear.state(player);
		StealthState stealth = ClientStealth.state(player);
		HidingKind hiding = ClientStealth.hiding(player);
		BodyState body = ClientBody.state(player).orElse(BodyState.DEFAULT);
		boolean playing = ClientGear.inPlay(player) && !player.isSpectator();

		// 1. The world: the zone's darkness and grade, always inside a trial.
		active.add(WORLD);
		FxParams.set(FxParams.WORLD, zone.darkness(), zone.saturation() / 1.5F, 0.35F + 0.2F * strength, 0.6F * strength);
		FxParams.set(FxParams.SIGHT, zone.floor(), zone.glints(), zone.edges(), 0.0F);
		FxParams.set(FxParams.GRADE, zone.tint(), 1.0F);
		emergencyShown = smooth(emergencyShown, emergency * 0.75F, seconds, 0.4F);
		FxParams.set(FxParams.EMERGENCY, emergencyColor, emergencyShown);

		// 2. The clouding of the gas.
		float clouded = Clouding.level();

		if (clouded > 0.0F && playing) {
			active.add(CLOUDING);
			float k = clouded * (0.25F + 0.75F * strength);
			float breath = 0.5F + 0.5F * Mth.sin(player.tickCount * 0.11F);
			FxParams.set(FxParams.CLOUD, k, FxSettings.noShake() ? 0.0F : k, k * 0.8F, k * 0.7F);
			FxParams.set(FxParams.CLOUD_2, k * 0.9F, k, FxSettings.noShake() ? 0.0F : breath, 0.0F);
		}

		// 3. The view from a hiding spot.
		if (playing && minecraft.getCameraEntity() == player && minecraft.options.getCameraType().isFirstPerson()
				&& (hiding == HidingKind.LOCKER || hiding == HidingKind.CRATE || hiding == HidingKind.UNDER_BED)) {
			active.add(HIDING);
			float shut = Math.clamp(ClientStealth.hiddenFor(partialTick) / ClientStealth.SHUT_TICKS, 0.0F, 1.0F);
			int kind = hiding == HidingKind.LOCKER ? 1 : hiding == HidingKind.CRATE ? 2 : 3;
			FxParams.set(FxParams.HIDING, kind / 3.0F, shut, 0.0F, 0.0F);
		}

		// 4. The night vision device.
		if (playing && gear.nightVision()) {
			active.add(NIGHT_VISION);
			boolean low = gear.flicker();
			long tick = player.level().getGameTime();
			boolean dropout = low && !calm && dropout(tick);
			float interference = low ? (calm ? 0.0F : 0.6F + 0.4F * strength) : 0.0F;
			float flicker = low && !calm ? 0.5F : 0.0F;
			FxParams.set(FxParams.NIGHT, 1.0F, interference, dropout ? 1.0F : 0.0F, 0.35F + 0.65F * strength);
			FxParams.set(FxParams.NIGHT_2, 0.4F + 0.6F * strength, flicker, 0.4F + 0.6F * strength, 0.55F + 0.35F * strength);
		}

		// 5. The body.
		float beat = Math.clamp(1.0F - ClientStealth.sinceBeat(partialTick) / 8.0F, 0.0F, 1.0F);
		float wounds = switch (body.stage()) {
			case INTACT -> 0.0F;
			case WOUNDED -> 0.3F;
			case BADLY_WOUNDED -> 0.62F;
			case DOWNED -> 0.85F;
		};
		desaturation = smooth(desaturation, playing ? wounds * strength : 0.0F, seconds, 0.6F);
		float hunted = stealth.hunted() == StealthState.HUNT_CHASE ? 1.0F : stealth.hunted() == StealthState.HUNT_SEARCH ? 0.45F : 0.0F;
		chase = smooth(chase, playing ? hunted * strength : 0.0F, seconds, 0.35F);
		float held = stealth.holding() ? 0.55F + 0.45F * (1.0F - Math.clamp(stealth.breath() / 100.0F, 0.0F, 1.0F)) : 0.0F;
		tunnel = smooth(tunnel, playing ? held * strength : 0.0F, seconds, 0.25F);
		float threat = stealth.threat() > 0 ? (0.35F + 0.2F * stealth.threat()) * (hiding.hidden() ? 1.0F : 0.5F) : 0.0F;
		heart = smooth(heart, playing ? threat * strength : 0.0F, seconds, 0.3F);
		down = smooth(down, body.stage() == HealthStage.DOWNED ? 1.0F : 0.0F, seconds, 0.8F);
		// A flash dies away in a third of a second; «без мерцания» makes it a soft, weak glow.
		flash = Math.max(0.0F, flash - seconds / (calm ? 0.6F : 0.3F));
		float flashShown = flash * strength * (calm ? 0.3F : 1.0F);

		if (desaturation > 0.002F || chase > 0.002F || tunnel > 0.002F || heart > 0.002F || flashShown > 0.002F || down > 0.002F) {
			active.add(SENSES);
			FxParams.set(FxParams.SENSES, desaturation, chase, tunnel, calm ? 0.5F : beat);
			FxParams.set(FxParams.SHOCK, flashShown, flashRed, heart, down * (0.4F + 0.6F * strength));
		}
	}

	/** A value moved towards its target, reaching most of the way in {@code time} seconds. */
	private static float smooth(float value, float target, float seconds, float time) {
		return value + (target - value) * (1.0F - (float) Math.exp(-seconds / Math.max(0.01F, time)));
	}

	/** A few ticks in a dozen the device's picture drops out (the same hash as the HUD's). */
	static boolean dropout(long tick) {
		long hash = tick * 0x9E3779B97F4A7C15L;
		return ((hash >>> 59) & 7) == 0 || (tick % 23) == 0;
	}

	/** Whether a shader pack of Iris is in use (it replaces the game's pipeline; our chains may not run under it). */
	private static boolean irisShadersOn() {
		if (!FabricLoader.getInstance().isModLoaded("iris")) {
			return false;
		}

		try {
			Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			Object instance = api.getMethod("getInstance").invoke(null);
			Method inUse = api.getMethod("isShaderPackInUse");
			return Boolean.TRUE.equals(inUse.invoke(instance));
		} catch (ReflectiveOperationException | LinkageError e) {
			return false;
		}
	}

	/** Blows the player has felt (a flash and a kick each) since the start (the client test). */
	public static int blows() {
		return blows;
	}

	/** Frames drawn since the start (the client test waits for a few after a change). */
	public static long frames() {
		return frames;
	}

	/** The smoothed numbers of the body's effects: desaturation, chase, tunnel, heart, flash, down (the client test). */
	public static float[] senses() {
		return new float[] {desaturation, chase, tunnel, heart, flash, down};
	}
}
