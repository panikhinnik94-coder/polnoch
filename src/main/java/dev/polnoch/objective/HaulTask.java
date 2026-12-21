package dev.polnoch.objective;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 16, «Растопка»: a load hauled from its heaps to an object one at a time — coal by the bucket from the heaps of the
 * coal store into the firebox of the boiler. A player on their feet holds the use button on a heap ({@code objects}) and
 * fills a bucket ({@code item}) — one in the hands at a time —, then holds it on the receiver ({@code object}) and the
 * load goes in. {@code count} loads do the task; the heaps never run out.
 *
 * <p>«Носить уголь вёдрами (шумно)»: a full bucket clanks — every {@link #CLANK_EVERY} ticks its carrier walks or runs
 * a noise ({@code noise_radius.bucket}) goes out from them; creeping, they carry it in silence. Scooping and throwing in
 * are loud too. When the task is done (or skipped) the buckets still in hands are taken back.
 */
final class HaulTask extends TaskRuntime {
	/** A walking carrier's bucket clanks this often. */
	static final int CLANK_EVERY = 12;
	/** A carrier who moved less than this in a tick stands still. */
	static final double STILL = 0.04;

	private final Map<UUID, Vec3> last = new HashMap<>();
	private final Map<UUID, Integer> walked = new HashMap<>();
	private int hauled;

	HaulTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.hauled;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return receiver(objectId) || this.definition.objects().contains(objectId);
	}

	private boolean receiver(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	private Item item() {
		return BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow());
	}

	/** Loads hauled so far (for the tests and the bots). */
	public int hauled() {
		return isDone() ? target() : this.hauled;
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		Component name = new ItemStack(item()).getHoverName();
		boolean carries = carries(player);

		if (receiver(object.id())) {
			return carries ? Component.translatable("hud.polnoch.hint.haul.put", name, this.hauled, target())
					: Component.translatable("hud.polnoch.hint.haul.need", name, this.hauled, target());
		}

		return carries ? Component.translatable("hud.polnoch.hint.haul.full", name) : Component.translatable("hud.polnoch.hint.haul.take", name);
	}

	@Override
	public Component holdLabel(ServerPlayer player, RoundObject object) {
		return Component.translatable(receiver(object.id()) ? "hud.polnoch.action.haul.put" : "hud.polnoch.action.haul.take");
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		if (isDone()) {
			return 0;
		}

		// A click says what is wrong: hands full at a heap, nothing to put in at the receiver.
		boolean carries = carries(player);
		return receiver(object.id()) == carries ? this.definition.holdTicks() : 0;
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		Item item = item();
		Component name = new ItemStack(item).getHoverName();

		if (receiver(object.id())) {
			if (DeliverTask.take(player.getInventory(), item, 1) == 0) {
				this.round.actionBar(player, Component.translatable("message.polnoch.trial.haul.need", name, this.hauled, target()));
				return UseResult.CONSUME;
			}

			this.hauled++;
			Sfx.play(this.round.level(), object.pos(), Sfx.FOUNDRY_COAL, SoundSource.BLOCKS);
			this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.BUCKET, Optional.of(player.getUUID()));
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.haul.put", name, this.hauled, target()));

			if (this.hauled >= target()) {
				complete(player);
			}

			return UseResult.CONSUME;
		}

		if (carries(player)) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.haul.full", name));
			return UseResult.CONSUME;
		}

		ItemStack stack = new ItemStack(item);

		if (!player.getInventory().add(stack.copy())) {
			ItemEntity drop = new ItemEntity(this.round.level(), player.getX(), player.getY(), player.getZ(), stack.copy());
			drop.setUnlimitedLifetime();
			this.round.level().addFreshEntity(drop);
		}

		Sfx.play(this.round.level(), object.pos(), Sfx.FOUNDRY_SHOVEL, SoundSource.BLOCKS);
		this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.BUCKET, Optional.of(player.getUUID()));
		this.round.actionBar(player, Component.translatable("message.polnoch.trial.haul.taken", name));
		return UseResult.CONSUME;
	}

	@Override
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		return UseResult.CONSUME;
	}

	/** Every tick of the task: the buckets of those who walk with them clank. */
	@Override
	protected void tick() {
		if (isDone()) {
			return;
		}

		for (ServerPlayer player : this.round.playersAble()) {
			UUID id = player.getUUID();
			Vec3 now = player.position();
			Vec3 before = this.last.put(id, now);

			if (before == null || !carries(player)) {
				this.walked.remove(id);
				continue;
			}

			double moved = Math.hypot(now.x - before.x, now.z - before.z);

			if (moved < STILL || player.isShiftKeyDown()) {
				continue;
			}

			int ticks = this.walked.merge(id, 1, Integer::sum);

			if (ticks % CLANK_EVERY == 0) {
				Sfx.play(this.round.level(), now, Sfx.FOUNDRY_BUCKET, SoundSource.PLAYERS);
				this.round.noise(now, NoiseKind.BUCKET, Optional.of(id));
			}
		}
	}

	/** Done or skipped: whatever is still carried goes back to the heap. */
	@Override
	protected void onComplete() {
		Item item = item();

		for (ServerPlayer player : this.round.playersInPlay()) {
			DeliverTask.take(player.getInventory(), item, Integer.MAX_VALUE);
		}

		this.last.clear();
		this.walked.clear();
	}

	@Override
	protected void playerGone(UUID player) {
		this.last.remove(player);
		this.walked.remove(player);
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
}
