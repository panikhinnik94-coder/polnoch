package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.foundry.SteamBlock;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 16, «Форма»: the crane of the casting hall brings the heavy flasks of the mould into the pit — «один управляет
 * краном, второй цепляет груз». The loads lie at {@code count} slots of the group {@code slots}, chosen by the seed (a
 * block of {@code block}, the flask of a mould by default). One player hooks a load: holds the use button on it
 * ({@code hold_seconds}); one load hangs on the hook at a time. Another drives the crane: holds the use button on its
 * console ({@code object}) — while held, the load travels its way ({@link #path}: up, across, down) to the next of its
 * places ({@code objects}), the whole way in {@code seconds}. A load with nobody by it (a player on their feet within
 * {@link #GUIDE_RANGE} of it who is not driving) creeps {@link #UNGUIDED_SLOWER} times slower: alone, a player hooks the
 * load, climbs to the cab and brings it over slowly; two do it quickly. The hook (the map object
 * {@value #HOOK_OBJECT}, if there is one) hangs a block over the load it carries. A body or a block in the way stops the
 * load until the way is free. The motor whines: a noise ({@code noise_radius.winch}) every {@link #NOISE_EVERY} ticks
 * the load moves. While it is stopped the crane is silent: the noise is heard from the load, and whoever came to it and
 * stands in its way would be called back to that very spot for as long as the driver holds on.
 */
public final class CraneTask extends TaskRuntime {
	/** How high over the floor of its place a load is carried (tools/map_rust_foundry.py, CRANE_HEIGHT). */
	public static final int HEIGHT = 2;
	/** A player this near a load (not driving) guides it. */
	public static final double GUIDE_RANGE = 4.5;
	/** An unguided load goes this many times slower. */
	public static final int UNGUIDED_SLOWER = 3;
	/** The map object of the crane's hook. */
	public static final String HOOK_OBJECT = "crane_hook";
	static final int NOISE_EVERY = 10;
	/** «The way is blocked» is said at most this often. */
	static final int BLOCKED_MESSAGE_EVERY = 40;

	private final List<String> loads = new ArrayList<>();
	private final Set<UUID> driving = new LinkedHashSet<>();
	private BlockState loadState = Blocks.AIR.defaultBlockState();
	/** The load on the hook, or null. */
	private String hooked;
	private List<BlockPos> path = List.of();
	private int index;
	/** Something was in the way of the last step. */
	private boolean stopped;
	private double progress;
	private int placed;
	private int movedTicks;
	private int lastBlocked = Integer.MIN_VALUE / 2;

	CraneTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.placed;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return console(objectId) || objectId.startsWith(id() + "#");
	}

	@Override
	public boolean cooperative() {
		return true;
	}

	private boolean console(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	/** Whether a load hangs on the hook (the console drives the crane only then). */
	public boolean hooked() {
		return this.hooked != null && !isDone();
	}

	/** World positions of the loads still lying where they were (for the bots and the tests). */
	public List<BlockPos> loadPositions() {
		List<BlockPos> positions = new ArrayList<>();

		for (String load : this.loads) {
			if (!load.equals(this.hooked)) {
				this.round.object(load).map(RoundObject::pos).ifPresent(positions::add);
			}
		}

		return positions;
	}

	/** Where the load on the hook is now, if one is. */
	public Optional<BlockPos> hookedPosition() {
		return this.hooked == null ? Optional.empty() : this.round.object(this.hooked).map(RoundObject::pos);
	}

	/**
	 * The way of a load (tools/map_rust_foundry.py, {@code crane_path}: the same steps): where it lies, up by
	 * {@link #HEIGHT}, along x, along z, down to its place.
	 */
	public static List<BlockPos> path(BlockPos start, BlockPos goal) {
		List<BlockPos> path = new ArrayList<>();
		int x = start.getX();
		int y = start.getY();
		int z = start.getZ();
		int height = y + HEIGHT;
		path.add(start);

		for (int level = y + 1; level <= height; level++) {
			path.add(new BlockPos(x, level, z));
		}

		while (x != goal.getX()) {
			x += Integer.signum(goal.getX() - x);
			path.add(new BlockPos(x, height, z));
		}

		while (z != goal.getZ()) {
			z += Integer.signum(goal.getZ() - z);
			path.add(new BlockPos(x, height, z));
		}

		for (int level = height - 1; level >= goal.getY(); level--) {
			path.add(new BlockPos(x, level, z));
		}

		return path;
	}

	@Override
	protected void onActivate() {
		this.loadState = this.definition.block().orElse(PolnochBlocks.MOLD_PART.defaultBlockState());
		List<BlockPos> slots = this.round.map().slots().getOrDefault(this.definition.slots().orElseThrow(), List.of());
		List<BlockPos> chosen = SlotPicker.pick(slots, this.definition.count(), this.round.seed(), "crane:" + id());

		for (int i = 0; i < chosen.size(); i++) {
			BlockPos pos = this.round.toWorld(chosen.get(i));
			this.round.level().setBlock(pos, this.loadState, CollectTask.FLAGS);
			String objectId = id() + "#" + (i + 1);
			this.round.addObject(objectId, pos, Optional.empty());
			this.loads.add(objectId);
		}
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		if (console(object.id())) {
			return Component.translatable(this.hooked != null ? "hud.polnoch.hint.crane.drive" : "hud.polnoch.hint.crane.empty", this.placed, target());
		}

		return Component.translatable(this.hooked != null ? "hud.polnoch.hint.crane.busy" : "hud.polnoch.hint.crane.hook");
	}

	@Override
	public Component holdLabel(ServerPlayer player, RoundObject object) {
		return Component.translatable(console(object.id()) ? "hud.polnoch.action.crane.drive" : "hud.polnoch.action.crane.hook");
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		// The console is held through RoundInteractions (as long as the load travels); a click says why it does nothing.
		if (isDone() || console(object.id()) || this.hooked != null) {
			return 0;
		}

		return this.definition.holdTicks();
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		if (console(object.id())) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.crane.empty").withStyle(ChatFormatting.YELLOW));
			return UseResult.CONSUME;
		}

		if (!this.loads.contains(object.id())) {
			return UseResult.CONSUME;
		}

		if (this.hooked != null) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.crane.busy").withStyle(ChatFormatting.YELLOW));
			return UseResult.CONSUME;
		}

		Optional<BlockPos> place = this.definition.objects().size() > this.placed
				? this.round.object(this.definition.objects().get(this.placed)).map(RoundObject::pos) : Optional.empty();

		if (place.isEmpty()) {
			return UseResult.CONSUME;
		}

		this.hooked = object.id();
		this.path = path(object.pos(), place.get());
		this.index = 0;
		this.stopped = false;
		this.progress = 0.0;
		hang(object.pos());
		Sfx.play(this.round.level(), object.pos(), Sfx.FOUNDRY_HOOK, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.WINCH, Optional.of(player.getUUID()));
		this.round.actionBar(player, Component.translatable("message.polnoch.trial.crane.hooked"));
		return UseResult.CONSUME;
	}

	@Override
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		return UseResult.CONSUME;
	}

	/** A player held the button on the console this tick (the hold goes on while the load travels). */
	public void drive(ServerPlayer player) {
		if (!isDone() && status() == Status.ACTIVE && this.hooked != null) {
			this.driving.add(player.getUUID());
		}
	}

	@Override
	protected void tick() {
		List<ServerPlayer> able = this.round.playersAble();
		List<ServerPlayer> drivers = able.stream().filter(player -> this.driving.contains(player.getUUID())).toList();
		this.driving.clear();

		if (isDone() || this.hooked == null || drivers.isEmpty()) {
			return;
		}

		Optional<RoundObject> load = this.round.object(this.hooked);

		if (load.isEmpty()) {
			this.hooked = null;
			return;
		}

		BlockPos at = load.get().pos();
		boolean guided = able.stream().anyMatch(player -> !drivers.contains(player)
				&& player.position().distanceTo(Vec3.atCenterOf(at)) <= GUIDE_RANGE);
		double cells = Math.max(1, this.path.size() - 1);
		double speed = cells / (this.definition.seconds() * 20.0) / (guided ? 1.0 : UNGUIDED_SLOWER);
		this.progress += speed;

		while (this.progress >= 1.0 && this.hooked != null) {
			this.stopped = !step(drivers.getFirst());

			if (this.stopped) {
				this.progress = 0.0;
				break;
			}

			this.progress -= 1.0;
		}

		if (!this.stopped && ++this.movedTicks % NOISE_EVERY == 0 && this.hooked != null) {
			Vec3 pos = Vec3.atCenterOf(this.round.object(this.hooked).map(RoundObject::pos).orElse(at));
			Sfx.play(this.round.level(), pos, Sfx.FOUNDRY_CRANE, SoundSource.BLOCKS);
			this.round.noise(pos, NoiseKind.WINCH, Optional.of(drivers.getFirst().getUUID()));
		}
	}

	/** The load one cell on along its way; false — something is in the way. */
	private boolean step(ServerPlayer driver) {
		ServerLevel level = this.round.level();
		BlockPos from = this.path.get(this.index);
		BlockPos to = this.path.get(this.index + 1);

		BlockState there = level.getBlockState(to);

		List<LivingEntity> bodies = level.getEntitiesOfClass(LivingEntity.class, new AABB(to));

		// The hook hangs where the load goes up to: it goes up before it; steam is no obstacle.
		if (!(there.isAir() || there.is(PolnochBlocks.CRANE_HOOK) || SteamBlock.is(there)) || !bodies.isEmpty()) {
			if (!this.stopped) {
				Polnoch.LOGGER.info("The load of {} is stopped at {}: {}, bodies {}", this.definition.id(), to.toShortString(), there, bodies.stream()
						.map(body -> body.getName().getString() + " at " + body.blockPosition().toShortString()).toList());
			}

			if (this.round.playTicks() - this.lastBlocked >= BLOCKED_MESSAGE_EVERY) {
				this.lastBlocked = this.round.playTicks();
				this.round.actionBar(driver, Component.translatable("message.polnoch.trial.crane.blocked").withStyle(ChatFormatting.YELLOW));
			}

			return false;
		}

		level.setBlock(from, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		level.setBlock(to, this.loadState, CollectTask.FLAGS);
		this.round.moveObject(this.hooked, to);
		hang(to);
		this.index++;

		if (this.index >= this.path.size() - 1) {
			set(driver, to);
		}

		return true;
	}

	/** The load is in its place in the pit. */
	private void set(ServerPlayer driver, BlockPos pos) {
		this.round.removeObject(this.hooked);
		this.loads.remove(this.hooked);
		this.hooked = null;
		this.path = List.of();
		this.placed++;
		Sfx.play(this.round.level(), pos, Sfx.FOUNDRY_FLASK, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(pos), NoiseKind.WINCH, Optional.of(driver.getUUID()));
		this.round.actionBar(driver, Component.translatable("message.polnoch.trial.crane.set", this.placed, target()));

		if (this.placed >= target()) {
			complete(driver);
		}
	}

	/** The hook a block over the load (where the block is free). */
	private void hang(BlockPos load) {
		Optional<RoundObject> hook = this.round.object(HOOK_OBJECT);

		if (hook.isEmpty()) {
			return;
		}

		ServerLevel level = this.round.level();
		BlockPos old = hook.get().pos();
		BlockPos to = load.above();

		if (old.equals(to)) {
			return;
		}

		BlockState state = level.getBlockState(old);

		if (state.is(PolnochBlocks.CRANE_HOOK)) {
			level.setBlock(old, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}

		if (level.getBlockState(to).isAir() || SteamBlock.is(level.getBlockState(to))) {
			level.setBlock(to, PolnochBlocks.CRANE_HOOK.defaultBlockState(), Block.UPDATE_CLIENTS);
		}

		this.round.moveObject(HOOK_OBJECT, to);
	}

	/** Forced completion: every load still out goes straight to its place. */
	@Override
	protected void onComplete() {
		ServerLevel level = this.round.level();
		List<String> left = new ArrayList<>(this.loads);

		for (String load : left) {
			this.round.object(load).ifPresent(object -> level.setBlock(object.pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
			this.round.removeObject(load);
		}

		for (int i = this.placed; i < this.definition.objects().size() && i - this.placed < left.size(); i++) {
			this.round.object(this.definition.objects().get(i)).ifPresent(place -> level.setBlock(place.pos(), this.loadState, CollectTask.FLAGS));
		}

		this.loads.clear();
		this.hooked = null;
		this.path = List.of();
	}
}
