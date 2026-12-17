package dev.polnoch.body;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.net.BodyRulesPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.player.Stat;
import dev.polnoch.player.Stats;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.NoiseKind;

/**
 * The body of one player in a round, on the server: health stage, stamina, limp and blood, the unconscious state,
 * the moves (crawl, vault, slide) and carrying a load. The round owns one per participant, ticks it while playing,
 * and publishes it to clients through the attachments {@code polnoch:body} (everyone) and {@code polnoch:stamina}
 * (the owner).
 *
 * <p>Inside a round health only goes down: natural regeneration (food, peaceful difficulty, effects) is undone every
 * tick; only the body itself heals (getting up). The food bar is kept at {@value #FOOD_OK}, which never regenerates
 * health; an empty stamina bar drops it to {@value #FOOD_NO_SPRINT}, and at that level the game itself does not let
 * the player sprint.
 *
 * <p>A player who carries a load (the round says so every tick, see {@link #setBurdened}) only walks: the food bar is
 * kept at {@value #FOOD_NO_SPRINT}, jumping is switched off like for an unconscious player, and no move starts. In the
 * air the game moves a player at a speed that slowness does not lower, and a jump while sprinting pushes them forward:
 * jumping along used to carry a load faster than walking without it.
 */
public final class Body {
	/** Food level inside a round: enough to sprint, too low for natural regeneration (18). */
	public static final int FOOD_OK = 17;
	/** Food level that stops sprinting (the game's own rule: sprinting needs more than 6). */
	public static final int FOOD_NO_SPRINT = 6;
	/** Health of an unconscious player: any further hit knocks them out of the round. */
	public static final float DOWNED_HEALTH = 1.0F;
	/** Last blood drops kept for the trail (stage 4 enemies follow it). */
	static final int TRAIL_LENGTH = 32;
	/**
	 * Extra ticks the server keeps a move after its path ends, in case the client's word that it ended is late (the
	 * client says when its move is over; test players end on time).
	 */
	private static final int MOVE_SLACK = 6;

	private static final Identifier LIMP = Polnoch.id("limp");
	private static final Identifier NO_JUMP = Polnoch.id("no_jump");
	/** v0.6.1: the legs lose the pace for a moment after landing a running jump. */
	private static final Identifier STUMBLE = Polnoch.id("stumble");
	/** A jump this many ticks after the end of a sprint is still a running one (the client stops sprinting as it jumps). */
	private static final int RUN_JUMP_GRACE = 3;
	private static final DustParticleOptions BLOOD = new DustParticleOptions(0x7A1010, 1.1F);

	private final Host host;
	private final Set<Identifier> habits = new LinkedHashSet<>();
	private Stats stats = Stats.NONE;
	private final Deque<Vec3> trail = new ArrayDeque<>();
	private BodyState state = BodyState.DEFAULT;
	private float health = -1;
	private double stamina = 1.0;
	private boolean exhausted;
	private int restTicks;
	private int sinceSprint = 1000;
	/** The game's count of this player's jumps (the server counts one from the movement); -1 until the first tick. */
	private int jumpsCounted = -1;
	/** In the air after a jump, and whether it was taken on the run. */
	private boolean jumpInAir;
	private boolean runJump;
	/** Ticks of the stumble after landing a running jump. */
	private int stumbleTicks;
	private int bloodTicks;
	private Vec3 lastPos;
	private int moveTicks;
	private int moveTick;
	private MotionPlanner.VaultPath vault;
	private float slideYaw;
	private int selfRevivesUsed;
	private boolean attached;
	private long downedAt = Long.MIN_VALUE;

	public Body(Host host) {
		this.host = host;
	}

	/** What the body needs from the round it lives in. */
	public interface Host {
		BalanceDefinition balance();

		/** Game time of the round's level. */
		long gameTime();

		/** The stage changed (by damage, getting up, a command): the round updates the player's role. */
		void stageChanged(ServerPlayer player, HealthStage from, HealthStage to);

		/** Unconscious for too long: the player drops out. */
		void bledOut(ServerPlayer player);

		/** The body made a noise. */
		void noise(ServerPlayer player, NoiseKind kind, Vec3 pos);

		/** The body made a noise of this radius. */
		void noise(ServerPlayer player, NoiseKind kind, double radius, Vec3 pos);
	}

	// --- State -------------------------------------------------------------------------------------------

	public BodyState state() {
		return this.state;
	}

	public HealthStage stage() {
		return this.state.stage();
	}

	public boolean downed() {
		return this.state.downed();
	}

	/** Health the round allows the player (the player's health is pulled back to it). */
	public float health() {
		return this.health;
	}

	/** Stamina, 0–1. */
	public double stamina() {
		return this.stamina;
	}

	public boolean exhausted() {
		return this.exhausted;
	}

	/** Carries a load: walking only. */
	public boolean burdened() {
		return this.state.burdened();
	}

	/**
	 * Whether the player carries a load now (the round asks its carry tasks every tick). A burdened player cannot sprint,
	 * jump or start a move; the client is told through the body attachment and does not try.
	 */
	public void setBurdened(ServerPlayer player, boolean on) {
		if (this.state.burdened() == on) {
			return;
		}

		this.state = this.state.withBurdened(on);

		if (!this.attached) {
			return;
		}

		if (on) {
			player.setSprinting(false);
		}

		applyModifiers(player);
		publish(player);
	}

	/** An enemy holds the player (stage 4). */
	public boolean grabbed() {
		return this.state.grabbed();
	}

	/**
	 * An enemy holds the player ({@code enemy} is its entity id, −1 when let go) and how far the player got breaking free
	 * (0–1). A grabbed player cannot sprint, jump or start a move; their client shows the struggle.
	 */
	public void setGrabbed(ServerPlayer player, int enemy, double struggle) {
		int percent = enemy < 0 ? 0 : (int) Math.round(Math.clamp(struggle, 0.0, 1.0) * 100);
		boolean was = this.state.grabbed();

		if (this.state.grabbedBy() == enemy && this.state.struggle() == percent) {
			return;
		}

		this.state = this.state.withGrab(enemy, percent);

		if (!was && enemy >= 0) {
			player.setSprinting(false);
			this.moveTicks = 0;
			this.vault = null;
			this.state = this.state.withMotion(Motion.NONE);
		}

		if (this.attached) {
			if (was != this.state.grabbed()) {
				applyModifiers(player);
				BodyPoses.refresh(player);
			}

			publish(player);
		}
	}

	/** Where the player hides (stage 3): the round's concealment of the player says so; poses follow it. */
	public void setHiding(ServerPlayer player, HidingKind hiding) {
		if (this.state.hiding() == hiding) {
			return;
		}

		this.state = this.state.withHiding(hiding);

		if (hiding.hidden()) {
			player.setSprinting(false);
		}

		if (this.attached) {
			publish(player);
			BodyPoses.refresh(player);
		}
	}

	/** The player's habits (ids of {@code habit} content). */
	public Set<Identifier> habits() {
		return Collections.unmodifiableSet(this.habits);
	}

	public boolean has(Identifier habit) {
		return this.habits.contains(habit);
	}

	/** The player's numbers as their habits change them (stage 5). */
	public Stats stats() {
		return this.stats;
	}

	public double stat(Stat stat) {
		return this.stats.get(stat);
	}

	/** Gives or takes a habit (the loadout gives them; the debug command and tests too). The client gets the new numbers. */
	public void setHabit(ServerPlayer player, Identifier habit, boolean on) {
		if (on) {
			this.habits.add(habit);
		} else {
			this.habits.remove(habit);
		}

		habitsChanged(player);
	}

	/** Replaces every habit (the loadout at the start of a round). */
	public void setHabits(ServerPlayer player, Collection<Identifier> habits) {
		this.habits.clear();
		this.habits.addAll(habits);
		habitsChanged(player);
	}

	private void habitsChanged(ServerPlayer player) {
		this.stats = Stats.of(this.habits);

		if (this.state.downed()) {
			this.state = this.state.withSelfRevive(selfRevivesLeft() > 0);
		}

		if (this.attached) {
			publish(player);
			sendRules(player);
		}
	}

	/** Times the player may still get up alone in this trial («Стальной хребет»). */
	private int selfRevivesLeft() {
		return this.stats.count(Stat.SELF_REVIVES) - this.selfRevivesUsed;
	}

	/**
	 * Fell unconscious in this very tick. The hit that knocks a player down is reported twice (as fatal, then as damage
	 * done); only a later hit puts an unconscious player out.
	 */
	public boolean downedJustNow() {
		return this.state.downed() && this.downedAt == this.host.gameTime();
	}

	/** Can get up alone now («Стальной хребет», not used yet in this round). */
	public boolean canSelfRevive() {
		return this.state.selfRevive();
	}

	/** Where blood dropped lately, oldest first. */
	public List<Vec3> trail() {
		return List.copyOf(this.trail);
	}

	/** The planned vault while the player is vaulting. */
	public Optional<MotionPlanner.VaultPath> vault() {
		return this.state.motion() == Motion.VAULT ? Optional.ofNullable(this.vault) : Optional.empty();
	}

	// --- Attaching to the player -------------------------------------------------------------------------

	/** The player entered the round (or came back): the body takes over their health and shows itself. */
	public void attach(ServerPlayer player) {
		if (this.health < 0) {
			this.health = player.getMaxHealth();
		}

		player.setHealth(this.health);
		this.attached = true;
		this.lastPos = player.position();
		applyModifiers(player);
		publish(player);
		BodyPoses.refresh(player);
		sendRules(player);
	}

	/** The player leaves the round's play (home, out, escaped): the body lets go of them. */
	public void detach(ServerPlayer player) {
		this.attached = false;
		this.state = this.state.withBurdened(false).withHiding(HidingKind.NONE).withGrab(-1, 0);
		removeModifiers(player);
		player.removeAttached(PolnochAttachments.BODY);
		player.removeAttached(PolnochAttachments.STAMINA);
		BodyPoses.refresh(player);
	}

	public boolean attached() {
		return this.attached;
	}

	/** Sends the numbers the client needs to make moves itself. */
	public void sendRules(ServerPlayer player) {
		BalanceDefinition balance = this.host.balance();
		PolnochNetwork.send(player, new BodyRulesPayload(vaultTicks(), (float) balance.moves().vaultMaxHeight(), slideTicks(),
				(float) slideSpeed(), balance.stamina().vaultCostPercent(), balance.stamina().slideCostPercent()));
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	/** One playing tick of a player in play. */
	public void tick(ServerPlayer player) {
		BalanceDefinition balance = this.host.balance();
		followHealth(player);

		if (this.state.downed() && this.host.gameTime() >= this.state.downedUntil()) {
			this.host.bledOut(player);
			return;
		}

		tickStamina(player, balance);
		tickJumps(player, balance);
		tickMove(player);
		tickBlood(player, balance);
		boolean noSprint = this.exhausted || this.state.burdened();
		player.getFoodData().setFoodLevel(noSprint || this.state.downed() ? FOOD_NO_SPRINT : FOOD_OK);
		player.getFoodData().setSaturation(0.0F);

		if (noSprint && player.isSprinting()) {
			player.setSprinting(false);
		}

		publish(player);
	}

	/** The player was hit: the stage follows the new health at once. */
	public void hurt(ServerPlayer player) {
		followHealth(player);
		publish(player);
	}

	/** Health went down (damage) or up by itself (regeneration, which a round does not allow). */
	private void followHealth(ServerPlayer player) {
		float now = player.getHealth();

		if (now > this.health + 1e-3F) {
			player.setHealth(this.health);
		} else if (now < this.health - 1e-3F) {
			this.health = now;

			if (!this.state.downed()) {
				setStage(player, HealthStage.forHealth(this.health, player.getMaxHealth(), this.host.balance().health()));
			}
		}
	}

	private void tickStamina(ServerPlayer player, BalanceDefinition balance) {
		BalanceDefinition.Stamina rules = balance.stamina();
		boolean sprinting = player.isSprinting() && !this.state.downed();
		this.sinceSprint = sprinting ? 0 : Math.min(1000, this.sinceSprint + 1);

		if (sprinting) {
			double seconds = rules.sprintSeconds() * stat(Stat.SPRINT_TIME);
			this.stamina = Math.max(0.0, this.stamina - 1.0 / (seconds * 20));
			this.restTicks = 0;

			if (this.stamina <= 0.0) {
				this.exhausted = true;
			}
		} else if (++this.restTicks >= Math.round(rules.recoveryDelaySeconds() * 20)) {
			this.stamina = Math.min(1.0, this.stamina + 1.0 / (rules.fullRecoverySeconds() * 20));
		}

		if (this.exhausted && this.stamina * 100 >= rules.sprintAgainPercent()) {
			this.exhausted = false;
		}
	}

	/**
	 * Jumps (v0.6.1, Issue #20). The game counts each jump of a player in their statistics — the server sees it in the
	 * movement — so a new one there is a jump made. It costs stamina: a standing one a little, a running one as much as
	 * a slide (in the game a running jump pushes the player forward, and jumping along on the run outran any enemy). The
	 * landing is heard — a running one as far as a landing, a standing one as far as a step — and the legs lose the pace
	 * for a moment after a running one.
	 */
	private void tickJumps(ServerPlayer player, BalanceDefinition balance) {
		BalanceDefinition.Stamina rules = balance.stamina();
		int counted = player.getStats().getValue(net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.JUMP));
		int jumps = this.jumpsCounted < 0 ? 0 : Math.max(0, counted - this.jumpsCounted);
		this.jumpsCounted = counted;

		if (this.jumpInAir && (player.onGround() || jumps > 0)) {
			// Down again (a new jump means the last one landed, even in the same tick).
			this.jumpInAir = false;
			double radius = this.runJump ? balance.noiseRadius().landing() : balance.noiseRadius().walk();
			this.host.noise(player, NoiseKind.LANDING, radius, player.position());

			if (this.runJump) {
				this.stumbleTicks = (int) Math.round(rules.stumbleSeconds() * 20);
			}
		}

		if (jumps > 0 && !this.state.downed()) {
			this.runJump = player.isSprinting() || this.sinceSprint <= RUN_JUMP_GRACE;
			double cost = (this.runJump ? rules.runJumpCostPercent() : rules.jumpCostPercent()) / 100.0 * jumps;
			this.stamina = Math.max(0.0, this.stamina - cost);
			this.restTicks = 0;
			this.jumpInAir = true;

			if (this.stamina <= 0.0) {
				this.exhausted = true;
			}
		}

		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);

		if (speed != null) {
			if (this.stumbleTicks > 0 && !this.jumpInAir) {
				this.stumbleTicks--;
				speed.addOrUpdateTransientModifier(new AttributeModifier(STUMBLE, -rules.stumblePercent() / 100.0,
						AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			} else if (this.stumbleTicks <= 0) {
				speed.removeModifier(STUMBLE);
			}
		}
	}

	private void tickMove(ServerPlayer player) {
		Motion motion = this.state.motion();

		if (motion != Motion.VAULT && motion != Motion.SLIDE) {
			return;
		}

		this.moveTick++;

		if (--this.moveTicks <= 0) {
			setMotion(player, Motion.NONE);

			if (motion == Motion.VAULT) {
				this.host.noise(player, NoiseKind.LANDING, player.position());
			}
		}
	}

	private void tickBlood(ServerPlayer player, BalanceDefinition balance) {
		Vec3 pos = player.position();
		double moved = this.lastPos == null ? 0.0 : Math.hypot(pos.x - this.lastPos.x, pos.z - this.lastPos.z);
		this.lastPos = pos;
		HealthStage stage = this.state.stage();

		if (stage == HealthStage.INTACT) {
			this.bloodTicks = 0;
			return;
		}

		if (moved > 0.02) {
			this.bloodTicks++;
		}

		double seconds = stage == HealthStage.WOUNDED ? balance.health().bloodWoundedSeconds() : balance.health().bloodBadlyWoundedSeconds();

		if (this.bloodTicks >= Math.max(1, Math.round(seconds * 20))) {
			this.bloodTicks = 0;
			bleed(player);
		}
	}

	/** A drop of blood where the player stands: a dark red mark on the floor that fades in a second or two. */
	private void bleed(ServerPlayer player) {
		Vec3 pos = player.position();
		player.level().sendParticles(BLOOD, pos.x, pos.y + 0.06, pos.z, 5, 0.15, 0.0, 0.15, 0.0);
		this.trail.addLast(pos);

		while (this.trail.size() > TRAIL_LENGTH) {
			this.trail.removeFirst();
		}
	}

	// --- Damage, falling unconscious, getting up ---------------------------------------------------------

	/** A hit that would kill: the player falls unconscious instead. */
	public void down(ServerPlayer player) {
		this.downedAt = this.host.gameTime();
		long until = this.downedAt + Math.round(this.host.balance().downed().reviveWindowSeconds() * 20);
		this.health = DOWNED_HEALTH;
		player.setHealth(DOWNED_HEALTH);
		player.clearFire();
		player.setSprinting(false);
		this.moveTicks = 0;
		this.vault = null;
		this.state = this.state.withMotion(Motion.NONE).withDownedUntil(until).withRevive(0, "")
				.withSelfRevive(selfRevivesLeft() > 0).withGrab(-1, 0);
		setStage(player, HealthStage.DOWNED);
		publish(player);
		BodyPoses.refresh(player);
	}

	/**
	 * The player gets up with {@code health_after_revive_percent} of their health, helped by {@code by} (the player
	 * themselves for «Стальной хребет»).
	 */
	public void revive(ServerPlayer player, ServerPlayer by) {
		if (!this.state.downed()) {
			return;
		}

		if (by == player) {
			this.selfRevivesUsed++;
		}

		float health = player.getMaxHealth() * this.host.balance().downed().healthAfterRevivePercent() / 100.0F;
		this.health = health;
		player.setHealth(health);
		this.state = this.state.withDownedUntil(0L).withRevive(0, "").withSelfRevive(false);
		setStage(player, HealthStage.forHealth(health, player.getMaxHealth(), this.host.balance().health()));
		publish(player);
		BodyPoses.refresh(player);
	}

	/** Shows how far a helper got (0–1); 0 with an empty name when they stopped. */
	public void setReviveProgress(ServerPlayer player, double fraction, String by) {
		this.state = this.state.withRevive((int) Math.round(Math.clamp(fraction, 0.0, 1.0) * 1000), by);
		publish(player);
	}

	/**
	 * Sets a stage by command or by a test: health is set to the middle of the stage («цел» — full health), or the
	 * player falls unconscious.
	 */
	public void setStageDirectly(ServerPlayer player, HealthStage stage) {
		BalanceDefinition.Health rules = this.host.balance().health();

		if (stage == HealthStage.DOWNED) {
			if (!this.state.downed()) {
				down(player);
			}

			return;
		}

		float max = player.getMaxHealth();
		float health = switch (stage) {
			case INTACT -> max;
			case WOUNDED -> max * (rules.woundedBelowPercent() + rules.badlyWoundedBelowPercent()) / 200.0F;
			default -> max * rules.badlyWoundedBelowPercent() / 200.0F;
		};

		this.health = health;
		player.setHealth(health);
		this.state = this.state.withDownedUntil(0L).withRevive(0, "").withSelfRevive(false);
		setStage(player, stage);
		publish(player);
		BodyPoses.refresh(player);
	}

	/**
	 * Heals {@code stages} stages of wounds (stage 5: a bandage one, a stimulant all of them, «Бодрость» its number): the
	 * player stands at the middle of the better stage, or with full health when «цел». The unconscious are not healed
	 * (they need a hand to get up).
	 *
	 * @return whether anything was healed
	 */
	public boolean heal(ServerPlayer player, int stages) {
		HealthStage stage = this.state.stage();

		if (stage == HealthStage.DOWNED || stage == HealthStage.INTACT || stages <= 0) {
			return false;
		}

		HealthStage better = HealthStage.values()[Math.max(HealthStage.INTACT.ordinal(), stage.ordinal() - stages)];
		setStageDirectly(player, better);
		return true;
	}

	private void setStage(ServerPlayer player, HealthStage stage) {
		HealthStage previous = this.state.stage();

		if (previous == stage) {
			return;
		}

		this.state = this.state.withStage(stage);

		if (stage != HealthStage.DOWNED) {
			this.state = this.state.withDownedUntil(0L);
		}

		applyModifiers(player);
		this.host.stageChanged(player, previous, stage);
	}

	// --- Moves ---------------------------------------------------------------------------------------------

	/**
	 * The client started a move (or stood up): checks it and, if it is allowed, makes it the player's move.
	 *
	 * @return whether the move is allowed
	 */
	public boolean startMove(ServerPlayer player, Motion motion, Vec3 from, float yaw) {
		if (this.state.downed() || !this.attached) {
			return motion == Motion.NONE;
		}

		if ((this.state.burdened() || this.state.hiding().enclosed() || this.state.grabbed()) && motion != Motion.NONE) {
			// With a load on their hands nobody vaults, slides or crawls; nor does anyone shut in a locker or held by an enemy.
			return false;
		}

		BalanceDefinition.Stamina rules = this.host.balance().stamina();

		switch (motion) {
			case NONE, PRONE -> {
				// Stand up, lie low, or end a vault or a slide (the client says when its move is over).
				if (this.state.motion() == Motion.VAULT) {
					this.host.noise(player, NoiseKind.LANDING, player.position());
				}

				this.moveTicks = 0;
				setMotion(player, motion);
				return true;
			}
			case VAULT -> {
				if (from.distanceTo(player.position()) > 1.5 || this.stamina * 100 < rules.vaultCostPercent()) {
					return false;
				}

				Optional<MotionPlanner.VaultPath> path = MotionPlanner.planVault(player.level(), player, from, yaw,
						this.host.balance().moves().vaultMaxHeight(), vaultTicks());

				if (path.isEmpty()) {
					return false;
				}

				spend(rules.vaultCostPercent());
				this.vault = path.get();
				this.moveTick = 0;
				this.moveTicks = this.vault.ticks() + MOVE_SLACK;
				setMotion(player, Motion.VAULT);
				return true;
			}
			case SLIDE -> {
				boolean sprinted = player.isSprinting() || this.sinceSprint <= 6;

				if (from.distanceTo(player.position()) > 1.5 || !sprinted || this.stamina * 100 < rules.slideCostPercent()) {
					return false;
				}

				spend(rules.slideCostPercent());
				this.slideYaw = yaw;
				this.moveTick = 0;
				this.moveTicks = slideTicks() + MOVE_SLACK;
				setMotion(player, Motion.SLIDE);
				this.host.noise(player, NoiseKind.RUN, player.position());
				return true;
			}
		}

		return false;
	}

	/**
	 * Moves a test player one tick along their vault or slide. Real players move themselves on their client; test
	 * players have no client, so GameTests call this every tick.
	 */
	public void stepTestMove(ServerPlayer player) {
		switch (this.state.motion()) {
			case VAULT -> {
				if (this.vault != null && this.moveTick <= this.vault.ticks()) {
					MotionPlanner.followVault(player, this.vault, this.moveTick);
				}
			}
			case SLIDE -> {
				if (this.moveTick <= slideTicks()) {
					MotionPlanner.followSlide(player, this.slideYaw, slideSpeed(), this.moveTick, slideTicks());
				}
			}
			default -> {
			}
		}
	}

	private void setMotion(ServerPlayer player, Motion motion) {
		if (this.state.motion() == motion) {
			return;
		}

		this.state = this.state.withMotion(motion);

		if (motion != Motion.VAULT) {
			this.vault = motion == Motion.NONE ? null : this.vault;
		}

		publish(player);
		BodyPoses.refresh(player);
	}

	private void spend(int percent) {
		this.stamina = Math.max(0.0, this.stamina - percent / 100.0);
		this.restTicks = 0;

		if (this.stamina <= 0.0) {
			this.exhausted = true;
		}
	}

	/** Ticks a vault takes for this player («Мастер побега» is faster). */
	public int vaultTicks() {
		double ticks = this.host.balance().moves().vaultSeconds() * 20 * stat(Stat.VAULT_TIME);
		return Math.max(4, (int) Math.round(ticks));
	}

	public int slideTicks() {
		return Math.max(4, (int) Math.round(this.host.balance().moves().slideSeconds() * 20));
	}

	/** Speed at the start of a slide, blocks per tick. */
	public double slideSpeed() {
		return this.host.balance().moves().slideSpeed() / 20.0;
	}

	// --- Attributes and publishing -------------------------------------------------------------------------

	private void applyModifiers(ServerPlayer player) {
		BalanceDefinition.Health rules = this.host.balance().health();
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		AttributeInstance jump = player.getAttribute(Attributes.JUMP_STRENGTH);
		double slowdown = switch (this.state.stage()) {
			case WOUNDED -> rules.woundedSlowdownPercent() / 100.0;
			case BADLY_WOUNDED -> rules.badlyWoundedSlowdownPercent() / 100.0;
			default -> 0.0;
		};

		if (speed != null) {
			speed.removeModifier(LIMP);

			if (slowdown > 0) {
				speed.addOrUpdateTransientModifier(new AttributeModifier(LIMP, -slowdown, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			}
		}

		if (jump != null) {
			jump.removeModifier(NO_JUMP);

			if (this.state.downed() || this.state.burdened() || this.state.grabbed()) {
				jump.addOrUpdateTransientModifier(new AttributeModifier(NO_JUMP, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
			}
		}
	}

	private static void removeModifiers(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		AttributeInstance jump = player.getAttribute(Attributes.JUMP_STRENGTH);

		if (speed != null) {
			speed.removeModifier(LIMP);
			speed.removeModifier(STUMBLE);
		}

		if (jump != null) {
			jump.removeModifier(NO_JUMP);
		}
	}

	/** Puts the state into the player's attachments; they reach clients only when something changed. */
	private void publish(ServerPlayer player) {
		if (!this.attached) {
			return;
		}

		player.setAttached(PolnochAttachments.BODY, this.state);
		player.setAttached(PolnochAttachments.STAMINA, new StaminaState((int) Math.round(this.stamina * 100), this.exhausted));
	}
}
