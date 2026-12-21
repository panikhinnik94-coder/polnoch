package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SplittableRandom;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.archive.MobileShelfBlock;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.map.MapZone;
import dev.polnoch.objective.CaseFile;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.objective.Shelving;
import dev.polnoch.objective.SlotPicker;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 17, «передвижные стеллажи»: the mobile stacks of a round's map, a part of {@link RoundArchive}. A bay (zone
 * {@code bay_<n>}) holds carriages one block thick, running north and south, and one aisle of {@link CaseFile#AISLE} blocks
 * for all of them: the aisle {@code g} is the one east of the carriage {@code g} (0 — west of the first, as many as the
 * carriages — east of the last).
 *
 * <ul>
 * <li>The wheel at either end of a carriage opens the aisle on its other side: every carriage between the open aisle and
 *     that one rolls over — a block every {@link #STEP_TICKS} ticks, howling on the rails ({@code noise_radius.stacks}, the
 *     noise of whoever turned it, at the end of the bay it was turned from: whoever comes to it comes to the wheel, not into
 *     the aisle).</li>
 * <li>Nobody is crushed and nobody shut in: a carriage that would roll onto a player stops and rolls back; while players are
 *     on either side of it, it waits half way, both aisles a block wide. For an enemy it stands: whoever hunts nobody leaves
 *     the aisle at the howl of the rails, and whoever has not left in {@link #WAIT_TICKS} ticks is shoved out of the nearer
 *     end, stunned. Things on the floor are pushed out in front of the bay. Whichever aisle is open, both its ends are.</li>
 * <li>A file in a carriage goes with it (the object of the round over its block moves too).</li>
 * </ul>
 */
public final class MobileStacks implements Shelving {
	/** A carriage rolls a block in this many ticks. */
	public static final int STEP_TICKS = 10;
	/** A carriage waits this long for an enemy in its way to leave, then shoves it out, stunned for so long. */
	public static final int WAIT_TICKS = 160;
	public static final int SHOVE_STUN = 80;
	/** A body this deep in the way of a carriage stops it. */
	private static final double SLACK = 0.05;

	private final Round round;
	private final Map<Integer, Bay> bays = new LinkedHashMap<>();
	private int turns;
	private int blocked;

	MobileStacks(Round round) {
		this.round = round;
	}

	/** A bay where the round put its map: its box, its carriages and where they are. */
	private static final class Bay {
		private final int number;
		private final BlockPos min;
		private final BlockPos max;
		private final int rows;
		/** The aisle that stands open; while the carriages roll, the one that was. */
		private int open;
		/** The aisle that will stand open: {@link #open} when nothing rolls. */
		private int target;
		/** Blocks the rolling carriages have gone from where they stood with {@link #open}. */
		private int gone;
		/** They roll back: somebody was in the way. */
		private boolean back;
		private int nextAt;
		/** They stand until this tick at most: an enemy is making way (-1: none is). */
		private int waitUntil = -1;
		private UUID by;
		/** The wheel was turned at the north end of the bay: the howl is heard from there. */
		private boolean north;

		private Bay(int number, BlockPos min, BlockPos max) {
			this.number = number;
			this.min = min;
			this.max = max;
			this.rows = max.getX() - min.getX() + 1 - CaseFile.AISLE;
		}

		private boolean still() {
			return this.open == this.target && this.gone == 0;
		}

		/** The first and the last carriage that roll. */
		private int firstRolling() {
			return Math.min(this.open, this.target) + 1;
		}

		private int lastRolling() {
			return Math.max(this.open, this.target);
		}

		/** Which way they go to open the target: west (-1) for an aisle farther east, east (1) otherwise. */
		private int way() {
			return this.target > this.open ? -1 : 1;
		}

		/** The x of a carriage as it stands now. */
		private int x(int row) {
			int x = this.min.getX() + row - 1 + (row > this.open ? CaseFile.AISLE : 0);
			return !still() && row >= firstRolling() && row <= lastRolling() ? x + way() * this.gone : x;
		}

		/** The carriage whose blocks stand at {@code x}, or 0. */
		private int rowAt(int x) {
			for (int row = 1; row <= this.rows; row++) {
				if (x(row) == x) {
					return row;
				}
			}

			return 0;
		}

		private boolean contains(BlockPos pos) {
			return pos.getX() >= this.min.getX() && pos.getX() <= this.max.getX() && pos.getY() >= this.min.getY() && pos.getY() <= this.max.getY()
					&& pos.getZ() >= this.min.getZ() && pos.getZ() <= this.max.getZ();
		}
	}

	/** The map stands: its bays, each shuffled by the round's seed — an aisle at one of its sides open, the files' aisles shut. */
	void setUp() {
		this.bays.clear();
		this.turns = 0;
		this.blocked = 0;

		for (Map.Entry<Integer, MapZone> entry : CaseFile.bays(this.round.map()).entrySet()) {
			Bay bay = new Bay(entry.getKey(), this.round.toWorld(entry.getValue().min()), this.round.toWorld(entry.getValue().max()));

			if (!standing(bay)) {
				Polnoch.LOGGER.warn("Round #{}: bay {} of the mobile stacks does not stand as the map has it; it stays shut", this.round.id(), bay.number);
				continue;
			}

			SplittableRandom random = SlotPicker.random(this.round.seed(), "stacks:" + bay.number);
			this.bays.put(bay.number, bay);

			if (random.nextBoolean()) {
				// The carriages of the plan stand at the east side; pushed to the west one, the open aisle is the last.
				bay.target = bay.rows;

				while (!bay.still()) {
					roll(bay, bay.way());
				}
			}
		}
	}

	/** Whether the carriages of the plan are in the world: at the east of the bay, its open aisle at the west. */
	private boolean standing(Bay bay) {
		ServerLevel level = this.round.level();

		for (int x = bay.min.getX(); x <= bay.max.getX(); x++) {
			BlockState state = level.getBlockState(new BlockPos(x, bay.min.getY(), bay.min.getZ()));

			if (state.is(PolnochBlocks.MOBILE_SHELF) != x >= bay.min.getX() + CaseFile.AISLE) {
				return false;
			}
		}

		return bay.rows > 0;
	}

	boolean isEmpty() {
		return this.bays.isEmpty();
	}

	void clear() {
		this.bays.clear();
	}

	// --- Rolling ------------------------------------------------------------------------------------------------------

	/** Every playing tick: the carriages on their way go a step when it is time. */
	void tick() {
		int now = this.round.playTicks();

		for (Bay bay : this.bays.values()) {
			if (bay.still() || now < bay.nextAt) {
				continue;
			}

			bay.nextAt = now + STEP_TICKS;
			int way = bay.back ? -bay.way() : bay.way();
			List<ServerPlayer> players = playersAhead(bay, way);

			if (!players.isEmpty()) {
				bay.waitUntil = -1;

				if (!bay.back) {
					// Somebody stands there: back to where it was.
					this.blocked++;
					bay.back = true;
					Sfx.play(this.round.level(), centre(bay), Sfx.ARCHIVE_RAIL_STOP, SoundSource.BLOCKS);
					tell(bay, "message.polnoch.archive.blocked");

					if (bay.gone == 0) {
						bay.target = bay.open;
						bay.back = false;
					}
				} else if (playersAhead(bay, -way).isEmpty()) {
					// ...and there too: whichever side is left first, it rolls that way.
					bay.back = false;
				}

				continue;
			}

			if (waits(bay, enemiesAhead(bay, way), now)) {
				continue;
			}

			bay.waitUntil = -1;
			roll(bay, way);
			Sfx.play(this.round.level(), centre(bay), Sfx.ARCHIVE_RAIL, SoundSource.BLOCKS);
			this.round.noise(mouth(bay), NoiseKind.STACKS, Optional.ofNullable(bay.by));
		}
	}

	/**
	 * Whether the carriages stand and wait for the enemies in their way. Whoever serves here knows the howl of the rails and
	 * leaves the aisle, unless it hunts somebody; whoever is still there when the time is up is shoved out of the nearer end,
	 * stunned.
	 */
	private boolean waits(Bay bay, List<EnemyBrain> enemies, int now) {
		if (enemies.isEmpty()) {
			return false;
		}

		if (bay.waitUntil < 0) {
			bay.waitUntil = now + WAIT_TICKS;
			tell(bay, "message.polnoch.archive.waiting");
		}

		if (now < bay.waitUntil) {
			enemies.forEach(brain -> brain.makeWay(now));
			return true;
		}

		for (EnemyBrain brain : enemies) {
			Vec3 at = brain.mob().position();
			boolean north = at.z - bay.min.getZ() < bay.max.getZ() + 1 - at.z;
			brain.teleport(new Vec3(at.x, bay.min.getY(), north ? bay.min.getZ() - 0.5 : bay.max.getZ() + 1.5), brain.mob().getYRot());
			brain.stun(SHOVE_STUN);
			Polnoch.LOGGER.info("Round #{}: bay {} shoved out {} ({})", this.round.id(), bay.number, brain.kind(), brain.state().id());
		}

		return false;
	}

	/** Whoever stands in the bay, and whoever turned the wheel, is told why it does not roll on. */
	private void tell(Bay bay, String key) {
		AABB box = new AABB(Vec3.atLowerCornerOf(bay.min), Vec3.atLowerCornerOf(bay.max.offset(1, 1, 1)));

		for (ServerPlayer player : this.round.playersInReach()) {
			if (player.getUUID().equals(bay.by) || player.getBoundingBox().intersects(box)) {
				this.round.actionBar(player, Component.translatable(key).withStyle(ChatFormatting.GOLD));
			}
		}
	}

	private Vec3 centre(Bay bay) {
		int first = bay.x(Math.clamp(bay.firstRolling(), 1, bay.rows));
		return new Vec3(first + 0.5, bay.min.getY() + 1.0, (bay.min.getZ() + bay.max.getZ() + 1) / 2.0);
	}

	/** In front of the end the wheel was turned at: where the howl of the rails draws whoever hears it. */
	private Vec3 mouth(Bay bay) {
		return new Vec3(centre(bay).x, bay.min.getY() + 0.5, bay.north ? bay.min.getZ() - 0.5 : bay.max.getZ() + 1.5);
	}

	/** Where the rolling carriages would go in their next step {@code way}. */
	private AABB ahead(Bay bay, int way) {
		int x = way < 0 ? bay.x(bay.firstRolling()) - 1 : bay.x(bay.lastRolling()) + 1;
		return new AABB(x + SLACK, bay.min.getY(), bay.min.getZ() + SLACK, x + 1 - SLACK, bay.max.getY() + 1.0, bay.max.getZ() + 1 - SLACK);
	}

	/** The players in the way of the carriages. A shoulder over the end of the bay is not: whoever stands in front of it is outside. */
	private List<ServerPlayer> playersAhead(Bay bay, int way) {
		AABB ahead = ahead(bay, way);
		return this.round.playersInReach().stream().filter(player -> player.getBoundingBox().intersects(ahead) && inside(bay, player.getZ())).toList();
	}

	/** The enemies in the way of the carriages; those that stand at an end with a shoulder over it are moved clear of it. */
	private List<EnemyBrain> enemiesAhead(Bay bay, int way) {
		AABB ahead = ahead(bay, way);
		List<EnemyBrain> enemies = new ArrayList<>();

		for (EnemyBrain brain : this.round.enemies().brains()) {
			EnemyEntity mob = brain.mob();

			if (!mob.getBoundingBox().intersects(ahead)) {
				continue;
			}

			if (inside(bay, mob.getZ())) {
				enemies.add(brain);
			} else {
				double half = mob.getBbWidth() / 2.0;
				mob.setPos(mob.getX(), mob.getY(), mob.getZ() < bay.min.getZ() ? bay.min.getZ() - half : bay.max.getZ() + 1 + half);
			}
		}

		return enemies;
	}

	/** Whether the middle of a body at this z is between the ends of the bay. */
	private static boolean inside(Bay bay, double z) {
		return z >= bay.min.getZ() && z <= bay.max.getZ() + 1;
	}

	/** One step of the rolling carriages, {@code way} -1 west or 1 east: their blocks, the files in them, the things before them. */
	private void roll(Bay bay, int way) {
		ServerLevel level = this.round.level();
		int first = bay.firstRolling();
		int last = bay.lastRolling();
		int ahead = way < 0 ? bay.x(first) - 1 : bay.x(last) + 1;
		sweep(level, bay, ahead);

		// The carriage in front first: each goes into the cells the one before it has left.
		for (int step = 0; step <= last - first; step++) {
			int from = bay.x(way < 0 ? first + step : last - step);

			for (int y = bay.min.getY(); y <= bay.max.getY(); y++) {
				for (int z = bay.min.getZ(); z <= bay.max.getZ(); z++) {
					BlockPos here = new BlockPos(from, y, z);
					BlockPos there = here.offset(way, 0, 0);
					level.setBlock(there, level.getBlockState(here), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
					level.setBlock(here, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
					this.round.objectAt(here).map(RoundObject::id).ifPresent(object -> this.round.moveObject(object, there));
				}
			}
		}

		bay.gone += way == bay.way() ? 1 : -1;

		if (bay.gone >= CaseFile.AISLE) {
			bay.open = bay.target;
			bay.gone = 0;
			bay.back = false;
		} else if (bay.gone <= 0 && bay.back) {
			bay.target = bay.open;
			bay.gone = 0;
			bay.back = false;
		}
	}

	/** What lies on the floor in the way of a carriage goes out in front of the bay's nearer end. */
	private void sweep(ServerLevel level, Bay bay, int x) {
		AABB box = new AABB(x, bay.min.getY(), bay.min.getZ(), x + 1, bay.max.getY() + 1.0, bay.max.getZ() + 1.0);

		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, box, ItemEntity::isAlive)) {
			boolean north = item.getZ() - bay.min.getZ() < bay.max.getZ() + 1 - item.getZ();
			item.setPos(x + 0.5, bay.min.getY() + 0.1, north ? bay.min.getZ() - 0.5 : bay.max.getZ() + 1.5);
			item.setDeltaMovement(Vec3.ZERO);
		}
	}

	// --- The wheels ---------------------------------------------------------------------------------------------------

	/** A wheel: the carriage of a bay whose end this block is. */
	record Wheel(int bay, int row, boolean still, int opens) {
	}

	/** The wheel in this block of the world, if it is one. */
	Optional<Wheel> wheel(BlockPos pos) {
		for (Bay bay : this.bays.values()) {
			if (!bay.contains(pos)) {
				continue;
			}

			BlockState state = this.round.level().getBlockState(pos);
			int row = bay.rowAt(pos.getX());

			if (row == 0 || !state.is(PolnochBlocks.MOBILE_SHELF) || state.getValue(MobileShelfBlock.END) == MobileShelfBlock.End.NONE) {
				return Optional.empty();
			}

			return Optional.of(new Wheel(bay.number, row, bay.still(), opens(bay, row)));
		}

		return Optional.empty();
	}

	/** Whether one stands in front of an end of the bay, not in an aisle of it. */
	boolean outside(int number, Vec3 feet) {
		Bay bay = this.bays.get(number);
		return bay != null && (feet.z < bay.min.getZ() || feet.z > bay.max.getZ() + 1);
	}

	/** The aisle the wheel of a carriage opens: the one on its other side than the aisle that stands open. */
	private static int opens(Bay bay, int row) {
		return bay.open < row ? row : row - 1;
	}

	/** Somebody (nobody: the script) turns the wheel of a carriage. False when the bay is on its way or there is no such one. */
	public boolean turn(int number, int row, Optional<UUID> by) {
		Bay bay = this.bays.get(number);

		if (bay == null || row < 1 || row > bay.rows) {
			return false;
		}

		return open(number, opens(bay, row), by);
	}

	/** The carriages of a bay roll until this aisle stands open. False when the bay is on its way, or it stands open already. */
	public boolean open(int number, int aisle, Optional<UUID> by) {
		Bay bay = this.bays.get(number);

		if (bay == null || !bay.still() || aisle < 0 || aisle > bay.rows || aisle == bay.open) {
			return false;
		}

		bay.target = aisle;
		bay.by = by.orElse(null);
		// By hand it is loud where the wheel is; the script turns them from the side of the keeper's room.
		bay.north = by.flatMap(this.round::player).map(player -> player.getZ() < (bay.min.getZ() + bay.max.getZ() + 1) / 2.0).orElse(true);
		bay.waitUntil = -1;
		bay.nextAt = this.round.playTicks() + STEP_TICKS / 2;
		this.turns++;
		Sfx.play(this.round.level(), centre(bay), Sfx.ARCHIVE_WHEEL, SoundSource.BLOCKS);
		return true;
	}

	/** The script moves a bay by itself: another aisle, by the round's seed. */
	void shuffle(int number) {
		Bay bay = this.bays.get(number);

		if (bay == null || !bay.still()) {
			return;
		}

		SplittableRandom random = SlotPicker.random(this.round.seed(), "shuffle:" + number + ":" + this.turns);
		int aisle = random.nextInt(bay.rows);
		open(number, aisle >= bay.open ? aisle + 1 : aisle, Optional.empty());
	}

	// --- The files ----------------------------------------------------------------------------------------------------

	/** The block a file is in now. */
	private Optional<BlockPos> at(CaseFile file) {
		Bay bay = this.bays.get(file.bay());

		if (bay == null) {
			return Optional.empty();
		}

		BlockPos plan = this.round.toWorld(new BlockPos(0, file.y(), file.z()));
		return Optional.of(new BlockPos(bay.x(file.row()), plan.getY(), plan.getZ()));
	}

	@Override
	public BlockPos put(CaseFile file) {
		BlockPos pos = at(file).orElseThrow(() -> new IllegalStateException("no bay " + file.bay() + " for file " + file.mark()));
		tag(pos, file.east() ? MobileShelfBlock.CaseSide.EAST : MobileShelfBlock.CaseSide.WEST);
		return pos;
	}

	@Override
	public void take(BlockPos pos) {
		tag(pos, MobileShelfBlock.CaseSide.NONE);
	}

	private void tag(BlockPos pos, MobileShelfBlock.CaseSide side) {
		BlockState state = this.round.level().getBlockState(pos);

		if (state.is(PolnochBlocks.MOBILE_SHELF)) {
			this.round.level().setBlock(pos, state.setValue(MobileShelfBlock.CASE, side), Block.UPDATE_CLIENTS);
		}
	}

	@Override
	public boolean open(CaseFile file) {
		Bay bay = this.bays.get(file.bay());
		return bay != null && bay.still() && bay.open == file.aisle();
	}

	/** The files of the team's cards still in a bay, by their aisles: what its wheels say. */
	List<CaseFile> filesIn(int number) {
		List<CaseFile> files = new ArrayList<>();

		for (CaseFile file : this.round.objectives().filesInStacks()) {
			if (file.bay() == number) {
				files.add(file);
			}
		}

		return files;
	}

	// --- What the tests and the bots read --------------------------------------------------------------------------------

	/** The bays that stand, by number. */
	public List<Integer> bays() {
		return List.copyOf(this.bays.keySet());
	}

	/** The carriages of a bay. */
	public int rows(int number) {
		return this.bays.get(number).rows;
	}

	/** The aisle of a bay that stands open (while it rolls, the one that did). */
	public int openAisle(int number) {
		return this.bays.get(number).open;
	}

	/** Whether nothing rolls in a bay. */
	public boolean still(int number) {
		return this.bays.get(number).still();
	}

	/** The cell in front of a carriage's wheel at the north or the south end of a bay, and the wheel itself above it. */
	public BlockPos wheelAt(int number, int row, Direction end) {
		Bay bay = this.bays.get(number);
		return new BlockPos(bay.x(row), bay.min.getY() + 1, end == Direction.NORTH ? bay.min.getZ() : bay.max.getZ());
	}

	/** A cell of an aisle beside the block {@code z} (absolute) of its carriages: where one stands to take a file. */
	public BlockPos aisleCell(int number, int aisle, int z) {
		Bay bay = this.bays.get(number);
		return new BlockPos(bay.min.getX() + aisle, bay.min.getY(), z);
	}

	/** Wheels turned in this round (by anybody). */
	public int turns() {
		return this.turns;
	}

	/** Times a carriage stopped at a body. */
	public int blocked() {
		return this.blocked;
	}
}
