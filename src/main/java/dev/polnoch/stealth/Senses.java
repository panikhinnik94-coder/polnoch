package dev.polnoch.stealth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import dev.polnoch.body.Body;
import dev.polnoch.core.TickBudget;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.net.StealthDebugPayload;
import dev.polnoch.objective.UseResult;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.block.CrateBlock;
import dev.polnoch.stealth.block.HidingBlock;
import dev.polnoch.stealth.block.LockerBlock;

/**
 * The stealth of a whole round: hiding spots and who is in them, how noises spread, and the questions enemies ask
 * (stage 4 builds its AI on them):
 *
 * <ul>
 *     <li>{@link #visibleFrom} — which players in play an eye at a point sees: their visibility ({@link Exposure}) gives
 *     the range at which they are seen, a ray gives the line of sight;</li>
 *     <li>{@link #audibleAt} — which recent noises reach a point and how strongly ({@link SoundField}; since stage 12
 *     over the rooms of the map, {@link RoomSound});</li>
 *     <li>{@link #findChance} — how likely a search of a hiding spot finds the player in it.</li>
 * </ul>
 *
 * <p>Getting into a locker or a crate is a held interaction ({@code stealth.hide_seconds}): the door opens, the player
 * gets in and is shut in, and the door closes, quietly ({@code noise_radius.door}). Getting out is the same hold, or a
 * click that bursts out with a bang ({@code door_slam}). Under a bed a player crawls, or holds the use button on the bed.
 */
public final class Senses {
	/** Noise fields are kept this long after their noise (enemies ask about the last moments). */
	static final int FIELD_TICKS = 60;
	/** The debug overlay is refreshed this often. */
	static final int DEBUG_EVERY = 5;
	/** A door or lid opened to let a player out shuts again after this. */
	static final int CLOSE_AFTER_TICKS = 10;
	/** How close a player must stand to get into a hiding spot. */
	static final double REACH = 3.0;

	private final Host host;
	private final Map<BlockPos, UUID> occupied = new HashMap<>();
	private final Map<Long, SoundField> fields = new HashMap<>();
	private final List<PendingClose> closing = new ArrayList<>();

	public Senses(Host host) {
		this.host = host;
	}

	/** What the round's senses need from the round. */
	public interface Host {
		ServerLevel level();

		BalanceDefinition balance();

		int playTicks();

		/** Players in play and in the round's level. */
		List<ServerPlayer> playersInPlay();

		Optional<Concealment> concealment(UUID player);

		Optional<Body> body(UUID player);

		/** Whether the player is in play and on their feet (may get into a hiding spot). */
		boolean able(UUID player);

		/** The latest noises of the round, oldest first. */
		List<Noise> noises();

		/** v0.6.3: the noises since the round had made {@code count} of them, oldest first. */
		default List<Noise> noisesSince(long count) {
			return noises().stream().filter(noise -> noise.serial() >= count).toList();
		}

		void noise(ServerPlayer player, NoiseKind kind, double radius, Vec3 pos);

		/** Whether something no eye sees through stands between two points (stage 5: the smoke of «Туман»). */
		default boolean blocksSight(Vec3 from, Vec3 to) {
			return false;
		}

		/** What the round's tick costs (stage 22): rays of sight and cells of sound count into it. */
		TickBudget budget();

		/** The rooms of the map where it stands (stage 12): noises spread over them. Empty: over the blocks. */
		default Optional<RoomGraph.Placed> rooms() {
			return Optional.empty();
		}
	}

	/** A player an eye sees, or could see. */
	public record Sighting(ServerPlayer player, double distance, Exposure exposure, double range, boolean lineOfSight) {
		/** Seen: in line of sight and within the range the player's visibility allows. */
		public boolean seen() {
			return this.lineOfSight && this.distance <= this.range;
		}
	}

	/** A noise that reaches a point. */
	public record Hearing(Noise noise, double strength) {
	}

	// --- Ticking -----------------------------------------------------------------------------------------

	public void tick() {
		int now = this.host.playTicks();
		Iterator<PendingClose> pending = this.closing.iterator();

		while (pending.hasNext()) {
			PendingClose close = pending.next();

			if (now >= close.at()) {
				pending.remove();

				if (!this.occupied.containsKey(close.spot())) {
					setShut(this.host.level(), close.spot(), true);
				}
			}
		}

		if (!this.fields.isEmpty()) {
			// v0.6.3: the log once a tick, not once for each field kept.
			List<Noise> noises = this.host.noises();
			this.fields.keySet().removeIf(serial -> noises.stream().noneMatch(noise -> noise.serial() == serial && now - noise.tick() <= FIELD_TICKS));
		}
		this.occupied.entrySet().removeIf(entry -> this.host.concealment(entry.getValue())
				.map(concealment -> !concealment.hiding().enclosed() || !entry.getKey().equals(concealment.spot())).orElse(true));
	}

	/** Forgets a player who left play (their hiding spot is free). */
	public void forget(UUID player) {
		this.occupied.values().removeIf(player::equals);
	}

	public boolean occupied(BlockPos spot) {
		return this.occupied.containsKey(spot);
	}

	// --- Hiding ------------------------------------------------------------------------------------------

	/** Getting into the hiding spot at {@code pos} (a locker, a crate, a bed), if the block is one. */
	public Optional<Interaction> enter(ServerPlayer player, BlockPos pos) {
		ServerLevel level = this.host.level();
		BlockState state = level.getBlockState(pos);

		if (!(state.getBlock() instanceof HidingBlock block)) {
			return Optional.empty();
		}

		HidingKind kind = block.kind();
		BlockPos spot = block.spot(state, pos);
		Direction front = block.front(state);
		String key = "hide:" + spot.toShortString();

		if (this.occupied.containsKey(spot)) {
			return Interaction.instant(key, Component.translatable("hud.polnoch.hint.hide.occupied"), clicker -> {
				knock(level, spot, kind);
				return UseResult.CONSUME;
			}).optional();
		}

		int ticks = Math.max(1, (int) Math.round(this.host.balance().stealth().hideSeconds() * 20));
		return Interaction.hold(key, Component.translatable("hud.polnoch.hint.hide." + kind.id()), Component.translatable("hud.polnoch.action.hide." + kind.id()),
						ticks, holder -> getIn(holder, kind, spot, front))
				.progress((holder, fraction) -> {
					if (kind.enclosed() && isShut(level, spot)) {
						setShut(level, spot, false);
						Sfx.play(level, spot, kind == HidingKind.LOCKER ? Sfx.LOCKER_OPEN : Sfx.CRATE_OPEN, SoundSource.BLOCKS);
					}
				})
				.cancel((holder, fraction) -> {
					if (kind.enclosed() && !this.occupied.containsKey(spot)) {
						setShut(level, spot, true);
					}
				})
				.valid(holder -> !this.occupied.containsKey(spot) && this.host.able(holder.getUUID()) && level.getBlockState(pos).getBlock() == state.getBlock()
						&& this.host.body(holder.getUUID()).map(body -> !body.burdened()).orElse(false)
						&& this.host.concealment(holder.getUUID()).map(concealment -> !concealment.hiding().enclosed()).orElse(false)
						&& holder.position().distanceTo(Vec3.atBottomCenterOf(spot)) <= REACH)
				.range(REACH + 2.0)
				.optional();
	}

	/** Getting out of a locker or crate: hold to get out quietly, click to burst out. */
	public Interaction leave(ServerPlayer player) {
		int ticks = Math.max(1, (int) Math.round(this.host.balance().stealth().hideSeconds() * 20));
		return Interaction.hold("hide:out", Component.translatable("hud.polnoch.hint.hide.out"), Component.translatable("hud.polnoch.action.hide.out"), ticks,
						holder -> getOut(holder, true))
				.tap(clicker -> getOut(clicker, false))
				.valid(holder -> this.host.concealment(holder.getUUID()).map(concealment -> concealment.hiding().enclosed()).orElse(false))
				.range(64.0)
				.build();
	}

	/** Puts the player in the spot: shut in a locker or crate, or lying under a bed. */
	public void getIn(ServerPlayer player, HidingKind kind, BlockPos spot, Direction front) {
		Optional<Concealment> concealment = this.host.concealment(player.getUUID());
		Optional<Body> body = this.host.body(player.getUUID());

		if (concealment.isEmpty() || body.isEmpty() || this.occupied.containsKey(spot)) {
			return;
		}

		ServerLevel level = this.host.level();
		Vec3 feet = feet(kind, spot);
		float yaw = front.toYRot();
		player.setSprinting(false);
		player.teleport(new TeleportTransition(level, feet, Vec3.ZERO, yaw, 0.0F, TeleportTransition.DO_NOTHING));

		if (kind.enclosed()) {
			this.occupied.put(spot.immutable(), player.getUUID());
			concealment.get().shutIn(player, body.get(), kind, spot, front, feet);
			setShut(level, spot, true);
			Sfx.play(level, spot, kind == HidingKind.LOCKER ? Sfx.LOCKER_CLOSE : Sfx.CRATE_CLOSE, SoundSource.BLOCKS);
		} else {
			concealment.get().tuckUnder(player, body.get(), spot);
			Sfx.play(level, spot, Sfx.COT_CREAK, SoundSource.BLOCKS);
		}

		this.host.noise(player, NoiseKind.DOOR, NoiseKind.DOOR.radius(this.host.balance().noiseRadius()), Vec3.atCenterOf(spot));
	}

	/**
	 * Lets a shut-in player out to the front of the spot: quietly ({@code noise_radius.door}) or bursting out with a bang
	 * ({@code door_slam}). Refused when the way out is blocked.
	 *
	 * @return whether the player got out
	 */
	public boolean getOut(ServerPlayer player, boolean quiet) {
		Optional<Concealment> concealment = this.host.concealment(player.getUUID());
		Optional<Body> body = this.host.body(player.getUUID());

		if (concealment.isEmpty() || body.isEmpty() || !concealment.get().hiding().enclosed()) {
			return false;
		}

		ServerLevel level = this.host.level();
		HidingKind kind = concealment.get().hiding();
		BlockPos spot = concealment.get().spot();
		Direction front = concealment.get().front();
		Vec3 out = Vec3.atBottomCenterOf(spot.relative(front));
		AABB box = player.getDimensions(Pose.STANDING).makeBoundingBox(out);

		if (!level.noCollision(player, box)) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.hide.blocked"));
			return false;
		}

		setShut(level, spot, false);
		this.closing.add(new PendingClose(spot.immutable(), this.host.playTicks() + CLOSE_AFTER_TICKS));
		this.occupied.remove(spot);
		concealment.get().clearHiding(player, body.get());
		player.teleport(new TeleportTransition(level, out, Vec3.ZERO, front.toYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
		BalanceDefinition.NoiseRadius radii = this.host.balance().noiseRadius();

		if (quiet) {
			Sfx.play(level, spot, kind == HidingKind.LOCKER ? Sfx.LOCKER_OPEN : Sfx.CRATE_OPEN, SoundSource.BLOCKS);
			this.host.noise(player, NoiseKind.DOOR, radii.door(), Vec3.atCenterOf(spot));
		} else {
			Sfx.play(level, spot, kind == HidingKind.LOCKER ? Sfx.LOCKER_BURST : Sfx.CRATE_BURST, SoundSource.BLOCKS);
			this.host.noise(player, NoiseKind.DOOR_SLAM, radii.doorSlam(), Vec3.atCenterOf(spot));
		}

		return true;
	}

	/**
	 * Takes a player out of their locker or crate without a sound, to the front of it (they fell unconscious in it, or an
	 * enemy found them there: stage 4).
	 */
	public void pullOut(ServerPlayer player) {
		Optional<Concealment> concealment = this.host.concealment(player.getUUID());
		Optional<Body> body = this.host.body(player.getUUID());

		if (concealment.isEmpty() || body.isEmpty() || !concealment.get().hiding().enclosed()) {
			return;
		}

		BlockPos spot = concealment.get().spot();
		Direction front = concealment.get().front();
		this.occupied.remove(spot);
		concealment.get().clearHiding(player, body.get());
		setShut(this.host.level(), spot, false);
		this.closing.removeIf(close -> close.spot().equals(spot));
		this.closing.add(new PendingClose(spot.immutable(), this.host.playTicks() + CLOSE_AFTER_TICKS));
		Vec3 out = Vec3.atBottomCenterOf(spot.relative(front));
		player.teleport(new TeleportTransition(this.host.level(), out, Vec3.ZERO, front.toYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
	}

	/**
	 * An enemy opens a locker or crate to look inside (stage 4): the door or lid opens with its sound. A player inside
	 * stays inside unless the enemy finds them ({@link #pullOut}).
	 */
	public void openFor(BlockPos spot) {
		ServerLevel level = this.host.level();
		BlockState state = level.getBlockState(spot);

		if (!(state.getBlock() instanceof HidingBlock block) || !block.kind().enclosed()) {
			return;
		}

		this.closing.removeIf(close -> close.spot().equals(spot));
		setShut(level, spot, false);
		Sfx.play(level, spot, block.kind() == HidingKind.LOCKER ? Sfx.LOCKER_OPEN : Sfx.CRATE_OPEN, SoundSource.BLOCKS);
	}

	/** The enemy that looked into a locker or crate shuts it again (whoever it did not find stays inside). */
	public void shutAfter(BlockPos spot) {
		ServerLevel level = this.host.level();
		BlockState state = level.getBlockState(spot);

		if (!(state.getBlock() instanceof HidingBlock block) || !block.kind().enclosed()) {
			return;
		}

		setShut(level, spot, true);
		Sfx.play(level, spot, block.kind() == HidingKind.LOCKER ? Sfx.LOCKER_CLOSE : Sfx.CRATE_CLOSE, SoundSource.BLOCKS);
	}

	/** Who is shut in the locker or crate at {@code spot}. */
	public Optional<UUID> occupant(BlockPos spot) {
		return Optional.ofNullable(this.occupied.get(spot));
	}

	/** Where a hidden player's feet are in a spot: in the middle of it, on the floor. */
	static Vec3 feet(HidingKind kind, BlockPos spot) {
		return new Vec3(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
	}

	private static boolean isShut(ServerLevel level, BlockPos spot) {
		BlockState state = level.getBlockState(spot);
		return state.getBlock() instanceof HidingBlock block && block.closed(state);
	}

	private static void setShut(ServerLevel level, BlockPos spot, boolean shut) {
		BlockState state = level.getBlockState(spot);

		if (state.getBlock() instanceof LockerBlock) {
			LockerBlock.setDoor(level, spot, !shut);
		} else if (state.getBlock() instanceof CrateBlock) {
			CrateBlock.setLid(level, spot, !shut);
		}
	}

	/** Someone is already inside: a knock on the door, and nothing else. */
	private static void knock(ServerLevel level, BlockPos spot, HidingKind kind) {
		Sfx.play(level, Vec3.atCenterOf(spot), kind == HidingKind.LOCKER ? Sfx.LOCKER_RATTLE : Sfx.CRATE_CLOSE, SoundSource.BLOCKS, 0.6F);
	}

	// --- What enemies ask --------------------------------------------------------------------------------

	/** Every player in play an eye at {@code eye} could see, nearest first, with whether they are seen. */
	public List<Sighting> visibleFrom(Vec3 eye) {
		List<Sighting> sightings = new ArrayList<>();

		for (ServerPlayer player : this.host.playersInPlay()) {
			sight(eye, player).ifPresent(sightings::add);
		}

		sightings.sort(Comparator.comparingDouble(Sighting::distance));
		return sightings;
	}

	/** What an eye at {@code eye} makes of one player (empty when the player is not in play here). */
	public Optional<Sighting> sight(Vec3 eye, ServerPlayer player) {
		Optional<Concealment> concealment = this.host.concealment(player.getUUID());

		if (concealment.isEmpty() || !concealment.get().attached() || player.level() != this.host.level()) {
			return Optional.empty();
		}

		Exposure exposure = concealment.get().exposure();
		double distance = eye.distanceTo(player.getEyePosition());
		return Optional.of(new Sighting(player, distance, exposure, exposure.range(this.host.balance()), lineOfSight(eye, player, concealment.get())));
	}

	/**
	 * Whether nothing solid stands between the eye and the player. A player shut in a locker or crate is seen through
	 * its front (its louvres and gaps): the ray goes to the middle of the spot's front side.
	 */
	public boolean lineOfSight(Vec3 eye, ServerPlayer player, Concealment concealment) {
		if (this.host.blocksSight(eye, player.getEyePosition())) {
			return false;
		}

		List<Vec3> targets = new ArrayList<>();

		if (concealment.hiding().enclosed() && concealment.spot() != null && concealment.front() != null) {
			BlockPos spot = concealment.spot();
			Direction front = concealment.front();
			double height = concealment.hiding() == HidingKind.LOCKER ? 1.5 : 0.5;
			targets.add(new Vec3(spot.getX() + 0.5 + front.getStepX() * 0.55, spot.getY() + height, spot.getZ() + 0.5 + front.getStepZ() * 0.55));
		} else {
			targets.add(player.getEyePosition());
			targets.add(player.getBoundingBox().getCenter());
			targets.add(player.position().add(0.0, 0.3, 0.0));
		}

		for (Vec3 target : targets) {
			this.host.budget().add(TickBudget.Work.SIGHT_RAYS, 1);
			BlockHitResult hit = this.host.level().clip(new ClipContext(eye, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));

			if (hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceTo(eye) >= eye.distanceTo(target) - 0.05) {
				return true;
			}
		}

		return false;
	}

	/** Every noise since {@code sinceSerial} that reaches {@code ear}, loudest first. */
	public List<Hearing> audibleAt(Vec3 ear, long sinceSerial) {
		List<Hearing> heard = new ArrayList<>();

		for (Noise noise : this.host.noisesSince(sinceSerial)) {
			if (noise.pos().distanceTo(ear) > noise.radius()) {
				continue;
			}

			SoundField field = field(noise);
			double strength = field.strength(ear);
			this.host.budget().add(TickBudget.Work.SOUND_CELLS, field.takeWork());

			if (strength > 0.0) {
				heard.add(new Hearing(noise, strength));
			}
		}

		heard.sort(Comparator.comparingDouble(Hearing::strength).reversed());
		return heard;
	}

	/**
	 * How a noise spreads (made once, kept while the noise is fresh): over the rooms of the map (stage 12, {@link
	 * RoomSound}), or through the blocks on a map without rooms and off them ({@link SoundField#flood}).
	 */
	public SoundField field(Noise noise) {
		SoundField field = this.fields.get(noise.serial());

		if (field == null) {
			BalanceDefinition.Stealth rules = this.host.balance().stealth();
			field = this.host.rooms().flatMap(rooms -> RoomSound.spread(this.host.level(), rooms, noise.pos(), noise.radius(), rules))
					.orElseGet(() -> SoundField.flood(this.host.level(), noise.pos(), noise.radius(), rules));
			this.fields.put(noise.serial(), field);
			this.host.budget().add(TickBudget.Work.SOUND_CELLS, field.takeWork());
		}

		return field;
	}

	/**
	 * How likely a search of the player's hiding spot finds them: {@code hiding_search.base_find_chance},
	 * {@code hold_breath_find_chance} while they hold the breath, plus {@code seen_entering_bonus} if the searcher saw
	 * them get in. A player who is not hidden is simply found.
	 */
	public double findChance(ServerPlayer player, boolean seenEntering) {
		Optional<Concealment> concealment = this.host.concealment(player.getUUID());

		if (concealment.isEmpty() || !concealment.get().hiding().hidden()) {
			return 1.0;
		}

		BalanceDefinition.HidingSearch rules = this.host.balance().hidingSearch();
		double chance = concealment.get().holdingBreath() ? rules.holdBreathFindChance() : rules.baseFindChance();
		return Math.clamp(chance + (seenEntering || concealment.get().seenEntering() ? rules.seenEnteringBonus() : 0.0), 0.0, 1.0);
	}

	/**
	 * The voice as a noise (the hook for Simple Voice Chat, stage 10): {@code loudness} 0–1 maps to
	 * {@code noise_radius.voice_min}–{@code voice_max}.
	 */
	public Noise voice(ServerPlayer player, double loudness) {
		BalanceDefinition.NoiseRadius radii = this.host.balance().noiseRadius();
		double radius = radii.voiceMin() + (radii.voiceMax() - radii.voiceMin()) * Math.clamp(loudness, 0.0, 1.0);
		this.host.noise(player, NoiseKind.VOICE, radius, player.getEyePosition());
		List<Noise> noises = this.host.noises();
		return noises.getLast();
	}

	// --- Debug overlay -----------------------------------------------------------------------------------

	/** Whether the overlay is due this tick. */
	public boolean debugDue() {
		return this.host.playTicks() % DEBUG_EVERY == 0;
	}

	/** What the debug overlay shows: every player in play and the noises of the last seconds. */
	public StealthDebugPayload debugPayload() {
		List<StealthDebugPayload.PlayerLine> players = new ArrayList<>();
		BalanceDefinition balance = this.host.balance();

		for (ServerPlayer player : this.host.playersInPlay()) {
			this.host.concealment(player.getUUID()).filter(Concealment::attached).ifPresent(concealment -> {
				Exposure exposure = concealment.exposure();
				players.add(new StealthDebugPayload.PlayerLine(player.getId(), player.getName().getString(), exposure.percent(),
						(int) Math.round(exposure.range(balance) * 10), exposure.light(), exposure.low(), exposure.motion().ordinal(),
						exposure.hiding().ordinal(), (int) Math.round(concealment.lastNoise() * 10), (int) Math.round(concealment.breath() * 100),
						concealment.holdingBreath()));
			});
		}

		List<StealthDebugPayload.NoiseLine> noises = new ArrayList<>();
		int now = this.host.playTicks();

		for (Noise noise : this.host.noises()) {
			int age = now - noise.tick();

			if (age <= FIELD_TICKS) {
				String source = noise.source().flatMap(id -> this.host.playersInPlay().stream().filter(player -> player.getUUID().equals(id)).findFirst())
						.map(player -> player.getName().getString()).orElse("");
				noises.add(new StealthDebugPayload.NoiseLine(noise.pos(), noise.kind().ordinal(), (int) Math.round(noise.radius() * 10), age, source));
			}
		}

		return new StealthDebugPayload(players, noises);
	}

	private record PendingClose(BlockPos spot, int at) {
	}
}
