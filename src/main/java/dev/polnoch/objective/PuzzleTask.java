package dev.polnoch.objective;

import java.util.List;
import java.util.Optional;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;

import dev.polnoch.sound.Sfx;

/**
 * A code lock: press the buttons in the right order. The order comes from the round seed; the note
 * (the {@code hint} object) shows it. A wrong button starts the code over.
 */
final class PuzzleTask extends TaskRuntime {
	private List<String> code = List.of();
	private int entered;

	PuzzleTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	/** The button order of this round. */
	List<String> code() {
		return this.code;
	}

	@Override
	public int progress() {
		return isDone() ? target() : this.entered;
	}

	@Override
	public int target() {
		return this.definition.codeLength();
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.objects().contains(objectId) || this.definition.hint().map(objectId::equals).orElse(false);
	}

	@Override
	protected void onActivate() {
		this.code = SlotPicker.pick(this.definition.objects(), this.definition.codeLength(), this.round.seed(), "puzzle:" + id());
		this.entered = 0;
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		if (isHint(object)) {
			showHint(player);
			return UseResult.CONSUME;
		}

		if (object.id().equals(this.code.get(this.entered))) {
			this.entered++;

			if (this.entered >= this.code.size()) {
				Sfx.play(this.round.level(), object.pos(), Sfx.KEYPAD_OK, SoundSource.BLOCKS);
				complete(player);
			} else {
				Sfx.play(this.round.level(), object.pos(), Sfx.KEYPAD_PRESS, SoundSource.BLOCKS);
				this.round.actionBar(player, Component.translatable("message.polnoch.trial.puzzle.progress", this.entered, this.code.size()));
			}
		} else {
			this.entered = object.id().equals(this.code.getFirst()) ? 1 : 0;
			Sfx.play(this.round.level(), object.pos(), Sfx.KEYPAD_FAIL, SoundSource.BLOCKS);
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.puzzle.wrong"));
		}

		return UseResult.PASS;
	}

	@Override
	protected UseResult useAfterDone(ServerPlayer player, RoundObject object) {
		if (isHint(object)) {
			showHint(player);
			return UseResult.CONSUME;
		}

		return UseResult.PASS;
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		if (isHint(object)) {
			return Component.translatable("hud.polnoch.hint.read");
		}

		return Component.translatable("hud.polnoch.hint.press",
				object.label().map(key -> (Component) Component.translatable(key)).orElse(Component.literal(object.id())));
	}

	@Override
	public Optional<Component> hintAfterDone(ServerPlayer player, RoundObject object) {
		return isHint(object) ? Optional.of(Component.translatable("hud.polnoch.hint.read")) : Optional.empty();
	}

	private boolean isHint(RoundObject object) {
		return this.definition.hint().map(object.id()::equals).orElse(false);
	}

	private void showHint(ServerPlayer player) {
		MutableComponent order = Component.empty();

		for (int i = 0; i < this.code.size(); i++) {
			if (i > 0) {
				order.append(" → ");
			}

			String button = this.code.get(i);
			order.append(this.round.object(button).flatMap(RoundObject::label).map(key -> (Component) Component.translatable(key)).orElse(Component.literal(button)));
		}

		this.round.message(player, Component.translatable("message.polnoch.trial.puzzle.hint", order));
	}
}
