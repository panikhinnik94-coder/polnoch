package dev.polnoch.door;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;

import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.interaction.InteractionProvider;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.objective.UseResult;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.TrialManager;

/**
 * What a player does with a door of the Institute. A short click is fast and loud; holding the button is slow and
 * quiet:
 *
 * <table>
 *     <tr><th>Door</th><th>Click</th><th>Hold</th></tr>
 *     <tr><td>closed</td><td>push it open — a bang ({@code door_slam})</td><td>open quietly ({@code doors.open_seconds},
 *     noise {@code door}); let go after {@code doors.ajar_percent} and it stays ajar</td></tr>
 *     <tr><td>ajar</td><td>push it open</td><td>open the rest of the way</td></tr>
 *     <tr><td>open</td><td>slam it shut — a bang</td><td>close quietly ({@code doors.close_seconds})</td></tr>
 *     <tr><td>boarded</td><td>it rattles</td><td>tear the boards off ({@code doors.unboard_seconds}, loud)</td></tr>
 *     <tr><td>card reader</td><td>it rattles</td><td>with a key card: unlock ({@code doors.unlock_seconds})</td></tr>
 *     <tr><td>sealed</td><td colspan="2">it rattles: only the trial opens it</td></tr>
 * </table>
 */
public final class DoorInteractions implements InteractionProvider {
	private static final double RANGE = 4.5;

	@Override
	public Optional<Interaction> find(ServerPlayer player, InteractionTarget target) {
		if (!(target instanceof InteractionTarget.OfBlock(BlockPos pos))) {
			return Optional.empty();
		}

		ServerLevel level = player.level();
		Optional<BlockPos> found = Doors.lowerHalf(level, pos);

		if (found.isEmpty()) {
			return Optional.empty();
		}

		BlockPos lower = found.get();
		DoorLock lock = Doors.lock(level, lower).orElse(DoorLock.NONE);
		DoorOpening opening = Doors.opening(level, lower).orElse(DoorOpening.CLOSED);
		BalanceDefinition.Doors rules = balance(player).doors();
		String key = "door:" + lower.toShortString();

		return Optional.of(switch (lock) {
			case SEALED -> locked(key, lower, "hud.polnoch.hint.door.sealed", "message.polnoch.door.sealed");
			// With a lock pick in the pockets, the gear's interactions (asked before the doors) offer to pick the lock.
			case LOCKED -> locked(key, lower, "hud.polnoch.hint.door.locked", "message.polnoch.door.locked");
			// A lock on one side: from the other side there is nothing to pick.
			case BOLTED -> Doors.inFront(level, lower, player.position())
					? locked(key, lower, "hud.polnoch.hint.door.locked", "message.polnoch.door.locked")
					: locked(key, lower, "hud.polnoch.hint.door.bolted", "message.polnoch.door.bolted");
			case BOARDED -> Interaction.hold(key, Component.translatable("hud.polnoch.hint.door.boarded"),
							Component.translatable("hud.polnoch.action.door.unboard"), ticks(rules.unboardSeconds()), holder -> {
								Doors.setLock(level, lower, DoorLock.NONE);
								Doors.sound(level, lower, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, 0.9F, 1.1F, NoiseKind.DOOR_SLAM, holder);
							})
					.tap(clicker -> Doors.rattle(level, lower))
					.progress((holder, fraction) -> {
						int ticks = (int) Math.round(fraction * ticks(rules.unboardSeconds()));

						if (ticks > 0 && ticks % 15 == 0) {
							level.playSound(null, lower, SoundEvents.WOOD_HIT, SoundSource.BLOCKS, 1.0F, 0.7F);
						}
					})
					.valid(holder -> Doors.lock(level, lower).orElse(DoorLock.NONE) == DoorLock.BOARDED)
					.range(RANGE)
					.build();
			case KEYCARD -> hasKeycard(player.getInventory())
					? Interaction.hold(key, Component.translatable("hud.polnoch.hint.door.keycard"),
									Component.translatable("hud.polnoch.action.door.unlock"), ticks(rules.unlockSeconds()), holder -> {
										Doors.setLock(level, lower, DoorLock.NONE);
										level.playSound(null, lower, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 1.0F, 1.6F);
										holder.sendOverlayMessage(Component.translatable("message.polnoch.door.unlocked"));
									})
							.valid(holder -> Doors.lock(level, lower).orElse(DoorLock.NONE) == DoorLock.KEYCARD)
							.range(RANGE)
							.build()
					: locked(key, lower, "hud.polnoch.hint.door.keycard_needed", "message.polnoch.door.keycard_needed");
			case NONE -> switch (opening) {
				case CLOSED -> open(key, level, lower, rules, 0.0);
				case AJAR -> open(key, level, lower, rules, rules.ajarPercent() / 100.0);
				case OPEN -> Interaction.hold(key, Component.translatable("hud.polnoch.hint.door.open"),
								Component.translatable("hud.polnoch.action.door.close"), ticks(rules.closeSeconds()), holder -> {
									Doors.set(level, lower, DoorOpening.CLOSED);
									Doors.sound(level, lower, Doors.quietClose(), 0.6F, 0.8F, NoiseKind.DOOR, holder);
								})
						.tap(clicker -> {
							Doors.set(level, lower, DoorOpening.CLOSED);
							Doors.bang(level, lower, false, clicker);
						})
						.valid(holder -> Doors.opening(level, lower).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN)
						.range(RANGE)
						.build();
			};
		});
	}

	/**
	 * Opening a closed or ajar door: a click pushes it open, holding opens it quietly. {@code from} is the share of the
	 * way it is already open (an ajar door is {@code doors.ajar_percent} of the way).
	 */
	private static Interaction open(String key, ServerLevel level, BlockPos lower, BalanceDefinition.Doors rules, double from) {
		double ajar = rules.ajarPercent() / 100.0;
		int ticks = Math.max(1, ticks(rules.openSeconds() * (1.0 - from)));
		String hint = from > 0 ? "hud.polnoch.hint.door.ajar" : "hud.polnoch.hint.door.closed";

		return Interaction.hold(key, Component.translatable(hint), Component.translatable("hud.polnoch.action.door.open"), ticks, holder -> {
					Doors.set(level, lower, DoorOpening.OPEN);
					level.playSound(null, lower, SoundEvents.WOODEN_DOOR_OPEN, SoundSource.BLOCKS, 0.4F, 0.8F);
				})
				.tap(clicker -> {
					Doors.set(level, lower, DoorOpening.OPEN);
					Doors.bang(level, lower, true, clicker);
				})
				.progress((holder, fraction) -> {
					double done = from + (1.0 - from) * fraction;

					if (done >= ajar && Doors.opening(level, lower).orElse(DoorOpening.CLOSED) == DoorOpening.CLOSED) {
						Doors.set(level, lower, DoorOpening.AJAR);
						Doors.creak(level, lower, holder);
					}
				})
				.valid(holder -> Doors.lock(level, lower).orElse(DoorLock.NONE) == DoorLock.NONE
						&& Doors.opening(level, lower).orElse(DoorOpening.OPEN) != DoorOpening.OPEN)
				.range(RANGE)
				.build();
	}

	/** A locked door: the click rattles it and says why. */
	private static Interaction locked(String key, BlockPos lower, String hint, String message) {
		return Interaction.instant(key, Component.translatable(hint), clicker -> {
			Doors.rattle(clicker.level(), lower);
			clicker.sendOverlayMessage(Component.translatable(message));
			return UseResult.CONSUME;
		}).build();
	}

	private static boolean hasKeycard(Inventory inventory) {
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			if (inventory.getItem(slot).is(PolnochItems.KEYCARD)) {
				return true;
			}
		}

		return false;
	}

	private static int ticks(double seconds) {
		return Math.max(1, (int) Math.round(seconds * 20));
	}

	/** The balance of the player's round, or the default one outside rounds. */
	private static BalanceDefinition balance(ServerPlayer player) {
		return TrialManager.get(player.level().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()))
				.map(round -> round.balance())
				.or(() -> ContentManager.BALANCE.get(BalanceDefinition.DEFAULT_ID))
				.orElseThrow(() -> new IllegalStateException("no balance " + BalanceDefinition.DEFAULT_ID));
	}
}
