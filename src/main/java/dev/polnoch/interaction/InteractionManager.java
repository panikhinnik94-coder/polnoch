package dev.polnoch.interaction;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;

import dev.polnoch.Polnoch;
import dev.polnoch.net.HandsPayload;
import dev.polnoch.net.InteractionHudPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.UseReleasedPayload;
import dev.polnoch.objective.UseResult;

/**
 * Runs what players do with the use button (right click) on blocks, entities and the air, for every system that
 * offers interactions ({@link InteractionProvider}): doors, the objects of a round, unconscious teammates.
 *
 * <ul>
 *     <li><b>Aim and hints.</b> Every {@value #HINT_EVERY} ticks the server looks along each player's view and sends the hint
 *     for what is there ({@link InteractionHudPayload}).</li>
 *     <li><b>Instant and held.</b> An instant interaction happens on the click. A held one starts a hold: the player keeps
 *     the button down for its ticks while the ring fills. Releasing within {@value #TAP_TICKS} ticks is a short click,
 *     which can do something else (a door is pushed open instead of being opened quietly).</li>
 *     <li><b>Holding.</b> A held button makes the game repeat the click every 4 ticks; the client of the mod also says
 *     when the button is let go ({@link UseReleasedPayload}). Without that word, {@value #RELEASE_TICKS} ticks without a
 *     click mean the button is up.</li>
 *     <li><b>Interruptions.</b> Damage, walking away from the target and the target changing stop a hold. After any
 *     interaction ends, clicks are ignored until the button is let go, so a held button never repeats it.</li>
 *     <li><b>The hands key</b> (v0.5.1, E in a round, {@link HandsPayload}): held, it runs what is done slowly by hand
 *     ({@link InteractionProvider#findHands}); the client says it is down every few ticks and when it goes up. The hold
 *     is the same as a held use button — the ring, the interruptions — and the use button does not end it.</li>
 * </ul>
 */
public final class InteractionManager {
	/** A release within this many ticks of the press is a short click. */
	public static final int TAP_TICKS = 5;
	/** Without a release message, this many ticks without a click mean the button is up. */
	public static final int RELEASE_TICKS = 8;
	/** How often hints are refreshed. */
	public static final int HINT_EVERY = 2;
	private static final int MESSAGE_TICKS = 40;

	private static final List<InteractionProvider> PROVIDERS = new CopyOnWriteArrayList<>();
	private static final Map<MinecraftServer, InteractionManager> MANAGERS = new ConcurrentHashMap<>();

	private final MinecraftServer server;
	private final Map<UUID, Session> sessions = new HashMap<>();
	private long tick;

	private InteractionManager(MinecraftServer server) {
		this.server = server;
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> MANAGERS.put(server, new InteractionManager(server)));
		ServerLifecycleEvents.SERVER_STOPPING.register(MANAGERS::remove);
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			InteractionManager manager = MANAGERS.get(server);

			if (manager != null) {
				manager.tick();
			}
		});
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> player instanceof ServerPlayer serverPlayer && !level.isClientSide()
				? get(serverPlayer).map(manager -> manager.onUse(serverPlayer, hand, new InteractionTarget.OfBlock(hit.getBlockPos())))
						.orElse(InteractionResult.PASS)
				: InteractionResult.PASS);
		UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> player instanceof ServerPlayer serverPlayer && !level.isClientSide()
				? get(serverPlayer).map(manager -> manager.onUse(serverPlayer, hand, InteractionTarget.OfEntity.of(entity))).orElse(InteractionResult.PASS)
				: InteractionResult.PASS);
		UseItemCallback.EVENT.register((player, level, hand) -> player instanceof ServerPlayer serverPlayer && !level.isClientSide()
				? get(serverPlayer).map(manager -> manager.onUse(serverPlayer, hand, InteractionTarget.Nothing.INSTANCE)).orElse(InteractionResult.PASS)
				: InteractionResult.PASS);
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (entity instanceof ServerPlayer player && damageTaken > 0) {
				get(player).ifPresent(manager -> manager.interrupt(player, "message.polnoch.interaction.hurt"));
			}
		});
		ServerPlayerEvents.LEAVE.register(player -> get(player).ifPresent(manager -> manager.sessions.remove(player.getUUID())));
		ServerPlayNetworking.registerGlobalReceiver(UseReleasedPayload.TYPE, (payload, context) ->
				get(context.player()).ifPresent(manager -> manager.release(context.player())));
		ServerPlayNetworking.registerGlobalReceiver(HandsPayload.TYPE, (payload, context) ->
				get(context.player()).ifPresent(manager -> manager.hands(context.player(), payload.down())));
	}

	/** Adds a provider; providers are asked in the order they were added. */
	public static void register(InteractionProvider provider) {
		PROVIDERS.add(provider);
	}

	public static Optional<InteractionManager> get(MinecraftServer server) {
		return Optional.ofNullable(MANAGERS.get(server));
	}

	public static Optional<InteractionManager> get(ServerPlayer player) {
		return get(player.level().getServer());
	}

	// --- Entry points ------------------------------------------------------------------------------------

	/** What the player can do with the target now (the first provider that answers). */
	public Optional<Interaction> find(ServerPlayer player, InteractionTarget target) {
		for (InteractionProvider provider : PROVIDERS) {
			Optional<Interaction> found = provider.find(player, target);

			if (found.isPresent()) {
				return found;
			}
		}

		return Optional.empty();
	}

	private InteractionResult onUse(ServerPlayer player, InteractionHand hand, InteractionTarget target) {
		if (player.isSpectator()) {
			return InteractionResult.PASS;
		}

		Session session = session(player);

		if (hand != InteractionHand.MAIN_HAND) {
			// The main hand already handled the click; the off hand never starts anything.
			return session.active != null || session.blocked ? InteractionResult.CONSUME : InteractionResult.PASS;
		}

		return switch (use(player, target)) {
			case IGNORED, PASS -> InteractionResult.PASS;
			case CONSUME -> InteractionResult.SUCCESS;
		};
	}

	/**
	 * A click of the use button on a target (also called again for every repeat of a held button). Tests call this
	 * to press and hold, and {@link #release} to let go.
	 *
	 * @return {@link UseResult#IGNORED} when nothing here is ours (the game handles the click), {@link UseResult#PASS}
	 *         when an instant interaction ran and the block may still do its own thing, {@link UseResult#CONSUME} otherwise
	 */
	public UseResult use(ServerPlayer player, InteractionTarget target) {
		Session session = session(player);
		session.lastUse = this.tick;

		if (session.active != null || session.blocked) {
			return UseResult.CONSUME;
		}

		Optional<Interaction> found = find(player, target);

		if (found.isEmpty()) {
			return UseResult.IGNORED;
		}

		Interaction interaction = found.get();

		if (interaction.isInstant()) {
			UseResult result = interaction.runInstant(player);

			if (result != UseResult.IGNORED) {
				session.blocked = true;
			}

			sendHud(player, session, true);
			return result;
		}

		session.active = new Active(interaction, target);
		sendHud(player, session, true);
		return UseResult.CONSUME;
	}

	/**
	 * What the hands key does with the target now (the first provider that answers): v0.5.1, slow work by hand — an armed
	 * bear trap sprung.
	 */
	public Optional<Interaction> findHands(ServerPlayer player, InteractionTarget target) {
		for (InteractionProvider provider : PROVIDERS) {
			Optional<Interaction> found = provider.findHands(player, target);

			if (found.isPresent()) {
				return found;
			}
		}

		return Optional.empty();
	}

	/**
	 * v0.5.1: the hands key (E in a round) is down — sent again every few ticks while it stays down — or went up. Down, it
	 * starts a hold on what the player looks at, when the hands can do something with it ({@link #findHands}); up, that
	 * hold stops. Tests call this to hold the key.
	 */
	public void hands(ServerPlayer player, boolean down) {
		Session session = session(player);
		boolean fresh = down && !session.handsHeld;
		session.handsHeld = down;

		if (!down) {
			session.blocked = false;
			Active active = session.active;

			if (active != null && active.hands) {
				session.active = null;
				active.interaction.runCancel(player, active.fraction());
				sendHud(player, session, true);
			}

			return;
		}

		session.lastUse = this.tick;

		if (session.active != null || session.blocked || player.isSpectator()) {
			return;
		}

		InteractionTarget target = aim(player);
		Optional<Interaction> found = findHands(player, target);

		if (found.isEmpty() || found.get().isInstant()) {
			if (fresh) {
				// Nothing for the hands here: the key is the inventory's, and there is no backpack in a trial (the line over
				// the kit, as before v0.5.1, when the client said it itself).
				player.sendOverlayMessage(Component.translatable("message.polnoch.gear.inventory_closed", Component.keybind("key.inventory")));
			}

			return;
		}

		session.active = new Active(found.get(), target, true);
		sendHud(player, session, true);
	}

	/** The player let go of the use button: a short click runs its tap action, a hold stops. */
	public void release(ServerPlayer player) {
		Session session = this.sessions.get(player.getUUID());

		if (session == null) {
			return;
		}

		if (session.active != null && session.active.hands) {
			// v0.5.1: the hands key holds; the use button going up has nothing to do with it.
			return;
		}

		session.blocked = false;
		session.lastUse = Long.MIN_VALUE / 2;
		Active active = session.active;

		if (active == null) {
			return;
		}

		session.active = null;

		if (active.elapsed < TAP_TICKS && active.interaction.hasTap()) {
			active.interaction.runTap(player);
		} else {
			active.interaction.runCancel(player, active.fraction());
		}

		sendHud(player, session, true);
	}

	/** Stops the player's hold, if any, and shows why (a lang key). */
	public void interrupt(ServerPlayer player, String reasonKey) {
		Session session = this.sessions.get(player.getUUID());

		if (session == null || session.active == null) {
			return;
		}

		Active active = session.active;
		session.active = null;
		session.blocked = true;
		active.interaction.runCancel(player, active.fraction());
		session.message = Component.translatable(reasonKey);
		session.messageTicks = MESSAGE_TICKS;
		sendHud(player, session, true);
	}

	/** The running hold of a player: its interaction and ticks held. */
	public Optional<Holding> holding(ServerPlayer player) {
		Session session = this.sessions.get(player.getUUID());
		return session == null || session.active == null ? Optional.empty()
				: Optional.of(new Holding(session.active.interaction, session.active.target, session.active.elapsed));
	}

	/** What the server last showed the player under the crosshair (tests). */
	public Optional<InteractionHudPayload> shown(ServerPlayer player) {
		Session session = this.sessions.get(player.getUUID());
		return session == null ? Optional.empty() : Optional.ofNullable(session.lastHud);
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	private void tick() {
		this.tick++;

		for (Map.Entry<UUID, Session> entry : List.copyOf(this.sessions.entrySet())) {
			ServerPlayer player = this.server.getPlayerList().getPlayer(entry.getKey());

			if (player == null) {
				this.sessions.remove(entry.getKey());
				continue;
			}

			try {
				tickSession(player, entry.getValue());
			} catch (RuntimeException e) {
				Polnoch.LOGGER.error("Interaction of {} failed and is dropped", player.getName().getString(), e);
				entry.getValue().active = null;
				entry.getValue().blocked = true;
			}
		}

		if (this.tick % HINT_EVERY == 0) {
			for (ServerPlayer player : this.server.getPlayerList().getPlayers()) {
				if (!player.isSpectator() || this.sessions.containsKey(player.getUUID())) {
					sendHud(player, session(player), false);
				}
			}
		}
	}

	private void tickSession(ServerPlayer player, Session session) {
		if (session.messageTicks > 0 && --session.messageTicks == 0) {
			session.message = Component.empty();
		}

		if (session.blocked && session.active == null && this.tick - session.lastUse > RELEASE_TICKS) {
			session.blocked = false;
		}

		Active active = session.active;

		if (active == null) {
			return;
		}

		if (this.tick - session.lastUse > RELEASE_TICKS) {
			if (active.hands) {
				hands(player, false);
			} else {
				release(player);
			}

			return;
		}

		if (active.interaction.finished(player)) {
			session.active = null;
			session.blocked = true;
			active.interaction.runComplete(player);
			sendHud(player, session, true);
			return;
		}

		if (player.isSpectator() || !active.interaction.stillValid(player) || tooFar(player, active)) {
			interrupt(player, "message.polnoch.interaction.lost");
			return;
		}

		active.elapsed++;

		if (active.elapsed >= TAP_TICKS || !active.interaction.hasTap()) {
			active.interaction.runProgress(player, active.fraction());
		}

		if (active.elapsed >= active.interaction.holdTicks()) {
			session.active = null;
			session.blocked = true;
			active.interaction.runComplete(player);
			sendHud(player, session, true);
		}
	}

	private boolean tooFar(ServerPlayer player, Active active) {
		Optional<Vec3> center = active.target.center(player.level());
		return center.isPresent() && player.getEyePosition().distanceTo(center.get()) > active.interaction.range();
	}

	// --- Aim and HUD ---------------------------------------------------------------------------------------

	/** The block or entity the player looks at within reach; {@link InteractionTarget.Nothing} when none. */
	public static InteractionTarget aim(ServerPlayer player) {
		ServerLevel level = player.level();
		Vec3 eye = player.getEyePosition();
		Vec3 look = player.getViewVector(1.0F);
		double blockRange = player.blockInteractionRange();
		double entityRange = player.entityInteractionRange();
		BlockHitResult block = level.clip(new ClipContext(eye, eye.add(look.scale(blockRange)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
		double blockDistance = block.getType() == HitResult.Type.MISS ? Double.MAX_VALUE : block.getLocation().distanceTo(eye);
		Vec3 reach = eye.add(look.scale(entityRange));
		AABB search = player.getBoundingBox().expandTowards(look.scale(entityRange)).inflate(1.0);
		EntityHitResult entity = ProjectileUtil.getEntityHitResult(player, eye, reach, search,
				candidate -> candidate != player && !candidate.isSpectator() && candidate.isPickable(), entityRange * entityRange);

		if (entity != null && entity.getLocation().distanceTo(eye) < blockDistance) {
			return InteractionTarget.OfEntity.of(entity.getEntity());
		}

		return block.getType() == HitResult.Type.MISS ? InteractionTarget.Nothing.INSTANCE : new InteractionTarget.OfBlock(block.getBlockPos());
	}

	private void sendHud(ServerPlayer player, Session session, boolean force) {
		InteractionTarget target = aim(player);
		Optional<Interaction> aimed = player.isSpectator() ? Optional.empty() : find(player, target);

		if (aimed.isEmpty() && !(target instanceof InteractionTarget.Nothing) && !player.isSpectator()) {
			// Nothing usable where the player looks; something may still be possible without a target (getting up).
			aimed = find(player, InteractionTarget.Nothing.INSTANCE);
		}

		Component hint = aimed.map(Interaction::hint).orElse(Component.empty());
		Active active = session.active;
		int kind = InteractionHudPayload.NONE;
		BlockPos block = BlockPos.ZERO;
		int entity = -1;

		if (aimed.isPresent() && target instanceof InteractionTarget.OfBlock(BlockPos pos)) {
			kind = InteractionHudPayload.BLOCK;
			block = pos;
		} else if (aimed.isPresent() && target instanceof InteractionTarget.OfEntity(int id)) {
			kind = InteractionHudPayload.ENTITY;
			entity = id;
		}

		InteractionHudPayload payload = new InteractionHudPayload(hint, active == null ? Component.empty() : active.interaction.label(),
				active == null ? 0 : active.elapsed, active == null ? 0 : active.interaction.holdTicks(),
				active != null && active.interaction.hasTap() ? TAP_TICKS : 0, kind, block, entity, session.message);
		HudKey key = new HudKey(payload.hint(), payload.label(), payload.duration(), payload.targetKind(), payload.block(), payload.entity(),
				payload.message(), active == null ? 0 : System.identityHashCode(active));

		if (force || !key.equals(session.hudKey)) {
			session.hudKey = key;
			session.lastHud = payload;
			PolnochNetwork.send(player, payload);
		}
	}

	private Session session(ServerPlayer player) {
		return this.sessions.computeIfAbsent(player.getUUID(), id -> new Session());
	}

	/**
	 * A running hold.
	 *
	 * @param interaction what is held
	 * @param target      on what
	 * @param ticks       ticks held so far
	 */
	public record Holding(Interaction interaction, InteractionTarget target, int ticks) {
	}

	/** The HUD fields whose change is worth a packet (the ring moves on by itself on the client). */
	private record HudKey(Component hint, Component label, int duration, int kind, BlockPos block, int entity, Component message, int hold) {
	}

	private static final class Session {
		private Active active;
		private boolean blocked;
		private long lastUse = Long.MIN_VALUE / 2;
		private HudKey hudKey;
		private InteractionHudPayload lastHud;
		private Component message = Component.empty();
		private int messageTicks;
		/** v0.5.1: the hands key is held (a press is fresh when it was not). */
		private boolean handsHeld;
	}

	private static final class Active {
		private final Interaction interaction;
		private final InteractionTarget target;
		/** v0.5.1: held with the hands key, not the use button. */
		private final boolean hands;
		private int elapsed;

		private Active(Interaction interaction, InteractionTarget target) {
			this(interaction, target, false);
		}

		private Active(Interaction interaction, InteractionTarget target, boolean hands) {
			this.interaction = interaction;
			this.target = target;
			this.hands = hands;
		}

		private double fraction() {
			return Math.min(1.0, (double) this.elapsed / Math.max(1, this.interaction.holdTicks()));
		}
	}
}
