package dev.polnoch.gear;

import java.util.Optional;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.player.Stat;
import dev.polnoch.player.Stats;

/**
 * The gear of one player in a round, on the server (stage 5): the night vision device «Филин» and its battery, the
 * module with its charges and cooldown, the clouding («помутнение»), the consumable slots and the lock pick's game. The
 * round owns one per participant next to the body and the concealment, ticks it after them and publishes it to the
 * owner's client in the attachment {@code polnoch:gear}.
 *
 * <ul>
 *     <li><b>Night vision.</b> On, the device drains a full battery in {@code night_vision.full_charge_seconds}
 *     («Экономный» slower) and gives the night vision effect; at {@code flicker_below_percent} the image flickers (the
 *     effect is kept short, which makes the game flicker it); empty, it switches off. A battery adds
 *     {@code battery_restore_percent}.</li>
 *     <li><b>Module.</b> Each use takes a charge; a used charge comes back after the level's cooldown.</li>
 *     <li><b>Clouding.</b> Nausea for its seconds («Без паники» shorter); an antidote or «Бодрость» ends it.</li>
 * </ul>
 */
public final class Gear {
	/** The night vision effect is renewed to this many ticks while the battery is low (the game flickers it below 200). */
	static final int FLICKER_TICKS = 160;
	private static final Identifier BOOST = Polnoch.id("vigor");

	private final Host host;
	private final Lockpicking lockpicking = new Lockpicking();
	private boolean nightVision;
	private double battery = 1.0;
	private Optional<Identifier> module = Optional.empty();
	private int level;
	private int charges;
	private int cooldown;
	private int cloudedTicks;
	private int slots = 3;
	private int boostTicks;
	private int ticks;
	private boolean attached;

	public Gear(Host host) {
		this.host = host;
	}

	/** What the gear needs from the round. */
	public interface Host {
		BalanceDefinition balance();
	}

	// --- State -------------------------------------------------------------------------------------------

	public boolean nightVision() {
		return this.nightVision;
	}

	/** Battery left, 0–1. */
	public double battery() {
		return this.battery;
	}

	public Optional<Identifier> module() {
		return this.module;
	}

	public Optional<ModuleDefinition> moduleDefinition() {
		return this.module.flatMap(ContentManager.MODULE::get);
	}

	public int level() {
		return this.level;
	}

	public int charges() {
		return this.charges;
	}

	/** Ticks until a used charge comes back (0 when all are there). */
	public int cooldown() {
		return this.cooldown;
	}

	public boolean clouded() {
		return this.cloudedTicks > 0;
	}

	public int cloudedTicks() {
		return this.cloudedTicks;
	}

	/** Consumable slots of the round inventory. */
	public int slots() {
		return this.slots;
	}

	public Lockpicking lockpicking() {
		return this.lockpicking;
	}

	public boolean attached() {
		return this.attached;
	}

	// --- Attaching ---------------------------------------------------------------------------------------

	public void attach(ServerPlayer player) {
		this.attached = true;

		if (this.nightVision) {
			applyNightVision(player, true);
		}

		publish(player);
	}

	/** The player leaves play: the device goes off, the clouding ends, the attachment goes. */
	public void detach(ServerPlayer player) {
		this.attached = false;
		this.lockpicking.stop();

		if (this.nightVision) {
			player.removeEffect(MobEffects.NIGHT_VISION);
		}

		this.cloudedTicks = 0;
		this.boostTicks = 0;
		removeBoost(player);
		player.removeAttached(PolnochAttachments.GEAR);
	}

	/** Sets the module and its level (the loadout, a command); its charges are all there. */
	public void setModule(ServerPlayer player, Optional<Identifier> module, int level) {
		this.module = module;
		this.level = Math.clamp(level, 0, ModuleDefinition.LEVELS - 1);
		this.charges = moduleLevel().map(ModuleDefinition.Level::charges).orElse(0);
		this.cooldown = 0;
		publish(player);
	}

	/** The numbers of the module at its level. */
	public Optional<ModuleDefinition.Level> moduleLevel() {
		return moduleDefinition().map(definition -> definition.level(this.level));
	}

	/** Consumable slots follow the balance and the habits. */
	public void updateSlots(ServerPlayer player, Stats stats) {
		int slots = this.host.balance().gear().consumableSlots() + stats.count(Stat.CONSUMABLE_SLOTS);

		if (slots != this.slots) {
			this.slots = slots;
			publish(player);
		}
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	public void tick(ServerPlayer player, Stats stats) {
		if (!this.attached) {
			return;
		}

		this.ticks++;
		BalanceDefinition.NightVision rules = this.host.balance().nightVision();

		if (this.nightVision) {
			this.battery = Math.max(0.0, this.battery - stats.get(Stat.NIGHT_VISION_DRAIN) / (rules.fullChargeSeconds() * 20));

			if (this.battery <= 0.0) {
				setNightVision(player, false);
				player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.COPPER_BULB_TURN_OFF, SoundSource.PLAYERS, 0.6F, 0.6F);
			} else if (low() && this.ticks % 40 == 0) {
				applyNightVision(player, false);
			}
		}

		Optional<ModuleDefinition.Level> module = moduleLevel();

		if (module.isPresent() && this.charges < module.get().charges()) {
			if (this.cooldown <= 0) {
				this.cooldown = module.get().cooldownTicks();
			}

			if (--this.cooldown <= 0) {
				this.charges++;
				this.cooldown = this.charges < module.get().charges() ? module.get().cooldownTicks() : 0;
			}
		}

		if (this.cloudedTicks > 0) {
			this.cloudedTicks--;
		}

		if (this.boostTicks > 0 && --this.boostTicks == 0) {
			removeBoost(player);
		}

		publish(player);
	}

	// --- Night vision ------------------------------------------------------------------------------------

	/** The battery is at or below the flicker threshold. */
	public boolean low() {
		return this.battery * 100 <= this.host.balance().nightVision().flickerBelowPercent();
	}

	/**
	 * Switches the device on or off (the key). It cannot go on with an empty battery.
	 *
	 * @return whether it is on now
	 */
	public boolean toggleNightVision(ServerPlayer player) {
		boolean on = !this.nightVision && this.battery > 0.0;
		setNightVision(player, on);
		player.level().playSound(null, player.getX(), player.getY(), player.getZ(), on ? SoundEvents.SPYGLASS_USE : SoundEvents.SPYGLASS_STOP_USING,
				SoundSource.PLAYERS, 0.7F, 1.4F);
		return on;
	}

	public void setNightVision(ServerPlayer player, boolean on) {
		if (on && this.battery <= 0.0) {
			on = false;
		}

		if (on == this.nightVision) {
			return;
		}

		this.nightVision = on;

		if (on) {
			applyNightVision(player, true);
		} else {
			player.removeEffect(MobEffects.NIGHT_VISION);
		}

		publish(player);
	}

	/** Sets the battery (a battery item, a command, tests), 0–1. */
	public void setBattery(ServerPlayer player, double battery) {
		boolean wasLow = low();
		this.battery = Math.clamp(battery, 0.0, 1.0);

		if (this.nightVision && this.battery <= 0.0) {
			setNightVision(player, false);
		} else if (this.nightVision && wasLow != low()) {
			applyNightVision(player, true);
		}

		publish(player);
	}

	/** A battery: +{@code battery_restore_percent}. */
	public void recharge(ServerPlayer player) {
		setBattery(player, this.battery + this.host.balance().nightVision().batteryRestorePercent() / 100.0);
	}

	/** The effect: endless while the battery is fine, short (so it flickers) while it is low. */
	private void applyNightVision(ServerPlayer player, boolean replace) {
		int duration = low() ? FLICKER_TICKS : MobEffectInstance.INFINITE_DURATION;

		if (replace) {
			player.removeEffect(MobEffects.NIGHT_VISION);
		}

		player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, duration, 0, true, false, false));
	}

	// --- Module ------------------------------------------------------------------------------------------

	/** Takes a charge, if there is one. */
	public boolean spendCharge(ServerPlayer player) {
		Optional<ModuleDefinition.Level> module = moduleLevel();

		if (module.isEmpty() || this.charges <= 0) {
			return false;
		}

		this.charges--;

		if (this.cooldown <= 0) {
			this.cooldown = module.get().cooldownTicks();
		}

		publish(player);
		return true;
	}

	/** Every charge back at once (a debug command, tests). */
	public void resetCooldown(ServerPlayer player) {
		this.charges = moduleLevel().map(ModuleDefinition.Level::charges).orElse(0);
		this.cooldown = 0;
		publish(player);
	}

	/** Faster by {@code percent} for {@code ticks} («Бодрость»). */
	public void boost(ServerPlayer player, int percent, int ticks) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);

		if (speed != null) {
			speed.removeModifier(BOOST);
			speed.addOrUpdateTransientModifier(new AttributeModifier(BOOST, percent / 100.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}

		this.boostTicks = Math.max(this.boostTicks, ticks);
	}

	/** Faster for this many ticks more. */
	public int boostTicks() {
		return this.boostTicks;
	}

	private static void removeBoost(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);

		if (speed != null) {
			speed.removeModifier(BOOST);
		}
	}

	// --- Clouding ----------------------------------------------------------------------------------------

	/**
	 * Clouds the player for {@code seconds} («Без паники» shortens it). Stage 9: no vanilla nausea any more — the client
	 * draws the clouding itself from the time left ({@link GearState#clouded()}): the picture swims and doubles, steps
	 * and whispers that are not there, enemies that are not there, teammates as shadows, marks that drift.
	 */
	public void cloud(ServerPlayer player, double seconds, Stats stats) {
		int ticks = Math.max(1, (int) Math.round(seconds * 20 * stats.get(Stat.CLOUDING_TIME)));
		this.cloudedTicks = Math.max(this.cloudedTicks, ticks);
		publish(player);
	}

	/**
	 * Ends the clouding (an antidote, «Бодрость»).
	 *
	 * @return whether the player was clouded
	 */
	public boolean cure(ServerPlayer player) {
		if (this.cloudedTicks <= 0) {
			return false;
		}

		this.cloudedTicks = 0;
		publish(player);
		return true;
	}

	// --- Publishing --------------------------------------------------------------------------------------

	public GearState state() {
		Optional<ModuleDefinition.Level> module = moduleLevel();
		return new GearState(this.nightVision, (int) Math.ceil(this.battery * 100 - 1e-9), this.nightVision && low(),
				this.module.map(Identifier::toString).orElse(""), this.level, step(this.cooldown),
				module.map(ModuleDefinition.Level::cooldownTicks).orElse(1), this.charges, module.map(ModuleDefinition.Level::charges).orElse(0),
				this.slots, step(this.cloudedTicks));
	}

	private static int step(int ticks) {
		return (ticks + GearState.STEP - 1) / GearState.STEP * GearState.STEP;
	}

	private void publish(ServerPlayer player) {
		if (this.attached) {
			player.setAttached(PolnochAttachments.GEAR, state());
		}
	}
}
