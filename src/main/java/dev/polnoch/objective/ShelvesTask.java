package dev.polnoch.objective;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;

import dev.polnoch.sound.Sfx;

/**
 * Stage 17, «Дела»: «по карточкам найти дела на стеллажах, стеллажи двигаются громко». The {@code count} files the cards
 * name stand in the mobile stacks, each in an aisle between two carriages, its red tag out of the shelf. The aisles are
 * shut: a player turns the wheel of a carriage and it rolls — loudly ({@code dev.polnoch.trial.RoundArchive}) — and the
 * aisle beside it opens. A file taken (the use button held) is a key item of whoever took it ({@code item}); all of them
 * taken, the task is done.
 */
public final class ShelvesTask extends TaskRuntime {
	/** The files still in their shelves: the object of each and the file. */
	private final Map<String, CaseFile> left = new LinkedHashMap<>();
	private List<CaseFile> files = List.of();
	private int taken;

	ShelvesTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.taken;
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return objectId.startsWith(id() + "#");
	}

	@Override
	public List<BlockPos> pickups() {
		return this.left.keySet().stream().map(this.round::object).flatMap(Optional::stream).map(RoundObject::pos).toList();
	}

	/** Every file of the round, as the seed has them. */
	public List<CaseFile> files() {
		return this.files;
	}

	/** The files still in the stacks: from the start of the round, before the task itself has begun. */
	public List<CaseFile> left() {
		return status() == Status.LOCKED ? List.of() : List.copyOf(this.left.values());
	}

	@Override
	protected void onActivate() {
		this.files = CaseFile.of(this.round.map(), this.round.seed(), target());
		this.round.shelving().ifPresent(stacks -> {
			for (CaseFile file : this.files) {
				String objectId = id() + "#" + file.number();
				this.round.addObject(objectId, stacks.put(file), Optional.empty());
				this.left.put(objectId, file);
			}
		});
	}

	private boolean open(CaseFile file) {
		return this.round.shelving().map(stacks -> stacks.open(file)).orElse(false);
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		CaseFile file = this.left.get(object.id());

		if (file == null) {
			return title();
		}

		return Component.translatable(open(file) ? "hud.polnoch.hint.shelves.take" : "hud.polnoch.hint.shelves.shut", file.mark());
	}

	@Override
	public Component holdLabel(ServerPlayer player, RoundObject object) {
		return Component.translatable("hud.polnoch.action.shelves");
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		CaseFile file = this.left.get(object.id());
		return isDone() || file == null || !open(file) ? 0 : this.definition.holdTicks();
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		CaseFile file = this.left.get(object.id());

		if (file == null) {
			return UseResult.CONSUME;
		}

		if (!open(file)) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.shelves.shut", file.mark()));
			return UseResult.CONSUME;
		}

		this.left.remove(object.id());
		this.round.shelving().ifPresent(stacks -> stacks.take(object.pos()));
		this.round.removeObject(object.id());
		this.taken++;
		ItemStack stack = new ItemStack(BuiltInRegistries.ITEM.getValue(this.definition.item().orElseThrow()));

		if (!player.getInventory().add(stack.copy())) {
			ItemEntity drop = new ItemEntity(this.round.level(), player.getX(), player.getY(), player.getZ(), stack.copy());
			drop.setUnlimitedLifetime();
			this.round.level().addFreshEntity(drop);
		}

		Sfx.play(this.round.level(), object.pos(), Sfx.ARCHIVE_CASE, SoundSource.PLAYERS);

		for (ServerPlayer mate : this.round.playersInPlay()) {
			this.round.actionBar(mate, Component.translatable("message.polnoch.trial.shelves.taken", file.mark(), this.taken, target()));
		}

		if (this.taken >= target()) {
			complete(player);
		}

		return UseResult.CONSUME;
	}

	/** Skipped by a command: the files left go back into the depth of their shelves. */
	@Override
	protected void onComplete() {
		for (String objectId : List.copyOf(this.left.keySet())) {
			this.round.object(objectId).ifPresent(object -> this.round.shelving().ifPresent(stacks -> stacks.take(object.pos())));
			this.round.removeObject(objectId);
		}

		this.left.clear();
	}
}
