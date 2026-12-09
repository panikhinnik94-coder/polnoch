package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.Enemies;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.instance.BlockPlacer;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The power of a round (stage 15): the trial's power sections ({@code power}), each a group of lamps of the map and a
 * breaker on a wall. A section has light when it has its fuse (the script's action {@code power}: a fuse went into its
 * box) and its breaker is up. Players push a breaker up or pull it down by holding the use button on it (a loud clunk);
 * Доктор Шелест pulls them down to put a floor in the dark ({@code Enemies.Host#pullBreaker}). The lamps are switched
 * by their {@code lit} property: a bright lamp stays bright, a dim one dim. Each change is an event on the round's bus
 * ({@code power_on}, {@code power_off}).
 */
public final class RoundPower {
	/** Pushing or pulling a breaker by hand takes this long. */
	static final int HOLD_TICKS = 20;

	private final Round round;
	private final Map<String, Section> sections = new LinkedHashMap<>();

	RoundPower(Round round) {
		this.round = round;

		for (TrialDefinition.PowerSection section : round.definition().power()) {
			this.sections.put(section.id(), new Section(section));
		}
	}

	private static final class Section {
		final TrialDefinition.PowerSection definition;
		boolean fused;
		boolean up = true;

		Section(TrialDefinition.PowerSection definition) {
			this.definition = definition;
		}

		boolean lit() {
			return this.fused && this.up;
		}
	}

	/** Every section of the trial, in its order. */
	public List<String> sections() {
		return List.copyOf(this.sections.keySet());
	}

	/** Whether a section has light now. */
	public boolean lit(String section) {
		Section found = this.sections.get(section);
		return found != null && found.lit();
	}

	/** Whether a section has its fuse. */
	public boolean fused(String section) {
		Section found = this.sections.get(section);
		return found != null && found.fused;
	}

	/**
	 * The script's action {@code power}: {@code on} gives the section (or every one, {@code *}) its fuse and puts its
	 * breaker up; otherwise its breaker goes down and it is dark.
	 */
	public void set(String section, boolean on) {
		for (Section target : select(section)) {
			if (on) {
				target.fused = true;
				target.up = true;
			} else {
				target.up = false;
			}

			apply(target, Optional.empty(), -1);
		}
	}

	private List<Section> select(String section) {
		if (section.equals("*")) {
			return List.copyOf(this.sections.values());
		}

		Section found = this.sections.get(section);

		if (found == null) {
			Polnoch.LOGGER.warn("Round #{}: no power section '{}'", this.round.id(), section);
			return List.of();
		}

		return List.of(found);
	}

	/** An enemy pulled the breaker of the section. */
	void pull(String section, int enemy) {
		Section found = this.sections.get(section);

		if (found == null || !found.up) {
			return;
		}

		found.up = false;
		apply(found, Optional.empty(), enemy);
		ServerLevel level = this.round.level();
		this.round.object(found.definition.breaker()).ifPresent(object -> {
			level.playSound(null, object.pos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, 0.6F);
			level.playSound(null, object.pos(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 0.7F);
		});
	}

	/** The lamps and the lever as the section stands; the event on the bus. */
	private void apply(Section section, Optional<UUID> by, int enemy) {
		ServerLevel level = this.round.level();
		boolean lit = section.lit();
		List<RoundObject> lamps = this.round.objectsNamed(section.definition.lamps());

		for (RoundObject lamp : lamps) {
			BlockState state = level.getBlockState(lamp.pos());

			if (state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT) != lit) {
				level.setBlock(lamp.pos(), state.setValue(BlockStateProperties.LIT, lit), BlockPlacer.FLAGS);
			}
		}

		this.round.object(section.definition.breaker()).ifPresent(object -> {
			BlockState state = level.getBlockState(object.pos());

			if (state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED) != section.up) {
				level.setBlock(object.pos(), state.setValue(BlockStateProperties.POWERED, section.up), BlockPlacer.FLAGS);
			}
		});

		// Stage 9: a section that had light and lost it lights its emergency lamps; the power back puts them out.
		this.round.atmosphere().powerChanged(section.definition.id(), lamps, lit);
		Vec3 at = this.round.object(section.definition.breaker()).map(object -> Vec3.atCenterOf(object.pos())).orElse(Vec3.ZERO);
		EventKind kind = lit ? EventKind.POWER_ON : EventKind.POWER_OFF;
		TrialEvent event = by.map(player -> TrialEvent.at(kind, section.definition.id(), player, at)).orElseGet(() -> TrialEvent.at(kind, section.definition.id(), at));
		this.round.post(enemy >= 0 ? event.by(enemy) : event);
	}

	/** The breakers as the enemies see them: where they are and whether their floor has light. */
	List<Enemies.Breaker> breakers() {
		List<Enemies.Breaker> out = new ArrayList<>();
		ServerLevel level = this.round.level();

		for (Section section : this.sections.values()) {
			Optional<RoundObject> object = this.round.object(section.definition.breaker());

			if (object.isEmpty()) {
				continue;
			}

			BlockState state = level.getBlockState(object.get().pos());
			Direction facing = state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) ? state.getValue(BlockStateProperties.HORIZONTAL_FACING)
					: Direction.NORTH;
			out.add(new Enemies.Breaker(section.definition.id(), object.get().pos(), facing, section.lit()));
		}

		return out;
	}

	/** The section whose breaker this object is, if any. */
	private Optional<Section> breakerOf(RoundObject object) {
		return this.sections.values().stream().filter(section -> section.definition.breaker().equals(object.id())).findFirst();
	}

	/** Pushing a breaker up or pulling it down: a hold. Empty when the object is no breaker. */
	Optional<Interaction> interaction(ServerPlayer player, RoundObject object) {
		Optional<Section> found = breakerOf(object);

		if (found.isEmpty()) {
			return Optional.empty();
		}

		Section section = found.get();
		Component name = Component.translatable(section.definition.name());
		String hint = !section.fused ? "hud.polnoch.hint.breaker_dead" : section.up ? "hud.polnoch.hint.breaker_down" : "hud.polnoch.hint.breaker_up";
		String label = section.up ? "hud.polnoch.action.breaker_down" : "hud.polnoch.action.breaker_up";
		return Interaction.hold("breaker:" + object.id(), Component.translatable(hint, name), Component.translatable(label, name), HOLD_TICKS,
						holder -> toggle(holder, section, object))
				.valid(holder -> this.round.state() == RoundState.PLAYING)
				.optional();
	}

	private void toggle(ServerPlayer player, Section section, RoundObject object) {
		ServerLevel level = this.round.level();
		level.playSound(null, object.pos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 1.0F, section.up ? 0.6F : 0.8F);
		this.round.noise(player, NoiseKind.BREAKER, this.round.balance().noiseRadius().breaker(), Vec3.atCenterOf(object.pos()));

		if (!section.fused) {
			this.round.actionBar(player, Component.translatable("message.polnoch.power.no_fuse", Component.translatable(section.definition.name())));
			this.round.flush();
			return;
		}

		section.up = !section.up;
		apply(section, Optional.of(player.getUUID()), -1);

		if (section.up) {
			level.playSound(null, object.pos(), SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.8F, 1.2F);
		}

		// A player's hold ends outside the round's tick: its events are handled at once.
		this.round.flush();
	}
}
