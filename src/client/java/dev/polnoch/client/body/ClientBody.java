package dev.polnoch.client.body;

import java.util.Optional;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.body.BodyPoses;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.Motion;
import dev.polnoch.body.MotionPlanner;
import dev.polnoch.body.StaminaState;
import dev.polnoch.client.enemy.ClientEnemies;
import dev.polnoch.net.BodyRulesPayload;
import dev.polnoch.net.MovePayload;
import dev.polnoch.net.MoveRejectedPayload;
import dev.polnoch.player.PolnochAttachments;

/**
 * The local player's body on the client: it starts the moves from the keys and makes them at once, without waiting
 * for the server (which plans the same move from the same place and confirms or refuses it).
 *
 * <ul>
 *     <li><b>Vault</b>: jump while walking forward into an obstacle between knee and chest height (up to
 *     {@code moves.vault_max_height}) with a floor behind it.</li>
 *     <li><b>Slide</b>: crouch while sprinting forward.</li>
 *     <li><b>Crawl</b>: walk crouching into a gap too low to crouch through; the crawl ends where there is room to
 *     crouch again.</li>
 * </ul>
 *
 * <p>No move starts while the player carries a load ({@link BodyState#burdened()}): the server would refuse it.
 *
 * <p>Other players' poses come from their {@code polnoch:body} attachment, which the server keeps for everyone.
 */
public final class ClientBody implements BodyPoses.Client {
	private static final ClientBody INSTANCE = new ClientBody();
	/** A crouch this soon after sprinting still starts a slide (crouching itself stops the sprint). */
	private static final int SLIDE_AFTER_SPRINT_TICKS = 4;

	private BodyRulesPayload rules;
	private LocalPlayer owner;
	private Motion motion = Motion.NONE;
	private MotionPlanner.VaultPath vault;
	private float slideYaw;
	private int moveTick;
	private boolean wasJump = true;
	private boolean wasShift = true;
	private int sinceSprint = 1000;

	private ClientBody() {
	}

	public static void init() {
		BodyPoses.setClient(INSTANCE);
		ClientPlayNetworking.registerGlobalReceiver(BodyRulesPayload.TYPE, (payload, context) -> INSTANCE.rules = payload);
		ClientPlayNetworking.registerGlobalReceiver(MoveRejectedPayload.TYPE, (payload, context) -> INSTANCE.rejected(payload.motion()));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> {
			INSTANCE.reset();
			INSTANCE.rules = null;
			INSTANCE.owner = null;
		});
	}

	public static ClientBody get() {
		return INSTANCE;
	}

	/** The local player's move now. */
	public Motion motion() {
		return this.motion;
	}

	/** How far the running vault or slide is, 0–1 (0 without one). */
	public float moveProgress(float partialTick) {
		int ticks = switch (this.motion) {
			case VAULT -> this.vault == null ? 0 : this.vault.ticks();
			case SLIDE -> this.rules == null ? 0 : this.rules.slideTicks();
			default -> 0;
		};

		return ticks <= 0 ? 0.0F : Math.clamp((this.moveTick + partialTick) / ticks, 0.0F, 1.0F);
	}

	/** The body state the server keeps for a player, or empty outside a round. */
	public static Optional<BodyState> state(Player player) {
		return Optional.ofNullable(player.getAttached(PolnochAttachments.BODY));
	}

	/** The local player's stamina (full outside a round). */
	public static StaminaState stamina(Player player) {
		StaminaState stamina = player.getAttached(PolnochAttachments.STAMINA);
		return stamina == null ? StaminaState.FULL : stamina;
	}

	// --- BodyPoses.Client ----------------------------------------------------------------------------------

	@Override
	public boolean forceProne(Player player) {
		BodyState state = player.getAttached(PolnochAttachments.BODY);

		if (state == null) {
			return false;
		}

		if (player instanceof LocalPlayer local) {
			return state.downed() || state.hiding().prone() || local == this.owner && this.motion != Motion.NONE;
		}

		return state.prone();
	}

	@Override
	public boolean overrideTravel(Player player) {
		if (!(player instanceof LocalPlayer local) || local != Minecraft.getInstance().player) {
			return false;
		}

		if (local != this.owner) {
			// A new player object (joined, respawned, changed dimension): nothing of the old one carries over.
			reset();
			this.owner = local;
		}

		Input keys = local.input.keyPresses;
		boolean jumpPressed = keys.jump() && !this.wasJump;
		boolean shiftPressed = keys.shift() && !this.wasShift;
		this.wasJump = keys.jump();
		this.wasShift = keys.shift();
		this.sinceSprint = local.isSprinting() ? 0 : Math.min(1000, this.sinceSprint + 1);
		BodyState state = local.getAttached(PolnochAttachments.BODY);

		if (state != null && (state.hiding().enclosed() || state.grabbed()) && !local.isSpectator()) {
			// Shut in a locker or crate, or held by an enemy: the body does not move at all (the server holds it there too).
			// A grabbed player struggles with the jump key.
			if (state.grabbed() && jumpPressed) {
				ClientEnemies.struggle();
			}

			if (this.motion != Motion.NONE) {
				reset();
				BodyPoses.refresh(local);
			}

			local.setDeltaMovement(Vec3.ZERO);
			local.setSprinting(false);
			return true;
		}

		if (state == null || state.downed() || this.rules == null || local.isSpectator() || local.isPassenger() || local.getAbilities().flying) {
			if (this.motion != Motion.NONE) {
				reset();
				BodyPoses.refresh(local);
			}

			return false;
		}

		return switch (this.motion) {
			case VAULT -> followVault(local);
			case SLIDE -> followSlide(local);
			case PRONE -> {
				keepCrawling(local, keys);
				yield false;
			}
			case NONE -> !state.burdened() && start(local, keys, jumpPressed, shiftPressed);
		};
	}

	// --- Moves ---------------------------------------------------------------------------------------------

	private boolean start(LocalPlayer player, Input keys, boolean jumpPressed, boolean shiftPressed) {
		if (!player.onGround() || player.isInWater() || !keys.forward()) {
			return false;
		}

		int stamina = stamina(player).percent();

		if (jumpPressed && !keys.shift() && stamina >= this.rules.vaultCost()) {
			Optional<MotionPlanner.VaultPath> path = MotionPlanner.planVault(player.level(), player, player.position(), player.getYRot(),
					this.rules.vaultMaxHeight(), this.rules.vaultTicks());

			if (path.isPresent()) {
				this.vault = path.get();
				begin(player, Motion.VAULT);
				return followVault(player);
			}
		}

		if (shiftPressed && this.sinceSprint <= SLIDE_AFTER_SPRINT_TICKS && stamina >= this.rules.slideCost()) {
			this.slideYaw = player.getYRot();
			player.setSprinting(false);
			begin(player, Motion.SLIDE);
			return followSlide(player);
		}

		if (keys.shift() && MotionPlanner.lowGapAhead(player.level(), player, player.position(), player.getYRot())) {
			begin(player, Motion.PRONE);
		}

		return false;
	}

	private void begin(LocalPlayer player, Motion next) {
		this.motion = next;
		this.moveTick = 0;
		send(player, next);
		BodyPoses.refresh(player);
	}

	private boolean followVault(LocalPlayer player) {
		if (this.vault == null) {
			end(player);
			return false;
		}

		MotionPlanner.followVault(player, this.vault, this.moveTick);
		this.moveTick++;

		if (this.moveTick >= this.vault.ticks()) {
			end(player);
		}

		return true;
	}

	private boolean followSlide(LocalPlayer player) {
		MotionPlanner.followSlide(player, this.slideYaw, this.rules.slideSpeed(), this.moveTick, this.rules.slideTicks());
		this.moveTick++;

		if (this.moveTick >= this.rules.slideTicks() || player.horizontalCollision) {
			end(player);
		}

		return true;
	}

	/** Crawling goes on while there is no room to crouch, or while crouching on into a low gap. */
	private void keepCrawling(LocalPlayer player, Input keys) {
		boolean roomToCrouch = MotionPlanner.crouchFits(player.level(), player, player.position());

		if (roomToCrouch && !(keys.shift() && MotionPlanner.lowGapAhead(player.level(), player, player.position(), player.getYRot()))) {
			this.motion = Motion.NONE;
			send(player, Motion.NONE);
			BodyPoses.refresh(player);
		}
	}

	/** A vault or slide is over: stand up, or keep crawling if it ended somewhere low. */
	private void end(LocalPlayer player) {
		Motion next = MotionPlanner.crouchFits(player.level(), player, player.position()) ? Motion.NONE : Motion.PRONE;
		this.motion = next;
		this.vault = null;
		this.moveTick = 0;
		send(player, next);
		BodyPoses.refresh(player);
	}

	private void rejected(Motion refused) {
		LocalPlayer player = this.owner;

		if (player == null || this.motion != refused) {
			return;
		}

		this.motion = MotionPlanner.crouchFits(player.level(), player, player.position()) ? Motion.NONE : Motion.PRONE;
		this.vault = null;
		this.moveTick = 0;
		BodyPoses.refresh(player);
	}

	private void reset() {
		this.motion = Motion.NONE;
		this.vault = null;
		this.moveTick = 0;
	}

	private static void send(LocalPlayer player, Motion motion) {
		if (ClientPlayNetworking.canSend(MovePayload.TYPE)) {
			Vec3 pos = player.position();
			ClientPlayNetworking.send(new MovePayload(motion, pos, player.getYRot()));
		}
	}
}
