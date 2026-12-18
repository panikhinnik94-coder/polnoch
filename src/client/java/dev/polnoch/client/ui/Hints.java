package dev.polnoch.client.ui;

import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.hud.VanillaHud;
import dev.polnoch.client.interaction.ClientInteraction;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.client.stealth.ClientWatchers;
import dev.polnoch.gear.GearState;
import dev.polnoch.item.ConsumableItem;
import dev.polnoch.item.DistractionItem;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.net.WatchersPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.StealthState;

/**
 * The tutorial hints (stage 11): the first time something happens in a round — the first darkness, the first enemy that
 * notices the player, the first hiding spot under the crosshair, the first teammate down… — a card tells what it is and
 * which key does what, with the player's own keys. Each hint shows once ({@link UiSettings#seen}); the settings of the
 * interface turn them off or let them all show again. Two hints are never closer than {@link #GAP_TICKS}.
 */
public final class Hints {
	/** Hints are looked for this often (ticks). */
	private static final int EVERY = 10;
	/** Ticks between two hints. */
	private static final int GAP_TICKS = 20 * 12;
	/** The first hint waits this long into the play: the briefing's title goes first. */
	private static final int START_TICKS = 20 * 4;

	/** A hint: its id (and lang key {@code hud.polnoch.hint_card.<id>}), when it shows, the keys it names. */
	private record Hint(String id, Predicate<Minecraft> when, Function<Minecraft, Object[]> keys) {
	}

	private static final List<Hint> HINTS = List.of(
			new Hint("objective", minecraft -> true,
					minecraft -> new Object[] {ClientPings.key().getTranslatedKeyMessage(), minecraft.options.keyPlayerList.getTranslatedKeyMessage()}),
			new Hint("seen", minecraft -> ClientWatchers.list().stream().anyMatch(w -> w.awareness() >= 50 || w.state() != WatchersPayload.AWARE),
					minecraft -> new Object[0]),
			new Hint("chase", minecraft -> ClientStealth.state(minecraft.player).hunted() == StealthState.HUNT_CHASE, minecraft -> new Object[0]),
			new Hint("grabbed", minecraft -> body(minecraft).map(BodyState::grabbed).orElse(false),
					minecraft -> new Object[] {minecraft.options.keyJump.getTranslatedKeyMessage()}),
			new Hint("downed", minecraft -> body(minecraft).map(BodyState::downed).orElse(false), minecraft -> new Object[0]),
			new Hint("mate_down", Hints::mateDown, minecraft -> new Object[] {minecraft.options.keyUse.getTranslatedKeyMessage()}),
			new Hint("wounded", minecraft -> body(minecraft).map(state -> state.stage() == HealthStage.WOUNDED || state.stage() == HealthStage.BADLY_WOUNDED)
					.orElse(false), minecraft -> new Object[0]),
			new Hint("dark", minecraft -> {
				GearState gear = ClientGear.state(minecraft.player);
				return ClientStealth.state(minecraft.player).light() <= 4 && !gear.nightVision() && gear.battery() > 20;
			}, minecraft -> new Object[] {ClientGear.nightVisionKey().getTranslatedKeyMessage()}),
			new Hint("battery", minecraft -> ClientGear.state(minecraft.player).battery() <= 15, minecraft -> new Object[0]),
			new Hint("hiding", minecraft -> aiming("hud.polnoch.hint.hide."), minecraft -> new Object[] {ClientStealth.breathKey().getTranslatedKeyMessage()}),
			new Hint("door", minecraft -> aiming("hud.polnoch.hint.door.closed"), minecraft -> new Object[0]),
			new Hint("tripwire", minecraft -> aiming("hud.polnoch.hint.tripwire"), minecraft -> new Object[0]),
			new Hint("consumable", minecraft -> {
				ItemStack held = minecraft.player.getMainHandItem();
				return held.getItem() instanceof ConsumableItem || held.getItem() instanceof DistractionItem;
			}, minecraft -> new Object[] {minecraft.options.keyUse.getTranslatedKeyMessage(), minecraft.options.keyDrop.getTranslatedKeyMessage()}),
			new Hint("module", minecraft -> {
				GearState gear = ClientGear.state(minecraft.player);
				return gear.hasModule() && gear.charges() > 0;
			}, minecraft -> new Object[] {ClientGear.moduleKey().getTranslatedKeyMessage()}));

	private static int ticks;
	private static int lastShown = -GAP_TICKS;
	private static int inPlayFor;

	private Hints() {
	}

	public static void init() {
		ClientTickEvents.END_CLIENT_TICK.register(Hints::tick);
	}

	/** Every hint there is, by id (the settings and the client test list them). */
	public static List<String> ids() {
		return HINTS.stream().map(Hint::id).toList();
	}

	private static void tick(Minecraft minecraft) {
		ticks++;
		LocalPlayer player = minecraft.player;

		if (player == null || !VanillaHud.inPlay() || !ClientTrialState.inRound()) {
			inPlayFor = 0;
			return;
		}

		inPlayFor++;

		if (!UiSettings.hints() || ticks % EVERY != 0 || inPlayFor < START_TICKS || ticks - lastShown < GAP_TICKS) {
			return;
		}

		for (Hint hint : HINTS) {
			if (!UiSettings.seen(hint.id()) && hint.when().test(minecraft)) {
				show(hint, minecraft);
				return;
			}
		}
	}

	private static void show(Hint hint, Minecraft minecraft) {
		UiSettings.markSeen(hint.id());
		lastShown = ticks;
		Notices.hint(Component.translatable("hud.polnoch.hint_card." + hint.id(), hint.keys().apply(minecraft)));
	}

	private static java.util.Optional<BodyState> body(Minecraft minecraft) {
		return ClientBody.state(minecraft.player);
	}

	/** Whether the hint under the crosshair is one of ours whose key starts so. */
	private static boolean aiming(String keyStart) {
		Component hint = ClientInteraction.hud().hint();
		return hint.getContents() instanceof TranslatableContents contents && contents.getKey().startsWith(keyStart);
	}

	private static boolean mateDown(Minecraft minecraft) {
		for (TrialHudPayload.Mate mate : ClientTrialState.hud().team()) {
			if (!mate.self() && mate.role() == PlayerRole.DOWNED.ordinal()) {
				return true;
			}
		}

		return false;
	}
}
