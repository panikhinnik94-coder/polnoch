package dev.polnoch.objective;

import java.util.List;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.archive.PostStationBlock;
import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 17, «Пневмопочта»: «отправить дела пневмопочтой, каждая отправка шумит». A player who has a file ({@code item})
 * holds the use button on a station ({@code objects}) and it goes, one to a capsule: a howl in the tubes the whole archive
 * hears ({@code noise_radius.post}). The line is one: after a capsule it gathers pressure for {@code seconds}, the green
 * lamps of every station out meanwhile, and the team decides which station the next one goes from. {@code count} files
 * sent, the task is done.
 *
 * <p>No file is ever lost to the task: when fewer of them are in pockets and on the floor than are still to go — somebody
 * left with one, a command skipped the stacks —, the post gives the missing ones back at a station after {@link
 * #RETURN_TICKS}.
 */
public final class PostTask extends TaskRuntime {
	/** Files missing this long come back out of the first station. */
	static final int RETURN_TICKS = 100;
	/** How often the files are counted, ticks. */
	static final int COUNT_EVERY = 20;

	private int sent;
	private int readyAt;
	private boolean lamps;
	private int missingSince = -1;
	private int returned;

	PostTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.sent;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.objects().contains(objectId);
	}

	private Item item() {
		return BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
	}

	/** Whether there is pressure in the line: a capsule can go. */
	public boolean ready() {
		return status() == Status.ACTIVE && this.round.playTicks() >= this.readyAt;
	}

	/** Seconds until the next capsule can go. */
	private int secondsLeft() {
		return Math.max(0, (this.readyAt - this.round.playTicks() + 19) / 20);
	}

	/** Files the post gave back (tests). */
	public int returned() {
		return this.returned;
	}

	@Override
	protected void onActivate() {
		this.readyAt = this.round.playTicks();
		lamps(true);
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		Component name = new ItemStack(item()).getHoverName();

		if (!ready()) {
			return Component.translatable("hud.polnoch.hint.post.wait", secondsLeft());
		}

		return Component.translatable(carries(player) ? "hud.polnoch.hint.post.send" : "hud.polnoch.hint.post.need", name, this.sent, target());
	}

	@Override
	public Component holdLabel(ServerPlayer player, RoundObject object) {
		return Component.translatable("hud.polnoch.action.post");
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		return isDone() || !ready() || !carries(player) ? 0 : this.definition.holdTicks();
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		if (!ready()) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.post.wait", secondsLeft()));
			return UseResult.CONSUME;
		}

		if (DeliverTask.take(player.getInventory(), item(), 1) == 0) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.post.need", new ItemStack(item()).getHoverName(), this.sent, target()));
			return UseResult.CONSUME;
		}

		this.sent++;
		this.readyAt = this.round.playTicks() + (int) Math.round(this.definition.seconds() * 20);
		lamps(false);
		Sfx.play(this.round.level(), object.pos(), Sfx.ARCHIVE_CAPSULE, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.POST, Optional.of(player.getUUID()));

		for (ServerPlayer mate : this.round.playersInPlay()) {
			this.round.actionBar(mate, Component.translatable("message.polnoch.trial.post.sent", this.sent, target()));
		}

		if (this.sent >= target()) {
			complete(player);
		}

		return UseResult.CONSUME;
	}

	@Override
	protected void tick() {
		if (isDone()) {
			return;
		}

		if (!this.lamps && ready()) {
			lamps(true);
			stations().forEach(pos -> Sfx.play(this.round.level(), pos, Sfx.ARCHIVE_POST_READY, SoundSource.BLOCKS));
		}

		if (this.round.playTicks() % COUNT_EVERY == 0) {
			countFiles();
		}
	}

	private List<BlockPos> stations() {
		return this.definition.objects().stream().map(this.round::object).flatMap(Optional::stream).map(RoundObject::pos).toList();
	}

	/** The green lamps of every station. */
	private void lamps(boolean ready) {
		this.lamps = ready;
		ServerLevel level = this.round.level();

		for (BlockPos pos : stations()) {
			BlockState state = level.getBlockState(pos);

			if (state.getBlock() instanceof PostStationBlock && state.getValue(PostStationBlock.READY) != ready) {
				level.setBlock(pos, state.setValue(PostStationBlock.READY, ready), Block.UPDATE_CLIENTS);
			}
		}
	}

	/** Whether every file still to go is in a pocket or on the floor; those missing long enough come back. */
	private void countFiles() {
		int missing = target() - this.sent - filesAbout();

		if (missing <= 0) {
			this.missingSince = -1;
			return;
		}

		int now = this.round.playTicks();

		if (this.missingSince < 0) {
			this.missingSince = now;
			return;
		}

		if (now - this.missingSince < RETURN_TICKS || stations().isEmpty()) {
			return;
		}

		this.missingSince = -1;
		// Out of the station nearest to the team: they need not go back for it.
		BlockPos station = nearestStation();
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(station);
		Vec3 at = Vec3.atCenterOf(state.getBlock() instanceof PostStationBlock ? station.relative(state.getValue(PostStationBlock.FACING)) : station.above());
		ItemEntity back = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(item(), missing));
		back.setUnlimitedLifetime();
		back.setDeltaMovement(Vec3.ZERO);
		level.addFreshEntity(back);
		this.returned += missing;
		Sfx.play(level, station, Sfx.ARCHIVE_POST_READY, SoundSource.BLOCKS);

		for (ServerPlayer mate : this.round.playersInPlay()) {
			this.round.message(mate, Component.translatable("message.polnoch.trial.post.returned", new ItemStack(item()).getHoverName()));
		}
	}

	private BlockPos nearestStation() {
		List<BlockPos> stations = stations();
		List<ServerPlayer> players = this.round.playersAble();

		if (players.isEmpty()) {
			return stations.getFirst();
		}

		Vec3 from = players.getFirst().position();
		return stations.stream().min(java.util.Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(from))).orElseThrow();
	}

	/** Files in the pockets of the players in play and on the floors of the map. */
	private int filesAbout() {
		Item item = item();
		int files = 0;

		for (ServerPlayer player : this.round.playersInPlay()) {
			files += count(player.getInventory(), item);
		}

		BlockPos min = this.round.toWorld(BlockPos.ZERO);
		AABB box = new AABB(Vec3.atLowerCornerOf(min), Vec3.atLowerCornerOf(min.offset(this.round.map().sizeX(), this.round.map().sizeY(), this.round.map().sizeZ())));

		for (ItemEntity entity : this.round.level().getEntitiesOfClass(ItemEntity.class, box, entity -> entity.isAlive() && entity.getItem().is(item))) {
			files += entity.getItem().getCount();
		}

		return files;
	}

	private boolean carries(ServerPlayer player) {
		return count(player.getInventory(), item()) > 0;
	}

	private static int count(Inventory inventory, Item item) {
		int total = 0;

		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);

			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}

	/** Done or skipped: the lamps go out, whatever is still carried is taken — the archive has its files. */
	@Override
	protected void onComplete() {
		lamps(false);

		for (ServerPlayer player : this.round.playersInPlay()) {
			DeliverTask.take(player.getInventory(), item(), Integer.MAX_VALUE);
		}
	}
}
