package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.gear.ConsumableDefinition;
import dev.polnoch.gear.Gear;
import dev.polnoch.gear.GearRules;
import dev.polnoch.gear.Kit;
import dev.polnoch.gear.Loadout;
import dev.polnoch.gear.Lockpicking;
import dev.polnoch.gear.Loot;
import dev.polnoch.gear.ModuleDefinition;
import dev.polnoch.gear.Modules;
import dev.polnoch.gear.StrongboxBlock;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.net.LoadoutScreenPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.player.Habit;
import dev.polnoch.player.HabitDefinition;
import dev.polnoch.player.Stat;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.NoiseKind;

/**
 * The gear of a round (stage 5): the loadout each player brings in, the round inventory ({@link Kit}) kept in order
 * every tick, consumables lying on the floor picked up when there is room, consumables applied, the shocker, the lock
 * pick's game, the keys of the night vision device and the module, and the round's {@link Modules} and {@link Loot}.
 * The round owns one and calls it from its own events.
 */
public final class RoundGear {
	/** Consumables on the floor are looked for this often. */
	static final int PICKUP_EVERY = 2;
	/** A dropped item is not picked up again before this age (ticks). */
	static final int PICKUP_AGE = 20;
	/** The player who threw a consumable away does not pick it up again before it is this old (ticks). */
	public static final int TOSS_REPICK_AGE = 60;
	/** A thrown-away consumable flies this fast, blocks per tick (the game's own toss). */
	static final double TOSS_SPEED = 0.3;

	private final Round round;
	private final Modules modules;
	private final Loot loot;
	/** Consumables thrown away on purpose: the item on the floor and who threw it. */
	private final Map<UUID, UUID> tossed = new HashMap<>();

	RoundGear(Round round) {
		this.round = round;
		this.modules = new Modules(round);
		this.loot = new Loot(round);
	}

	public Modules modules() {
		return this.modules;
	}

	public Loot loot() {
		return this.loot;
	}

	private BalanceDefinition balance() {
		return this.round.balance();
	}

	// --- The round's events ------------------------------------------------------------------------------

	/** The map stands: find its containers. */
	void setUp() {
		this.loot.setUp();
	}

	/**
	 * A player enters play (into the pavilion, or back after a reconnect): their loadout's habits, module and — the first
	 * time — consumables; empty hands; the numbers their client needs.
	 */
	void enter(ServerPlayer player, Participant participant, boolean firstTime) {
		Gear gear = participant.gear();

		if (firstTime) {
			Loadout loadout = participant.loadout().sanitized(balance());
			participant.body().setHabits(player, loadout.habits());
			gear.updateSlots(player, participant.body().stats());
			gear.setModule(player, loadout.module(), loadout.level());

			for (Identifier id : loadout.consumables()) {
				BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> give(player, new ItemStack(item)));
			}

			Kit.selectHand(player);
		}

		gear.attach(player);
		gear.updateSlots(player, participant.body().stats());
		PolnochNetwork.send(player, GearRules.payload());
	}

	/** A player leaves play: the device off, the lock pick's game over. */
	void leave(ServerPlayer player, Participant participant) {
		if (participant.gear().lockpicking().active()) {
			participant.gear().lockpicking().stop();
			PolnochNetwork.send(player, participant.gear().lockpicking().payload(Lockpicking.Result.NONE));
		}

		participant.gear().detach(player);
	}

	/** The round ends: gadgets go. */
	void clear() {
		this.modules.clear();
		this.tossed.clear();
	}

	void tick() {
		this.modules.tick();
		boolean pickups = this.round.playTicks() % PICKUP_EVERY == 0;

		for (Participant participant : this.round.participants()) {
			if (!participant.inside() || participant.left() || !participant.role().inPlay() || !participant.gear().attached()) {
				continue;
			}

			Optional<ServerPlayer> found = this.round.player(participant.id()).filter(player -> player.level() == this.round.level());

			if (found.isEmpty()) {
				continue;
			}

			ServerPlayer player = found.get();
			Gear gear = participant.gear();
			gear.updateSlots(player, participant.body().stats());
			gear.tick(player, participant.body().stats());
			arrange(player, gear);

			if (pickups && participant.role().able()) {
				pickUp(player, gear);
			}

			if (gear.lockpicking().active() && !lockpickStillPossible(player, participant)) {
				gear.lockpicking().stop();
				PolnochNetwork.send(player, gear.lockpicking().payload(Lockpicking.Result.NONE));
				player.sendOverlayMessage(Component.translatable("message.polnoch.lockpick.stopped"));
			}
		}
	}

	/** The player was hurt: applying a consumable and picking a lock stop. */
	void hurt(ServerPlayer player, Participant participant) {
		if (player.isUsingItem() && Kit.isConsumable(player.getUseItem())) {
			player.stopUsingItem();
			player.sendOverlayMessage(Component.translatable("message.polnoch.interaction.hurt"));
		}

		if (participant.gear().lockpicking().active()) {
			participant.gear().lockpicking().stop();
			PolnochNetwork.send(player, participant.gear().lockpicking().payload(Lockpicking.Result.NONE));
		}
	}

	// --- The round inventory -----------------------------------------------------------------------------

	/**
	 * Gives a stack the round way (consumables into their slots, key items into theirs).
	 *
	 * @return what did not fit
	 */
	public ItemStack give(ServerPlayer player, ItemStack stack) {
		int slots = this.round.participant(player.getUUID()).map(participant -> participant.gear().slots()).orElse(balance().gear().consumableSlots());
		return Kit.give(player, stack, slots);
	}

	/** Keeps the inventory in order; what does not fit falls to the floor, to be picked up when there is room. */
	private void arrange(ServerPlayer player, Gear gear) {
		if (player.isUsingItem()) {
			// Never move the item in use under the player's hands.
			return;
		}

		for (ItemStack overflow : Kit.arrange(player, gear.slots())) {
			drop(player, overflow);
		}
	}

	/** A consumable on the floor of the round: only the round picks it up (when there is room). */
	public void drop(ServerPlayer player, ItemStack stack) {
		ItemEntity item = new ItemEntity(player.level(), player.getX(), player.getY() + 0.3, player.getZ(), stack.copy());
		item.setNeverPickUp();
		item.setDeltaMovement(Vec3.ZERO);
		player.level().addFreshEntity(item);
	}

	/** Consumables lying within reach of the player are picked up as far as their slots allow. */
	private void pickUp(ServerPlayer player, Gear gear) {
		double range = balance().gear().pickupRange();

		for (ItemEntity item : player.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(range, 0.5, range),
				entity -> entity.isAlive() && entity.getAge() >= PICKUP_AGE && Kit.isConsumable(entity.getItem())
						&& !(entity.getAge() < TOSS_REPICK_AGE && player.getUUID().equals(this.tossed.get(entity.getUUID()))))) {
			ItemStack stack = item.getItem();
			int room = Kit.room(player, stack, gear.slots());

			if (room <= 0) {
				continue;
			}

			int count = Math.min(room, stack.getCount());
			ItemStack left = Kit.give(player, stack.copyWithCount(count), gear.slots());
			int taken = count - left.getCount();

			if (taken > 0) {
				player.take(item, taken);
				stack.shrink(taken);

				if (stack.isEmpty()) {
					item.discard();
					this.tossed.remove(item.getUUID());
				} else {
					item.setItem(stack);
				}

				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F, 1.4F);
			}
		}
	}

	// --- Consumables -------------------------------------------------------------------------------------

	/** A consumable applied by holding (its time is up): it does its thing and is used up. */
	public void applyConsumable(ServerPlayer player, ItemStack stack, ConsumableDefinition.Effect effect) {
		Optional<Participant> participant = this.round.participant(player.getUUID());
		Optional<ConsumableDefinition> definition = Kit.consumable(stack.getItem());

		if (participant.isEmpty() || definition.isEmpty() || this.round.state() != RoundState.PLAYING || !participant.get().role().able()) {
			return;
		}

		boolean done = switch (effect) {
			case HEAL -> participant.get().body().heal(player, definition.get().healStages());
			case CURE -> participant.get().gear().cure(player);
			case BATTERY -> {
				participant.get().gear().recharge(player);
				yield true;
			}
			default -> false;
		};

		if (!done) {
			return;
		}

		Component name = stack.getHoverName();
		Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
		stack.shrink(1);
		ServerLevel world = player.level();
		world.playSound(null, player.getX(), player.getY(), player.getZ(), switch (effect) {
			case HEAL -> SoundEvents.ARMOR_EQUIP_LEATHER.value();
			case CURE -> SoundEvents.HONEY_DRINK.value();
			default -> SoundEvents.COPPER_BULB_TURN_ON;
		}, SoundSource.PLAYERS, 0.8F, 1.1F);

		if (definition.get().noise() > 0) {
			this.round.noise(player.position(), NoiseKind.GEAR, definition.get().noise(), Optional.of(player.getUUID()));
		}

		player.sendOverlayMessage(Component.translatable("message.polnoch.gear.applied." + effect.id(), name));
		Polnoch.LOGGER.info("Round #{}: {} applied {}", this.round.id(), player.getName().getString(), item);
		this.round.flush();
	}

	/** Whether the player carries an item (anywhere in the round inventory). */
	public static boolean carries(ServerPlayer player, Item item) {
		Inventory inventory = player.getInventory();

		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			if (inventory.getItem(slot).is(item)) {
				return true;
			}
		}

		return false;
	}

	/** Uses up one of an item the player carries (the selected slot first). */
	public static void useUp(ServerPlayer player, Item item) {
		Inventory inventory = player.getInventory();

		if (inventory.getSelectedItem().is(item)) {
			inventory.getSelectedItem().shrink(1);
			inventory.setChanged();
			return;
		}

		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			if (inventory.getItem(slot).is(item)) {
				inventory.getItem(slot).shrink(1);
				inventory.setChanged();
				return;
			}
		}
	}

	/** «Шокер-кастет»: the enemy is stunned for its {@code stun_seconds}; the shocker is used up. */
	public void shock(ServerPlayer player, EnemyBrain brain) {
		ConsumableDefinition shocker = ContentManager.CONSUMABLE.get(Polnoch.id("shocker")).orElse(null);

		if (shocker == null || !carries(player, PolnochItems.SHOCKER)) {
			return;
		}

		brain.stun(Math.max(1, (int) Math.round(shocker.stunSeconds() * 20)));
		useUp(player, PolnochItems.SHOCKER);
		ServerLevel world = player.level();
		Vec3 at = brain.mob().getBoundingBox().getCenter();
		world.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + 0.3, at.z, 24, 0.3, 0.5, 0.3, 0.15);
		world.playSound(null, at.x, at.y, at.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.PLAYERS, 0.35F, 2.0F);

		if (shocker.noise() > 0) {
			this.round.noise(at, NoiseKind.GEAR, shocker.noise(), Optional.of(player.getUUID()));
		}

		player.sendOverlayMessage(Component.translatable("message.polnoch.gear.shocked"));
		Polnoch.LOGGER.info("Round #{}: {} stunned enemy {} with a shocker", this.round.id(), player.getName().getString(), brain.kind());
		this.round.flush();
	}

	// --- The lock pick ------------------------------------------------------------------------------------

	/**
	 * Whether the lock of the door at {@code lower} can be picked by the player from where they stand: a mechanical lock
	 * from either side, a lock on one side ({@link DoorLock#BOLTED}) only from the side it hangs on.
	 */
	public static boolean pickable(ServerPlayer player, BlockPos lower) {
		DoorLock lock = Doors.lock(player.level(), lower).orElse(DoorLock.NONE);
		return lock == DoorLock.LOCKED || lock == DoorLock.BOLTED && Doors.inFront(player.level(), lower, player.position());
	}

	/** Starts picking the lock at {@code lower}: a locked door (its lower half) or a locked strongbox. */
	public void startLockpick(ServerPlayer player, Participant participant, BlockPos lower) {
		Lockpicking game = participant.gear().lockpicking();
		game.start(lower, this.round.seed(), balance().gear().lockpick(), participant.body().stat(Stat.LOCKPICK_ZONE));
		InteractionManager.get(player).ifPresent(manager -> manager.interrupt(player, "message.polnoch.lockpick.started"));
		player.level().playSound(null, lower, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.5F, 1.6F);
		PolnochNetwork.send(player, game.payload(Lockpicking.Result.NONE));
	}

	/** A press in the lock pick's game, or giving up. */
	void lockpickInput(ServerPlayer player, float position, boolean cancel) {
		Optional<Participant> participant = this.round.participant(player.getUUID());

		if (participant.isEmpty() || !participant.get().gear().lockpicking().active()) {
			return;
		}

		lockpickPress(player, participant.get(), position, cancel);
	}

	/** Tests press directly: what the press did. */
	public Lockpicking.Result lockpickPress(ServerPlayer player, Participant participant, float position, boolean cancel) {
		Lockpicking game = participant.gear().lockpicking();
		BlockPos lock = game.lock();
		ServerLevel world = player.level();

		if (cancel) {
			game.stop();
			PolnochNetwork.send(player, game.payload(Lockpicking.Result.NONE));
			return Lockpicking.Result.NONE;
		}

		Lockpicking.Result result = game.attempt(position);
		BalanceDefinition.Lockpick rules = balance().gear().lockpick();

		switch (result) {
			case PIN -> world.playSound(null, lock, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 0.8F, 1.6F + game.pin() * 0.1F);
			case OPEN -> {
				if (StrongboxBlock.locked(world, lock)) {
					StrongboxBlock.unlock(world, lock);
				} else {
					Doors.setLock(world, lock, DoorLock.NONE);
				}

				world.playSound(null, lock, SoundEvents.IRON_TRAPDOOR_OPEN, SoundSource.BLOCKS, 0.7F, 1.5F);
				player.sendOverlayMessage(Component.translatable("message.polnoch.lockpick.open"));
				Polnoch.LOGGER.info("Round #{}: {} picked the lock at {}", this.round.id(), player.getName().getString(), lock.toShortString());
			}
			case MISS, BROKEN -> {
				world.playSound(null, lock, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.9F, 0.9F);

				if (rules.noise() > 0) {
					this.round.noise(Vec3.atCenterOf(lock), NoiseKind.GEAR, rules.noise(), Optional.of(player.getUUID()));
				}

				if (result == Lockpicking.Result.BROKEN) {
					useUp(player, PolnochItems.LOCKPICK);
					world.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_BREAK.value(), SoundSource.PLAYERS, 0.8F, 1.3F);
					player.sendOverlayMessage(Component.translatable("message.polnoch.lockpick.broken"));
				}
			}
			case NONE -> {
			}
		}

		PolnochNetwork.send(player, game.payload(result));
		this.round.flush();
		return result;
	}

	private boolean lockpickStillPossible(ServerPlayer player, Participant participant) {
		BlockPos lock = participant.gear().lockpicking().lock();
		return participant.role().able() && !this.round.enemies().grabbed(player.getUUID()) && carries(player, PolnochItems.LOCKPICK)
				&& player.getEyePosition().distanceTo(Vec3.atCenterOf(lock)) <= balance().gear().lockpick().range() + 1.0
				&& (StrongboxBlock.locked(player.level(), lock) || pickable(player, lock));
	}

	// --- Keys --------------------------------------------------------------------------------------------

	/** The player pressed a gear key. */
	void key(ServerPlayer player, GearKeyPayload.Key key) {
		Optional<Participant> participant = this.round.participant(player.getUUID());

		if (participant.isEmpty() || this.round.state() != RoundState.PLAYING || !participant.get().role().inPlay() || !participant.get().gear().attached()) {
			return;
		}

		switch (key) {
			case NIGHT_VISION -> {
				if (participant.get().role().able()) {
					boolean on = participant.get().gear().toggleNightVision(player);

					if (!on && participant.get().gear().battery() <= 0.0) {
						player.sendOverlayMessage(Component.translatable("message.polnoch.night_vision.empty"));
					}
				}
			}
			case MODULE -> this.modules.activate(player, participant.get());
			case DROP -> toss(player, participant.get());
			case CAMERA_NEXT, CAMERA_PREVIOUS -> {
				// Out of play only: the round sends these to the cameras.
			}
		}

		this.round.flush();
	}

	/**
	 * The drop key: one of the consumable in the hand is thrown away, a couple of blocks ahead. It lies there for anyone
	 * with room in the pockets — a way to hand a bandage to a teammate or to make room for something better. The one who
	 * threw it does not pick it up again at once ({@link #TOSS_REPICK_AGE}). Key items of the trial are never dropped.
	 */
	private void toss(ServerPlayer player, Participant participant) {
		if (!participant.role().able() || this.round.enemies().grabbed(player.getUUID()) || player.isUsingItem()) {
			return;
		}

		ItemStack selected = player.getInventory().getSelectedItem();

		if (!Kit.isConsumable(selected)) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.gear.nothing_to_drop"));
			return;
		}

		ItemStack one = selected.split(1);
		Component name = one.getHoverName();
		ItemEntity item = new ItemEntity(player.level(), player.getX(), player.getEyeY() - 0.3, player.getZ(), one);
		item.setNeverPickUp();
		item.setDeltaMovement(player.getLookAngle().scale(TOSS_SPEED).add(0, 0.1, 0));
		player.level().addFreshEntity(item);
		this.tossed.put(item.getUUID(), player.getUUID());
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.3F, 0.6F);
		player.sendOverlayMessage(Component.translatable("message.polnoch.gear.dropped", name));
	}

	/** Tests throw a consumable away directly. */
	public void tossSelected(ServerPlayer player) {
		this.round.participant(player.getUUID()).ifPresent(participant -> toss(player, participant));
	}

	/** Clouds a player (the trial's gas). */
	public void cloud(ServerPlayer player, double seconds) {
		this.round.participant(player.getUUID()).filter(participant -> participant.gear().attached())
				.ifPresent(participant -> participant.gear().cloud(player, seconds, participant.body().stats()));
	}

	// --- Loadout -----------------------------------------------------------------------------------------

	/** What the loadout screen offers, and what the player has chosen. */
	public LoadoutScreenPayload loadoutScreen(Participant participant) {
		List<LoadoutScreenPayload.ModuleOption> modules = new ArrayList<>();
		ContentManager.MODULE.entries().forEach((id, module) -> modules.add(new LoadoutScreenPayload.ModuleOption(id, module.name(), module.description(),
				module.levels().stream().map(level -> (int) Math.round(level.cooldownSeconds())).toList(),
				module.levels().stream().map(ModuleDefinition.Level::charges).toList())));
		List<LoadoutScreenPayload.HabitOption> habits = new ArrayList<>();

		for (Identifier id : habitOrder()) {
			ContentManager.HABIT.get(id).ifPresent(habit -> habits.add(new LoadoutScreenPayload.HabitOption(id, habit.name(), habit.description(),
					extraSlots(habit))));
		}

		List<Identifier> consumables = new ArrayList<>();
		ContentManager.CONSUMABLE.entries().forEach((id, consumable) -> {
			if (consumable.loadout()) {
				consumables.add(id);
			}
		});
		return new LoadoutScreenPayload(List.copyOf(modules), List.copyOf(habits), List.copyOf(consumables), balance().gear().consumableSlots(), Habit.SLOTS,
				participant.loadout());
	}

	/** The Bible's habits in its order, then any a data pack adds. */
	private static List<Identifier> habitOrder() {
		List<Identifier> order = new ArrayList<>(Habit.BIBLE);
		ContentManager.HABIT.entries().keySet().stream().filter(id -> !order.contains(id)).forEach(order::add);
		return order;
	}

	private static int extraSlots(HabitDefinition habit) {
		return (int) Math.round(habit.modifiers().stream().filter(modifier -> modifier.stat() == Stat.CONSUMABLE_SLOTS)
				.mapToDouble(modifier -> modifier.add().orElse(0.0)).sum());
	}

	/** The player chose a loadout (before the round starts playing): it is checked and kept. */
	void chooseLoadout(ServerPlayer player, Loadout loadout) {
		Optional<Participant> participant = this.round.participant(player.getUUID());

		if (participant.isEmpty() || participant.get().role() == dev.polnoch.player.PlayerRole.SPECTATOR) {
			return;
		}

		if (this.round.state().ordinal() >= RoundState.PLAYING.ordinal()) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.loadout.too_late"));
			return;
		}

		Loadout checked = loadout.sanitized(balance());
		participant.get().setLoadout(checked);
		this.round.rememberLoadout(player.getUUID(), checked);
		player.sendOverlayMessage(Component.translatable("message.polnoch.loadout.saved"));
		Polnoch.LOGGER.info("Round #{}: {} chose module {} level {}, habits {}, consumables {}", this.round.id(), player.getName().getString(),
				checked.module().map(Identifier::toString).orElse("none"), checked.level(), checked.habits(), checked.consumables());
	}
}
