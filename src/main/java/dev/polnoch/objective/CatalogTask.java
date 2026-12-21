package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.sound.Sfx;
import dev.polnoch.stealth.NoiseKind;

/**
 * Stage 17, «Каталог»: «по шифрам из записок найти в каталоге 4 карточки (головоломка)». {@code count} request slips lie at
 * slots chosen by the seed; a slip read tells the whole team its shelf mark ({@link CaseFile#mark}). The year of a mark
 * finds the cabinet (the years are on the plate over it), the letter the drawer. A player holds the use button on a drawer
 * ({@code objects}): the card of a mark the team has read is in it — found, it says where the file stands; no such card —
 * the drawer slams, and that is heard ({@code noise_radius.drawer}). Without a single mark to look for, a drawer has nothing
 * to say. The marks and the places are what the team knows, nobody carries them: aiming at a drawer shows what is still
 * wanted, and, all cards found, where the files are.
 */
public final class CatalogTask extends TaskRuntime {
	/** The slips still on the tables: the object of each and the number of its file. */
	private final Map<String, Integer> slips = new LinkedHashMap<>();
	private final Set<Integer> read = new LinkedHashSet<>();
	private final Set<Integer> found = new LinkedHashSet<>();
	private List<CaseFile> files = List.of();
	private int slams;

	CatalogTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.found.size();
	}

	@Override
	public int target() {
		return this.definition.count();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return objectId.startsWith(id() + "#") || this.definition.objects().contains(objectId);
	}

	/** The slips glow, the drawers do not: which one is the puzzle. */
	@Override
	public List<String> markedObjects() {
		return List.of();
	}

	@Override
	public List<BlockPos> pickups() {
		return this.slips.keySet().stream().map(this.round::object).flatMap(Optional::stream).map(RoundObject::pos).toList();
	}

	/** Every file of the round, as the seed has them. */
	public List<CaseFile> files() {
		return this.files;
	}

	/** The files whose slip has been read and whose card is not found. */
	public List<CaseFile> wanted() {
		return this.files.stream().filter(file -> this.read.contains(file.number()) && !this.found.contains(file.number())).toList();
	}

	/** Whether the card of a file is found. */
	public boolean found(CaseFile file) {
		return isDone() || this.found.contains(file.number());
	}

	/** Drawers slammed for nothing. */
	public int slams() {
		return this.slams;
	}

	@Override
	protected void onActivate() {
		this.files = CaseFile.of(this.round.map(), this.round.seed(), target());
		List<BlockPos> slots = this.round.map().slots().getOrDefault(this.definition.slots().orElseThrow(), List.of());
		List<BlockPos> chosen = SlotPicker.pick(slots, target(), this.round.seed(), "catalog:" + id());

		for (int i = 0; i < chosen.size() && i < this.files.size(); i++) {
			BlockPos pos = this.round.toWorld(chosen.get(i));
			this.round.level().setBlock(pos, this.definition.pickupBlock(), CollectTask.FLAGS);
			String objectId = id() + "#" + this.files.get(i).number();
			this.round.addObject(objectId, pos, Optional.empty());
			this.slips.put(objectId, this.files.get(i).number());
		}
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		if (this.slips.containsKey(object.id())) {
			return Component.translatable("hud.polnoch.hint.catalog.slip");
		}

		List<CaseFile> wanted = wanted();
		return wanted.isEmpty()
				? Component.translatable("hud.polnoch.hint.catalog.nothing", CaseFile.letters(object.id()), CaseFile.years(object.id()))
				: Component.translatable("hud.polnoch.hint.catalog.drawer", CaseFile.letters(object.id()), CaseFile.years(object.id()), marks(wanted));
	}

	@Override
	public Component holdLabel(ServerPlayer player, RoundObject object) {
		return Component.translatable("hud.polnoch.action.catalog");
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		// A slip is read at a click; a drawer is searched while there is something to look for in it.
		return isDone() || this.slips.containsKey(object.id()) || wanted().isEmpty() ? 0 : this.definition.holdTicks();
	}

	@Override
	public Optional<Component> hintAfterDone(ServerPlayer player, RoundObject object) {
		return this.files.isEmpty() ? Optional.empty() : Optional.of(Component.translatable("hud.polnoch.hint.catalog.done"));
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		Integer slip = this.slips.remove(object.id());

		if (slip != null) {
			read(player, object, slip);
			return UseResult.CONSUME;
		}

		List<CaseFile> wanted = wanted();

		if (wanted.isEmpty()) {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.catalog.nothing"));
			return UseResult.CONSUME;
		}

		Optional<CaseFile> card = wanted.stream().filter(file -> file.drawer().equals(object.id())).findFirst();

		if (card.isEmpty()) {
			this.slams++;
			Sfx.play(this.round.level(), object.pos(), Sfx.ARCHIVE_DRAWER_SHUT, SoundSource.BLOCKS);
			this.round.noise(Vec3.atCenterOf(object.pos()), NoiseKind.DRAWER, Optional.of(player.getUUID()));
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.catalog.wrong", marks(wanted)));
			return UseResult.CONSUME;
		}

		this.found.add(card.get().number());
		open(object.pos());
		Sfx.play(this.round.level(), object.pos(), Sfx.ARCHIVE_DRAWER, SoundSource.BLOCKS);
		Component text = Component.translatable("message.polnoch.trial.catalog.card", card.get().mark(), card.get().place(), this.found.size(), target());

		for (ServerPlayer mate : this.round.playersInPlay()) {
			this.round.message(mate, text);
		}

		if (this.found.size() >= target()) {
			complete(player);
		}

		return UseResult.CONSUME;
	}

	/** After the catalogue is done its drawers say where the files are. */
	@Override
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		if (!this.files.isEmpty()) {
			this.round.message(player, Component.translatable("message.polnoch.trial.catalog.places", places(this.files)));
		}

		return UseResult.CONSUME;
	}

	private void read(ServerPlayer player, RoundObject object, int number) {
		this.round.level().setBlock(object.pos(), Blocks.AIR.defaultBlockState(), CollectTask.FLAGS);
		this.round.removeObject(object.id());
		this.read.add(number);
		Sfx.play(this.round.level(), object.pos(), Sfx.ARCHIVE_PAGE, SoundSource.PLAYERS);
		String mark = this.files.get(number - 1).mark();

		for (ServerPlayer mate : this.round.playersInPlay()) {
			this.round.message(mate, Component.translatable("message.polnoch.trial.catalog.slip", mark, this.read.size(), target()));
		}
	}

	/** A drawer pulled out for good: its card is found. */
	private void open(BlockPos pos) {
		BlockState state = this.round.level().getBlockState(pos);

		if (state.hasProperty(BlockStateProperties.OPEN)) {
			this.round.level().setBlock(pos, state.setValue(BlockStateProperties.OPEN, true), Block.UPDATE_CLIENTS);
		}
	}

	private static Component marks(List<CaseFile> files) {
		return Component.literal(String.join(", ", files.stream().map(CaseFile::mark).toList()));
	}

	private static Component places(List<CaseFile> files) {
		MutableComponent text = Component.empty();

		for (CaseFile file : files) {
			if (!text.getSiblings().isEmpty()) {
				text.append("; ");
			}

			text.append(Component.translatable("trial.polnoch.case.line", file.mark(), file.bay(), file.aisle(), file.aisle() + 1));
		}

		return text;
	}

	/** Done, or skipped by a command: the slips left are taken away, every drawer with a card stands open. */
	@Override
	protected void onComplete() {
		for (String objectId : List.copyOf(this.slips.keySet())) {
			this.round.object(objectId).ifPresent(object -> this.round.level().setBlock(object.pos(), Blocks.AIR.defaultBlockState(), CollectTask.FLAGS));
			this.round.removeObject(objectId);
		}

		this.slips.clear();

		for (CaseFile file : new ArrayList<>(this.files)) {
			this.read.add(file.number());
			this.found.add(file.number());
			this.round.object(file.drawer()).ifPresent(object -> open(object.pos()));
		}
	}
}
