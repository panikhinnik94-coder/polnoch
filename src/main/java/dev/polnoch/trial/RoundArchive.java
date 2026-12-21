package dev.polnoch.trial;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.archive.ParquetBlock;
import dev.polnoch.archive.ReadingLampBlock;
import dev.polnoch.archive.StackShelfBlock;
import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.net.SilencePayload;
import dev.polnoch.objective.CaseFile;
import dev.polnoch.objective.UseResult;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trap.TrapKind;

/**
 * Stage 17, «Архив «Тишина»»: the archive's own things in a round, a part of the round ({@code archive}). It wakes on a map
 * that has them (mobile stacks, creaky boards or cracked racks; {@link #active}) and sleeps on every other.
 *
 * <ul>
 * <li><b>The scale of silence</b> («на всю карту «шкала тишины»: каждый звук сверх порога притягивает её»): every noise a
 *     player makes anywhere lifts the scale by how far it carries over {@link #QUIET_RADIUS} blocks; in a stretch of {@link
 *     #WINDOW} ticks the loudest counts, not how many there were — four who walk are no louder than one. The threshold is
 *     {@link #LOUD_RADIUS} blocks: a noise that carries less far lifts the scale only so high ({@link #cap}) — a plain step
 *     to its half, however long one walks —, a louder one breaks the silence. Left alone it falls by {@link #FALL} a second.
 *     Full, it calls: whoever hears the silence ({@code behavior.hears_silence}, the Librarian) comes to that last noise
 *     from anywhere on the map; before she is out, the nearest archivist does. The players see the scale under their
 *     crosshair ({@link SilencePayload}).</li>
 * <li><b>Creaky boards</b> («скрипучие доски можно заметить глазом»): a risen board of the parquet ({@link ParquetBlock})
 *     groans under an upright foot ({@code noise_radius.creak}), under a creeping one half as loud. Under the enemies the
 *     boards creak too: one hears them come.</li>
 * <li><b>The mobile stacks</b> ({@link MobileStacks}): their wheels.</li>
 * <li><b>Racks that come down</b> («обрушения стеллажей меняют маршруты»): a cracked rack (object and zone {@code
 *     collapse_<n>}) that hears a noise of {@link #SHAKE_NOISE} blocks nearer than {@link #SHAKE_REACH} groans for {@link
 *     #FALL_TICKS} ticks and comes down across its aisle: whoever stayed is hurt and thrown out of it, the aisle is
 *     shut for good. The map keeps a way round every one of them, and round them all at once.</li>
 * <li><b>Reading lamps</b>: a click lights one or puts it out.</li>
 * <li><b>Books</b> the Librarian leaves behind her ({@link #scatter}): the traps of the round do the rest
 *     ({@code TrapKind.NOISE_BOOK}).</li>
 * </ul>
 */
public final class RoundArchive {
	/** A noise that carries no farther than this does not move the scale: a creeping step, a step on a runner. */
	public static final double QUIET_RADIUS = 4.0;
	/** The threshold: a noise that carries less far does not fill the scale by itself, a plain step (6) half of it. */
	public static final double LOUD_RADIUS = 8.0;
	/** A noise this much farther than that fills the empty scale at once (a radius of 20: a shout, a thrown bottle). */
	public static final double FULL_SPAN = 16.0;
	/** The scale falls by this much a second. */
	public static final double FALL = 0.25;
	/** Of the noises of so many ticks the loudest alone counts. */
	public static final int WINDOW = 8;
	/** After a call the scale stands here, and calls again no sooner than this many ticks later. */
	public static final double AFTER_CALL = 0.5;
	public static final int CALL_EVERY = 60;
	/** Before the Librarian is out, the nearest calm archivist this near comes instead. */
	static final double CALL_RADIUS = 64.0;
	/** A creaky board under a creeping foot is this part as loud, under a running one so many times. */
	public static final double CREEP_CREAK = 0.5;
	public static final double RUN_CREAK = 1.25;
	/** A noise this loud, this near (along the floor) and on its level brings a cracked rack down. */
	public static final double SHAKE_NOISE = 12.0;
	public static final double SHAKE_REACH = 6.0;
	/** Up or down from the middle of the rack: the floor of the hall above the vault is farther. */
	static final double SHAKE_HEIGHT = 2.5;
	/** The rack groans this long before it comes down. */
	public static final int FALL_TICKS = 24;
	/** What it does to whoever stayed: a share of the health; an enemy is stunned this long. */
	public static final double FALL_PERCENT = 20.0;
	public static final int FALL_STUN = 80;
	/** Turning a wheel of the mobile stacks takes this long. */
	public static final int WHEEL_TICKS = 20;
	/** Books the Librarian has lying behind her at most, and how near to her one lands. */
	public static final int SCATTERED = 6;
	static final int SCATTER_REACH = 2;
	/** The scale is sent to the clients at most this often, ticks. */
	private static final int SEND_EVERY = 2;

	private final Round round;
	private final MobileStacks stacks;
	/** The creaky boards of the map, in the world: the block of the floor. */
	private final Set<BlockPos> boards = new HashSet<>();
	private final Map<UUID, BlockPos> onBoard = new HashMap<>();
	private final Map<Integer, BlockPos> enemyOnBoard = new HashMap<>();
	private final Map<String, Rack> racks = new LinkedHashMap<>();
	private final List<BlockPos> scattered = new ArrayList<>();
	private boolean active;
	private long heard;
	private double level;
	private double floor;
	private int windowAt = -WINDOW;
	private double windowGain;
	private int nextCall;
	private int calls;
	private int creaks;
	private int collapsed;
	private Noise loudest;
	private int sentLevel = -1;
	private int sentCalls;
	private final Set<UUID> told = new HashSet<>();

	RoundArchive(Round round) {
		this.round = round;
		this.stacks = new MobileStacks(round);
	}

	/** A cracked rack: its middle block, the cells of its aisle, when it comes down (-1: it stands) and who shook it. */
	private static final class Rack {
		private final BlockPos pos;
		private final List<BlockPos> aisle;
		private int fallAt = -1;
		private boolean down;
		private UUID by;

		private Rack(BlockPos pos, List<BlockPos> aisle) {
			this.pos = pos;
			this.aisle = aisle;
		}
	}

	/** The map stands: its boards, its racks, its stacks. */
	void setUp() {
		this.boards.clear();
		this.onBoard.clear();
		this.enemyOnBoard.clear();
		this.racks.clear();
		this.scattered.clear();
		this.level = 0.0;
		this.floor = 0.0;
		this.loudest = null;
		this.heard = this.round.noiseCount();
		this.nextCall = 0;
		MapTemplate map = this.round.map();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					if (ParquetBlock.creaks(map.getState(x, y, z))) {
						this.boards.add(this.round.toWorld(new BlockPos(x, y, z)));
					}
				}
			}
		}

		for (MapZone zone : map.zones().values()) {
			if (zone.id().startsWith("collapse_")) {
				List<BlockPos> aisle = new ArrayList<>();
				BlockPos.betweenClosed(zone.min(), zone.max()).forEach(cell -> aisle.add(this.round.toWorld(cell.immutable())));
				map.object(zone.id()).ifPresent(object -> this.racks.put(zone.id(), new Rack(this.round.toWorld(object.pos()), List.copyOf(aisle))));
			}
		}

		this.stacks.setUp();
		this.active = !this.boards.isEmpty() || !this.racks.isEmpty() || !this.stacks.isEmpty();
	}

	/** Whether this round's map is an archive (has creaky boards, cracked racks or mobile stacks). */
	public boolean active() {
		return this.active;
	}

	/** The mobile stacks of the map (empty of bays on any other). */
	public MobileStacks stacks() {
		return this.stacks;
	}

	/** Every playing tick. */
	void tick() {
		if (!this.active) {
			return;
		}

		tickBoards();
		this.stacks.tick();
		List<Noise> noises = this.round.noisesSince(this.heard);
		this.heard = this.round.noiseCount();
		tickRacks(noises);
		tickSilence(noises);

		if (this.round.playTicks() % SEND_EVERY == 0) {
			send();
		}
	}

	/** The play is over: the clients put the scale away (the next placement of the map puts the rest back). */
	void clear() {
		if (!this.active) {
			return;
		}

		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, SilencePayload.NONE);
		}

		this.told.clear();
		this.stacks.clear();
	}

	// --- The scale of silence -----------------------------------------------------------------------------------------

	private void tickSilence(List<Noise> noises) {
		int now = this.round.playTicks();
		boolean lifted = false;

		for (Noise noise : noises) {
			if (noise.source().isEmpty() || !this.round.exposed(noise.source().get())) {
				continue;
			}

			double gain = gain(noise.radius());

			if (gain <= 0.0) {
				continue;
			}

			if (now - this.windowAt >= WINDOW) {
				this.windowAt = now;
				this.windowGain = 0.0;
			}

			if (gain > this.windowGain) {
				this.level = Math.max(this.level, Math.min(cap(noise.radius()), this.level + gain - this.windowGain));
				this.windowGain = gain;
				this.loudest = noise;
				lifted = true;
			}
		}

		if (!lifted) {
			this.level = Math.max(this.floor, this.level - FALL / 20.0);
		}

		if (this.level >= 1.0 && now >= this.nextCall && this.loudest != null) {
			call(this.loudest);
		}
	}

	/** How much a noise that carries this far lifts the scale. */
	public static double gain(double radius) {
		return Math.clamp((radius - QUIET_RADIUS) / FULL_SPAN, 0.0, 1.0);
	}

	/** How high a noise that carries this far lifts the scale at most: from {@link #LOUD_RADIUS} on, to the call. */
	public static double cap(double radius) {
		return Math.clamp((radius - QUIET_RADIUS) / (LOUD_RADIUS - QUIET_RADIUS), 0.0, 1.0);
	}

	/** The scale is full: whoever hears the silence comes to the noise; nobody like that in the round — the nearest archivist. */
	private void call(Noise noise) {
		int came = this.round.enemies().call(noise.pos(), noise.source().orElseThrow());

		if (came < 0) {
			this.round.enemies().summon(noise.pos(), CALL_RADIUS, 1);
		}

		this.calls++;
		this.nextCall = this.round.playTicks() + CALL_EVERY;
		this.level = Math.max(this.floor, AFTER_CALL);
		Polnoch.LOGGER.info("Round #{}: the silence is broken at {} ({}, {} blocks): {}", this.round.id(), BlockPos.containing(noise.pos()).toShortString(),
				noise.kind().id(), noise.radius(), came < 0 ? "an archivist is sent" : came == 0 ? "she hunts already" : "she comes");
	}

	/** How full the scale is, 0–1. */
	public double silence() {
		return this.active ? this.level : 0.0;
	}

	/** The scale does not fall under this any more, 0–1 (the script: the closing of the archive, she hears every step). */
	public void setFloor(double value) {
		this.floor = Math.clamp(value, 0.0, 0.95);
		this.level = Math.max(this.level, this.floor);
	}

	/** Times the scale has called somebody in this round. */
	public int calls() {
		return this.calls;
	}

	private void send() {
		int percent = (int) Math.round(this.level * 100.0);
		boolean changed = percent != this.sentLevel || this.calls != this.sentCalls;
		this.sentLevel = percent;
		this.sentCalls = this.calls;
		SilencePayload payload = payload();

		for (ServerPlayer player : this.round.connectedPlayers()) {
			if (changed | this.told.add(player.getUUID())) {
				PolnochNetwork.send(player, payload);
			}
		}
	}

	/** What the clients are told now. */
	public SilencePayload payload() {
		return new SilencePayload(this.active, (int) Math.round(this.level * 100.0), this.calls);
	}

	/** A player came into the pavilion (or back). */
	void enter(ServerPlayer player) {
		if (this.active) {
			this.told.add(player.getUUID());
			PolnochNetwork.send(player, payload());
		}
	}

	// --- The boards ---------------------------------------------------------------------------------------------------

	private void tickBoards() {
		if (this.boards.isEmpty()) {
			return;
		}

		ServerLevel world = this.round.level();

		for (ServerPlayer player : this.round.playersInReach()) {
			UUID id = player.getUUID();
			BlockPos board = player.onGround() ? board(player.position()) : null;

			if (board == null) {
				this.onBoard.remove(id);
				continue;
			}

			if (board.equals(this.onBoard.put(id, board))) {
				continue;
			}

			boolean careful = careful(player);
			double radius = this.round.balance().noiseRadius().creak() * (careful ? CREEP_CREAK : player.isSprinting() ? RUN_CREAK : 1.0);
			this.creaks++;
			Sfx.play(world, player.position(), careful ? Sfx.ARCHIVE_BOARD_SOFT : Sfx.ARCHIVE_BOARD, SoundSource.PLAYERS);
			this.round.noise(player.position(), NoiseKind.CREAK, radius, Optional.of(id));
		}

		for (EnemyBrain brain : this.round.enemies().brains()) {
			int id = brain.mob().getId();
			BlockPos board = board(brain.mob().position());

			if (board == null) {
				this.enemyOnBoard.remove(id);
			} else if (!board.equals(this.enemyOnBoard.put(id, board))) {
				// Nobody's noise: the players hear the board, the enemies do not mind one another.
				Sfx.play(world, brain.mob().position(), Sfx.ARCHIVE_BOARD, SoundSource.HOSTILE);
			}
		}
	}

	/** The creaky board under these feet, or null. */
	private BlockPos board(Vec3 feet) {
		BlockPos under = BlockPos.containing(feet.x, feet.y - 0.2, feet.z);
		return this.boards.contains(under) ? under : null;
	}

	private boolean careful(ServerPlayer player) {
		Optional<BodyState> body = this.round.body(player.getUUID()).map(Body::state);
		return body.map(BodyState::prone).orElse(false) || player.isShiftKeyDown() || player.getPose() == Pose.CROUCHING || player.getPose() == Pose.SWIMMING;
	}

	/** The creaky boards of the map, in the world (the bots step round them, tests stand on them). */
	public Set<BlockPos> boards() {
		return Set.copyOf(this.boards);
	}

	/** Boards that have creaked under players in this round. */
	public int creaks() {
		return this.creaks;
	}

	// --- The racks ----------------------------------------------------------------------------------------------------

	private void tickRacks(List<Noise> noises) {
		int now = this.round.playTicks();

		for (Map.Entry<String, Rack> entry : this.racks.entrySet()) {
			Rack rack = entry.getValue();

			if (rack.down) {
				continue;
			}

			if (rack.fallAt >= 0) {
				if (now >= rack.fallAt) {
					fall(entry.getKey(), rack);
				} else if (now % 4 == 0) {
					dust(rack);
				}

				continue;
			}

			for (Noise noise : noises) {
				if (noise.radius() >= SHAKE_NOISE && noise.kind() != NoiseKind.COLLAPSE && shakes(rack, noise.pos())) {
					shake(rack, noise.source());
					break;
				}
			}
		}
	}

	private static boolean shakes(Rack rack, Vec3 at) {
		Vec3 middle = Vec3.atCenterOf(rack.pos);
		return Math.hypot(at.x - middle.x, at.z - middle.z) <= SHAKE_REACH && Math.abs(at.y - middle.y) <= SHAKE_HEIGHT;
	}

	/** A cracked rack begins to go: it groans, and whoever is near is told. */
	private void shake(Rack rack, Optional<UUID> by) {
		rack.fallAt = this.round.playTicks() + FALL_TICKS;
		rack.by = by.orElse(null);
		Sfx.play(this.round.level(), rack.pos, Sfx.ARCHIVE_RACK_CREAK, SoundSource.BLOCKS);
		dust(rack);

		for (ServerPlayer player : this.round.playersInReach()) {
			if (player.position().distanceTo(Vec3.atCenterOf(rack.pos)) <= SHAKE_REACH + 2.0) {
				this.round.actionBar(player, Component.translatable("message.polnoch.archive.rack").withStyle(ChatFormatting.GOLD));
			}
		}
	}

	private void dust(Rack rack) {
		Vec3 at = Vec3.atCenterOf(rack.pos).add(0.0, 1.2, 0.0);
		this.round.level().sendParticles(new BlockParticleOption(ParticleTypes.FALLING_DUST, PolnochBlocks.SHELF_RUBBLE.defaultBlockState()), at.x, at.y, at.z, 6,
				0.5, 0.2, 0.5, 0.0);
	}

	/** It comes down across its aisle: whoever is there is hurt and thrown out of it, the aisle is full of what it held. */
	private void fall(String name, Rack rack) {
		ServerLevel world = this.round.level();
		rack.down = true;
		this.collapsed++;

		for (int dy = -1; dy <= 1; dy++) {
			BlockPos shelf = rack.pos.above(dy);
			BlockState state = world.getBlockState(shelf);

			if (state.is(PolnochBlocks.STACK_SHELF)) {
				world.setBlock(shelf, state.setValue(StackShelfBlock.FILL, StackShelfBlock.Fill.EMPTY), Block.UPDATE_CLIENTS);
			}
		}

		Vec3 middle = Vec3.atBottomCenterOf(rack.aisle.getFirst());
		clearOut(rack);

		for (BlockPos cell : rack.aisle) {
			world.setBlock(cell, PolnochBlocks.SHELF_RUBBLE.defaultBlockState(), Block.UPDATE_CLIENTS);
		}

		world.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, PolnochBlocks.SHELF_RUBBLE.defaultBlockState()), middle.x, middle.y + 1.0, middle.z, 60,
				0.8, 0.8, 0.8, 0.1);
		Sfx.play(world, rack.pos, Sfx.ARCHIVE_RACK_FALL, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(rack.pos), NoiseKind.COLLAPSE, this.round.balance().noiseRadius().collapse(), Optional.ofNullable(rack.by));
		Polnoch.LOGGER.info("Round #{}: {} came down", this.round.id(), name);
	}

	/** Bodies and things in the aisle of a rack that comes down are put into the nearest free cell outside it. */
	private void clearOut(Rack rack) {
		ServerLevel world = this.round.level();
		AABB box = AABB.encapsulatingFullBlocks(rack.aisle.getFirst(), rack.aisle.getLast());

		for (ServerPlayer player : this.round.playersInPlay()) {
			if (Round.ghost(player) || !player.getBoundingBox().intersects(box)) {
				continue;
			}

			out(rack, player.position()).ifPresent(at -> {
				player.teleport(new TeleportTransition(world, at, Vec3.ZERO, player.getYRot(), player.getXRot(), TeleportTransition.DO_NOTHING));
				player.resetFallDistance();
			});
			this.round.hurt(player, FALL_PERCENT);
			this.round.actionBar(player, Component.translatable("message.polnoch.archive.rack_hit").withStyle(ChatFormatting.RED));
		}

		for (EnemyBrain brain : this.round.enemies().brains()) {
			if (brain.mob().getBoundingBox().intersects(box)) {
				out(rack, brain.mob().position()).ifPresent(at -> brain.teleport(at, brain.mob().getYRot()));
				brain.stun(FALL_STUN);
			}
		}

		for (ItemEntity item : world.getEntitiesOfClass(ItemEntity.class, box, ItemEntity::isAlive)) {
			out(rack, item.position()).ifPresent(at -> item.setPos(at.x, at.y + 0.1, at.z));
		}
	}

	/** The nearest cell round the aisle of a rack where a body can stand, walking from {@code from}. */
	private Optional<Vec3> out(Rack rack, Vec3 from) {
		ServerLevel world = this.round.level();
		BlockPos start = BlockPos.containing(from);
		Deque<BlockPos> queue = new ArrayDeque<>(List.of(start));
		Set<BlockPos> seen = new HashSet<>(queue);

		while (!queue.isEmpty()) {
			BlockPos cell = queue.poll();

			if (!rack.aisle.contains(cell) && free(world, cell)) {
				return Optional.of(Vec3.atBottomCenterOf(cell));
			}

			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos next = cell.relative(side);

				if (next.distManhattan(start) <= 6 && (rack.aisle.contains(next) || free(world, next)) && seen.add(next)) {
					queue.add(next);
				}
			}
		}

		return Optional.empty();
	}

	/** Whether a body can stand in this cell: nothing in it nor over it, a whole floor under it. */
	private static boolean free(ServerLevel world, BlockPos cell) {
		return world.getBlockState(cell).getCollisionShape(world, cell).isEmpty() && world.getBlockState(cell.above()).getCollisionShape(world, cell.above()).isEmpty()
				&& world.getBlockState(cell.below()).isFaceSturdy(world, cell.below(), Direction.UP);
	}

	/** The script brings a cracked rack down ({@code collapse_<n>}), as if it had been shaken by nobody. */
	public boolean collapse(String name) {
		Rack rack = this.racks.get(name);

		if (rack == null || rack.down || rack.fallAt >= 0) {
			return false;
		}

		shake(rack, Optional.empty());
		return true;
	}

	/** The script moves a bay of the mobile stacks ({@code bay_<n>}) by itself. */
	public void shuffle(String zone) {
		Matcher name = CaseFile.BAY.matcher(zone);

		if (name.matches()) {
			this.stacks.shuffle(Integer.parseInt(name.group(1)));
		}
	}

	/** The cracked racks of the map that stand still, by name. */
	public List<String> standingRacks() {
		return this.racks.entrySet().stream().filter(entry -> !entry.getValue().down).map(Map.Entry::getKey).toList();
	}

	/** The cells of the aisle of a cracked rack, in the world. */
	public List<BlockPos> rackAisle(String name) {
		return Optional.ofNullable(this.racks.get(name)).map(rack -> rack.aisle).orElse(List.of());
	}

	/** Racks that have come down in this round. */
	public int collapsed() {
		return this.collapsed;
	}

	// --- The books ----------------------------------------------------------------------------------------------------

	/**
	 * «Раскидывает книги-шумелки»: the Librarian drops a book with a clapper on the floor near {@code from} — where one can
	 * lie: a free cell with a whole floor, no doorway beside it, nothing of the round in it — unless {@link #SCATTERED} of
	 * hers lie already.
	 */
	public Optional<BlockPos> scatter(BlockPos from) {
		if (!this.active) {
			return Optional.empty();
		}

		this.scattered.removeIf(book -> !this.round.traps().isTrap(book));

		if (this.scattered.size() >= SCATTERED) {
			return Optional.empty();
		}

		ServerLevel world = this.round.level();

		for (int reach = 1; reach <= SCATTER_REACH; reach++) {
			for (Direction side : Direction.Plane.HORIZONTAL) {
				BlockPos cell = from.relative(side, reach);

				if (!world.getBlockState(cell).isAir() || !free(world, cell) || !free(world, from.relative(side)) || this.boards.contains(cell.below())
						|| this.round.objectAt(cell).isPresent() || this.round.traps().isTrap(cell) || besideDoor(world, cell) || taken(cell)) {
					continue;
				}

				if (this.round.traps().drop(TrapKind.NOISE_BOOK, cell, side)) {
					this.scattered.add(cell);
					Sfx.play(world, cell, Sfx.ARCHIVE_BOOK_DROP, SoundSource.HOSTILE);
					return Optional.of(cell);
				}
			}
		}

		return Optional.empty();
	}

	private static boolean besideDoor(ServerLevel world, BlockPos cell) {
		for (Direction side : Direction.Plane.HORIZONTAL) {
			if (world.getBlockState(cell.relative(side)).getBlock() instanceof DoorBlock) {
				return true;
			}
		}

		return false;
	}

	/** A player stands in the cell: she does not put a book under anybody's feet. */
	private boolean taken(BlockPos cell) {
		return this.round.playersInPlay().stream().anyMatch(player -> player.blockPosition().equals(cell));
	}

	/** The books of the Librarian that lie armed now. */
	public List<BlockPos> scattered() {
		return this.scattered.stream().filter(this.round.traps()::isTrap).toList();
	}

	// --- What a player does -------------------------------------------------------------------------------------------

	/** A reading lamp switched, a wheel of the mobile stacks turned. */
	Optional<Interaction> interaction(ServerPlayer player, BlockPos pos) {
		if (!this.active) {
			return Optional.empty();
		}

		BlockState state = this.round.level().getBlockState(pos);

		if (state.getBlock() instanceof ReadingLampBlock) {
			return Interaction.instant("lamp:" + pos.asLong(), Component.translatable(state.getValue(ReadingLampBlock.LIT) ? "hud.polnoch.hint.lamp.off"
					: "hud.polnoch.hint.lamp.on"), clicker -> {
						BlockState now = this.round.level().getBlockState(pos);

						if (now.getBlock() instanceof ReadingLampBlock) {
							this.round.level().setBlock(pos, now.setValue(ReadingLampBlock.LIT, !now.getValue(ReadingLampBlock.LIT)), Block.UPDATE_ALL);
							Sfx.play(this.round.level(), pos, Sfx.ARCHIVE_LAMP, SoundSource.BLOCKS);
						}

						return UseResult.CONSUME;
					}).optional();
		}

		// The wheel is on the end of the carriage: it is turned from in front of it, not from the aisle beside it.
		return this.stacks.wheel(pos).filter(wheel -> this.stacks.outside(wheel.bay(), player.position())).flatMap(this::wheel);
	}

	private Optional<Interaction> wheel(MobileStacks.Wheel wheel) {
		String key = "wheel:" + wheel.bay() + ":" + wheel.row();

		if (!wheel.still()) {
			return Interaction.instant(key, Component.translatable("hud.polnoch.hint.stacks.rolling"), clicker -> UseResult.CONSUME).optional();
		}

		boolean outer = wheel.opens() == 0 || wheel.opens() == this.stacks.rows(wheel.bay());
		MutableComponent hint = outer ? Component.translatable("hud.polnoch.hint.stacks.outer", wheel.bay(), wheel.row())
				: Component.translatable("hud.polnoch.hint.stacks.wheel", wheel.bay(), wheel.row(), wheel.opens(), wheel.opens() + 1);
		List<CaseFile> files = this.stacks.filesIn(wheel.bay());

		if (!files.isEmpty()) {
			// What the cards say of this bay: the team need not remember it.
			hint = Component.translatable("hud.polnoch.hint.stacks.files", hint,
					Component.literal(String.join(", ", files.stream().map(file -> file.aisle() + "–" + (file.aisle() + 1)).toList())));
		}

		return Interaction.hold(key, hint, Component.translatable("hud.polnoch.action.stacks"), WHEEL_TICKS, holder -> {
			this.stacks.turn(wheel.bay(), wheel.row(), Optional.of(holder.getUUID()));
			this.round.flush();
		}).valid(holder -> this.stacks.still(wheel.bay())).optional();
	}
}
