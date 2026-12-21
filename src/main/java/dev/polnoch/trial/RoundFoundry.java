package dev.polnoch.trial;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

import dev.polnoch.enemy.Enemies;
import dev.polnoch.foundry.ConveyorBlock;
import dev.polnoch.foundry.EmbersBlock;
import dev.polnoch.foundry.FurnaceBlock;
import dev.polnoch.foundry.LadleBlock;
import dev.polnoch.foundry.SteamValveBlock;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.objective.UseResult;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 16, «Цех «Ржавчина»»: the plant's own things in a round, a part of the round ({@code foundry}). It wakes on a map
 * that has them (fires, belts or valves; {@link #active}) and sleeps on every other.
 *
 * <ul>
 * <li><b>Heat</b> («жар-зона дольше 5 с → ранение»): the front of a lit fire (a boiler's firebox, the cupola's tap hole —
 *     {@link FurnaceBlock}), slag, a full ladle and the Stoker's embers are hot. Whoever stays in the heat
 *     {@link #HEAT_TICKS} ticks in a row is burnt ({@link #HEAT_PERCENT} % of their health) and the count starts again; out
 *     of it the count falls twice as fast. The action bar warns after {@link #WARN_TICKS}.</li>
 * <li><b>Belts</b> («конвейеры как движущиеся дорожки»): the conveyors run while the plant has power (a power section of
 *     the trial is lit) — the client carries its own player along a running belt ({@code ConveyorClient}), the round
 *     carries the things lying on one.</li>
 * <li><b>Steam</b> («пар закрывает обзор и ему, и игрокам»): an open valve ({@link SteamValveBlock}) lets out a cloud —
 *     steam ({@code polnoch:steam}) fills the air in front of it a ring at a time, up to {@link #STEAM_REACH} steps and
 *     {@link #STEAM_CELLS} cells; no eye sees through it ({@code stealth.Sight}), and a player inside sees little. Shut, the
 *     cloud thins away. Players open and shut valves with a click; the Stoker opens them ({@code VentNode}), and the script
 *     opens them all at the end.</li>
 * <li><b>Pipes</b> («слышит через трубы»): a click on a pipe on a wall knocks on it — a noise around ({@code PIPE}) that an
 *     enemy hearing through the pipes ({@code behavior.hears_pipes}, the Stoker) hears wherever it is: a lure.</li>
 * <li><b>Embers</b> («раскалённая кочерга оставляет горящие следы»): what the Stoker's poker leaves on the floor
 *     ({@link #embers}); they die down, an age every {@link #EMBER_TICKS} ticks.</li>
 * </ul>
 */
public final class RoundFoundry {
	/** In the heat this long in a row: burnt. */
	public static final int HEAT_TICKS = 100;
	public static final int WARN_TICKS = 40;
	public static final double HEAT_PERCENT = 25.0;
	/** How near the cell in front of a lit fire is hot (horizontally, to the feet), and slag, a full ladle, embers. */
	public static final double FIRE_REACH = 1.6;
	public static final double SLAG_REACH = 1.0;
	public static final double LADLE_REACH = 1.5;
	public static final double EMBER_REACH = 0.9;
	/** What lies on a running belt goes this far a tick. */
	public static final double BELT_SPEED = 0.08;
	/** A cloud of steam: steps from the valve, cells at most, cells a tick as it grows and as it thins. */
	public static final int STEAM_REACH = 5;
	public static final int STEAM_CELLS = 64;
	public static final int STEAM_PER_TICK = 2;
	/** Steam rises: so many blocks over the valve, so many under it. */
	public static final int STEAM_UP = 2;
	public static final int STEAM_DOWN = 2;
	/** Embers age this often (three ages: some 30 seconds on the floor). */
	public static final int EMBER_TICKS = 200;
	/** A player knocks on a pipe at most this often. */
	public static final int KNOCK_TICKS = 15;

	private final Round round;
	private final List<Fire> fires = new ArrayList<>();
	private final List<BlockPos> slag = new ArrayList<>();
	private final List<BlockPos> ladles = new ArrayList<>();
	private final List<BlockPos> belts = new ArrayList<>();
	private final Map<BlockPos, Cloud> clouds = new LinkedHashMap<>();
	private final Map<BlockPos, Integer> embers = new LinkedHashMap<>();
	private final Map<UUID, Integer> heat = new HashMap<>();
	private final Set<UUID> warned = new HashSet<>();
	private final Map<UUID, Integer> knocked = new HashMap<>();
	private boolean active;
	private boolean running;
	private int burns;
	private int knocks;
	private int valvesOpened;

	RoundFoundry(Round round) {
		this.round = round;
	}

	/** A fire: its block and the cell in front of it, where the heat is. */
	private record Fire(BlockPos pos, BlockPos front) {
	}

	/** The cloud of a valve: the cells it may fill (nearest first) and those it has filled. */
	private static final class Cloud {
		private final List<BlockPos> plan;
		private final List<BlockPos> cells = new ArrayList<>();
		private int next;

		private Cloud(List<BlockPos> plan) {
			this.plan = plan;
		}
	}

	/** The map stands: where its fires, slag, ladles, belts and valves are. */
	void setUp() {
		this.fires.clear();
		this.slag.clear();
		this.ladles.clear();
		this.belts.clear();
		this.clouds.clear();
		this.embers.clear();
		this.heat.clear();
		this.warned.clear();
		this.running = false;
		MapTemplate map = this.round.map();

		for (int x = 0; x < map.sizeX(); x++) {
			for (int y = 0; y < map.sizeY(); y++) {
				for (int z = 0; z < map.sizeZ(); z++) {
					BlockState state = map.getState(x, y, z);

					if (state.isAir()) {
						continue;
					}

					BlockPos at = this.round.toWorld(new BlockPos(x, y, z));

					if (state.getBlock() instanceof FurnaceBlock) {
						this.fires.add(new Fire(at, at.relative(state.getValue(FurnaceBlock.FACING))));
					} else if (state.is(PolnochBlocks.SLAG)) {
						this.slag.add(at);
					} else if (state.is(PolnochBlocks.LADLE)) {
						this.ladles.add(at);
					} else if (state.getBlock() instanceof ConveyorBlock) {
						this.belts.add(at);
					} else if (state.getBlock() instanceof SteamValveBlock) {
						this.clouds.put(at, null);
					}
				}
			}
		}

		this.active = !this.fires.isEmpty() || !this.belts.isEmpty() || !this.clouds.isEmpty();
	}

	/** Whether this round's map is a plant (has fires, belts or valves). */
	public boolean active() {
		return this.active;
	}

	/** Every playing tick. */
	void tick() {
		if (!this.active) {
			return;
		}

		tickHeat();
		tickBelts();
		tickSteam();

		if (this.round.playTicks() % 20 == 0) {
			tickEmbers();
		}
	}

	/** The play is over: the steam and the embers go (the next placement of the map puts the rest back). */
	void clear() {
		if (!this.active || this.round.instance().isEmpty()) {
			return;
		}

		ServerLevel level = this.round.level();

		for (Cloud cloud : this.clouds.values()) {
			if (cloud != null) {
				for (BlockPos cell : cloud.cells) {
					if (level.getBlockState(cell).is(PolnochBlocks.STEAM)) {
						level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
					}
				}
			}
		}

		for (BlockPos cell : this.embers.keySet()) {
			if (level.getBlockState(cell).is(PolnochBlocks.EMBERS)) {
				level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
		}

		this.clouds.replaceAll((valve, cloud) -> null);
		this.embers.clear();
	}

	// --- Heat ---------------------------------------------------------------------------------------------------------

	private void tickHeat() {
		for (ServerPlayer player : this.round.playersAble()) {
			UUID id = player.getUUID();

			if (!hot(player.position())) {
				this.heat.computeIfPresent(id, (key, ticks) -> ticks > 2 ? ticks - 2 : null);

				if (!this.heat.containsKey(id)) {
					this.warned.remove(id);
				}

				continue;
			}

			int ticks = this.heat.merge(id, 1, Integer::sum);

			if (ticks >= WARN_TICKS && this.warned.add(id)) {
				this.round.actionBar(player, Component.translatable("message.polnoch.foundry.hot").withStyle(ChatFormatting.GOLD));
			}

			if (ticks >= HEAT_TICKS) {
				this.heat.put(id, 0);
				this.warned.remove(id);
				this.burns++;
				Sfx.play(this.round.level(), player.position(), Sfx.FOUNDRY_BURN, SoundSource.PLAYERS);
				this.round.hurt(player, HEAT_PERCENT);
				this.round.actionBar(player, Component.translatable("message.polnoch.foundry.burnt").withStyle(ChatFormatting.RED));
			}
		}
	}

	/** Whether the feet at {@code feet} are in the heat of something hot. */
	public boolean hot(Vec3 feet) {
		ServerLevel level = this.round.level();

		for (Fire fire : this.fires) {
			if (near(feet, fire.front, FIRE_REACH, 2.5) && level.getBlockState(fire.pos).getBlock() instanceof FurnaceBlock
					&& level.getBlockState(fire.pos).getValue(FurnaceBlock.LIT)) {
				return true;
			}
		}

		for (BlockPos cell : this.slag) {
			if (near(feet, cell, SLAG_REACH, 1.0) && level.getBlockState(cell).is(PolnochBlocks.SLAG)) {
				return true;
			}
		}

		for (BlockPos cell : this.ladles) {
			BlockState state = level.getBlockState(cell);

			if (near(feet, cell, LADLE_REACH, 1.5) && state.is(PolnochBlocks.LADLE) && state.getValue(LadleBlock.FULL)) {
				return true;
			}
		}

		for (BlockPos cell : this.embers.keySet()) {
			if (near(feet, cell, EMBER_REACH, 1.0)) {
				return true;
			}
		}

		return false;
	}

	private static boolean near(Vec3 feet, BlockPos cell, double reach, double height) {
		double dx = feet.x - (cell.getX() + 0.5);
		double dz = feet.z - (cell.getZ() + 0.5);
		return dx * dx + dz * dz <= reach * reach && Math.abs(feet.y - cell.getY()) <= height;
	}

	/** Players burnt by the heat in this round. */
	public int burns() {
		return this.burns;
	}

	/** Ticks a player has stood in the heat (0 out of it). */
	public int heat(UUID player) {
		return this.heat.getOrDefault(player, 0);
	}

	// --- Belts --------------------------------------------------------------------------------------------------------

	private void tickBelts() {
		if (this.belts.isEmpty()) {
			return;
		}

		RoundPower power = this.round.power();
		boolean on = power.sections().stream().anyMatch(power::lit);

		if (on != this.running) {
			this.running = on;
			setBelts(on);
		}

		if (!this.running) {
			return;
		}

		ServerLevel level = this.round.level();
		BlockPos first = this.belts.getFirst();
		BlockPos last = this.belts.getLast();
		AABB area = new AABB(Vec3.atLowerCornerOf(first), Vec3.atLowerCornerOf(last)).inflate(64, 2, 64).move(0, 1, 0);

		for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area, ItemEntity::isAlive)) {
			BlockState under = level.getBlockState(item.blockPosition().below());

			if (under.getBlock() instanceof ConveyorBlock && under.getValue(ConveyorBlock.RUNNING)) {
				Direction facing = under.getValue(ConveyorBlock.FACING);
				item.setDeltaMovement(item.getDeltaMovement().add(facing.getStepX() * BELT_SPEED * 0.5, 0, facing.getStepZ() * BELT_SPEED * 0.5));
			}
		}
	}

	private void setBelts(boolean on) {
		ServerLevel level = this.round.level();

		for (BlockPos belt : this.belts) {
			BlockState state = level.getBlockState(belt);

			if (state.getBlock() instanceof ConveyorBlock && state.getValue(ConveyorBlock.RUNNING) != on) {
				level.setBlock(belt, state.setValue(ConveyorBlock.RUNNING, on), Block.UPDATE_CLIENTS);
			}
		}

		if (on && !this.belts.isEmpty()) {
			Sfx.play(level, this.belts.get(this.belts.size() / 2), Sfx.FOUNDRY_BELT, SoundSource.BLOCKS);
		}
	}

	/** Whether the belts run now. */
	public boolean running() {
		return this.running;
	}

	// --- Steam --------------------------------------------------------------------------------------------------------

	private void tickSteam() {
		ServerLevel level = this.round.level();

		for (Map.Entry<BlockPos, Cloud> entry : this.clouds.entrySet()) {
			BlockPos valve = entry.getKey();
			BlockState state = level.getBlockState(valve);
			boolean open = state.getBlock() instanceof SteamValveBlock && state.getValue(SteamValveBlock.OPEN);
			Cloud cloud = entry.getValue();

			if (open) {
				if (cloud == null) {
					cloud = new Cloud(plan(level, valve, state.getValue(SteamValveBlock.FACING)));
					entry.setValue(cloud);
					Sfx.play(level, valve, Sfx.FOUNDRY_STEAM, SoundSource.BLOCKS);
				}

				for (int i = 0; i < STEAM_PER_TICK && cloud.next < cloud.plan.size(); i++) {
					BlockPos cell = cloud.plan.get(cloud.next++);

					if (level.getBlockState(cell).isAir()) {
						level.setBlock(cell, PolnochBlocks.STEAM.defaultBlockState(), Block.UPDATE_CLIENTS);
						cloud.cells.add(cell);
					}
				}

				if (this.round.playTicks() % 60 == 0) {
					Sfx.play(level, valve, Sfx.FOUNDRY_STEAM, SoundSource.BLOCKS);
				}
			} else if (cloud != null) {
				for (int i = 0; i < STEAM_PER_TICK && !cloud.cells.isEmpty(); i++) {
					BlockPos cell = cloud.cells.removeLast();

					if (level.getBlockState(cell).is(PolnochBlocks.STEAM)) {
						level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
					}
				}

				if (cloud.cells.isEmpty()) {
					entry.setValue(null);
				}
			}
		}
	}

	/** The cells a cloud may fill: the air in front of the valve, a ring at a time, never through a wall or a door. */
	private static List<BlockPos> plan(ServerLevel level, BlockPos valve, Direction facing) {
		List<BlockPos> plan = new ArrayList<>();
		BlockPos start = valve.relative(facing);
		Map<BlockPos, Integer> steps = new HashMap<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();

		if (!level.getBlockState(start).isAir()) {
			return plan;
		}

		steps.put(start, 0);
		queue.add(start);

		while (!queue.isEmpty() && plan.size() < STEAM_CELLS) {
			BlockPos cell = queue.poll();
			plan.add(cell);
			int step = steps.get(cell);

			if (step >= STEAM_REACH) {
				continue;
			}

			for (Direction direction : Direction.values()) {
				BlockPos next = cell.relative(direction);

				if (steps.containsKey(next) || next.getY() > valve.getY() + STEAM_UP || next.getY() < valve.getY() - STEAM_DOWN
						|| !level.getBlockState(next).isAir()) {
					continue;
				}

				steps.put(next, step + 1);
				queue.add(next);
			}
		}

		return plan;
	}

	/** The valves of the plant as they stand now (for the enemies: the Stoker opens closed ones). */
	public List<Enemies.Valve> valves() {
		if (!this.active || this.round.instance().isEmpty()) {
			return List.of();
		}

		ServerLevel level = this.round.level();
		List<Enemies.Valve> valves = new ArrayList<>();

		for (BlockPos pos : this.clouds.keySet()) {
			BlockState state = level.getBlockState(pos);

			if (state.getBlock() instanceof SteamValveBlock) {
				valves.add(new Enemies.Valve(pos, state.getValue(SteamValveBlock.FACING), state.getValue(SteamValveBlock.OPEN)));
			}
		}

		return valves;
	}

	/** Opens or shuts a valve (a player's hand, an enemy's, the script's). */
	public void setValve(BlockPos pos, boolean open, Optional<UUID> by) {
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(pos);

		if (!(state.getBlock() instanceof SteamValveBlock) || state.getValue(SteamValveBlock.OPEN) == open) {
			return;
		}

		level.setBlock(pos, state.setValue(SteamValveBlock.OPEN, open), Block.UPDATE_CLIENTS);
		Sfx.play(level, pos, Sfx.FOUNDRY_VALVE, SoundSource.BLOCKS);

		if (open) {
			this.valvesOpened++;
		}

		by.ifPresent(player -> this.round.noise(Vec3.atCenterOf(pos), NoiseKind.DOOR, Optional.of(player)));
	}

	/** How many cells of steam stand now. */
	public int steam() {
		int cells = 0;

		for (Cloud cloud : this.clouds.values()) {
			if (cloud != null) {
				cells += cloud.cells.size();
			}
		}

		return cells;
	}

	/** Valves opened in this round (by anybody). */
	public int valvesOpened() {
		return this.valvesOpened;
	}

	// --- Embers -------------------------------------------------------------------------------------------------------

	/** The Stoker's poker touched the floor here: embers, if the cell is free and the floor whole. */
	public void embers(BlockPos pos) {
		if (!this.active) {
			return;
		}

		ServerLevel level = this.round.level();

		if (this.embers.containsKey(pos) || !level.getBlockState(pos).isAir()
				|| !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP)) {
			return;
		}

		level.setBlock(pos, PolnochBlocks.EMBERS.defaultBlockState(), Block.UPDATE_CLIENTS);
		this.embers.put(pos.immutable(), this.round.playTicks());
	}

	private void tickEmbers() {
		ServerLevel level = this.round.level();
		int now = this.round.playTicks();
		Iterator<Map.Entry<BlockPos, Integer>> each = this.embers.entrySet().iterator();

		while (each.hasNext()) {
			Map.Entry<BlockPos, Integer> entry = each.next();
			BlockState state = level.getBlockState(entry.getKey());

			if (!state.is(PolnochBlocks.EMBERS)) {
				each.remove();
				continue;
			}

			int age = (now - entry.getValue()) / EMBER_TICKS;

			if (age > 2) {
				level.setBlock(entry.getKey(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
				each.remove();
			} else if (state.getValue(EmbersBlock.AGE) != age) {
				level.setBlock(entry.getKey(), state.setValue(EmbersBlock.AGE, age), Block.UPDATE_CLIENTS);
			}
		}
	}

	/** Embers on the floor now. */
	public int embersLying() {
		return this.embers.size();
	}

	// --- What a player does -------------------------------------------------------------------------------------------

	/** A valve turned by hand, a knock on a pipe. */
	Optional<Interaction> interaction(ServerPlayer player, BlockPos pos) {
		if (!this.active) {
			return Optional.empty();
		}

		BlockState state = this.round.level().getBlockState(pos);

		if (state.getBlock() instanceof SteamValveBlock) {
			boolean open = state.getValue(SteamValveBlock.OPEN);
			return Interaction.instant("valve:" + pos.asLong(), Component.translatable(open ? "hud.polnoch.hint.valve.close" : "hud.polnoch.hint.valve.open"),
					clicker -> {
						BlockState now = this.round.level().getBlockState(pos);

						if (now.getBlock() instanceof SteamValveBlock) {
							setValve(pos, !now.getValue(SteamValveBlock.OPEN), Optional.of(clicker.getUUID()));
						}

						return UseResult.CONSUME;
					}).optional();
		}

		if (state.is(PolnochBlocks.PIPES)) {
			return Interaction.instant("pipe:" + pos.asLong(), Component.translatable("hud.polnoch.hint.pipe"), clicker -> {
				knock(clicker, pos);
				return UseResult.CONSUME;
			}).optional();
		}

		return Optional.empty();
	}

	/** A knock on a pipe: heard around, and through the pipes by whoever hears them. */
	public void knock(ServerPlayer player, BlockPos pos) {
		int now = this.round.playTicks();
		Integer last = this.knocked.get(player.getUUID());

		if (last != null && now - last < KNOCK_TICKS) {
			return;
		}

		this.knocked.put(player.getUUID(), now);
		this.knocks++;
		Sfx.play(this.round.level(), pos, Sfx.FOUNDRY_PIPE, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(pos), NoiseKind.PIPE, this.round.balance().noiseRadius().pipe(), Optional.of(player.getUUID()));
	}

	/** Knocks on pipes in this round. */
	public int knocks() {
		return this.knocks;
	}
}
