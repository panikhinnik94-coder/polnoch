package dev.polnoch.trial;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.sound.Sfx;
import dev.polnoch.trial.instance.BlockPlacer;

/**
 * The objects of a round: the named blocks of its map (buttons, the fuse box, doors, lamps) and the things that appear
 * only in this round (an item at its slot), by name and by place. What scripts do to them — open a door, light a lamp —
 * is here too: the action names one object or a group ({@code lamp_*}).
 */
public final class RoundObjects {
	private final Round round;
	private final Map<String, RoundObject> objects = new LinkedHashMap<>();
	private final Map<BlockPos, String> byPos = new HashMap<>();

	RoundObjects(Round round) {
		this.round = round;
	}

	public Optional<RoundObject> get(String objectId) {
		return Optional.ofNullable(this.objects.get(objectId));
	}

	/** The object at a world position, if any. */
	public Optional<RoundObject> at(BlockPos pos) {
		String objectId = this.byPos.get(pos);
		return objectId == null ? Optional.empty() : get(objectId);
	}

	public RoundObject add(String objectId, BlockPos pos, Optional<String> label) {
		remove(objectId);
		RoundObject object = new RoundObject(objectId, pos.immutable(), label);
		this.objects.put(objectId, object);
		this.byPos.put(object.pos(), objectId);
		return object;
	}

	public void remove(String objectId) {
		RoundObject removed = this.objects.remove(objectId);

		if (removed != null) {
			this.byPos.remove(removed.pos(), objectId);
		}
	}

	public RoundObject move(String objectId, BlockPos pos) {
		RoundObject object = this.objects.get(objectId);

		if (object == null) {
			throw new IllegalArgumentException("no object " + objectId);
		}

		return add(objectId, pos, object.label());
	}

	/**
	 * The objects a script action names: the one with this id, or — when the name ends with {@code *} — every object
	 * whose id starts with what is before it ({@code lamp_a_*}: all lamps of a zone, {@code gate_*}: the leaves of a
	 * gate). A big map has too many lamps to list each in every scene.
	 */
	public List<RoundObject> named(String name) {
		if (!name.endsWith(MapTemplate.GROUP_SUFFIX)) {
			return get(name).map(List::of).orElse(List.of());
		}

		String prefix = name.substring(0, name.length() - MapTemplate.GROUP_SUFFIX.length());
		return this.objects.entrySet().stream().filter(entry -> entry.getKey().startsWith(prefix)).map(Map.Entry::getValue).toList();
	}

	/**
	 * Opens or closes a door object (both halves). A door of the Institute that the script opens is unlocked too (a
	 * sealed exit opens for good); vanilla doors just switch.
	 */
	void setDoor(String objectId, boolean open) {
		ServerLevel level = this.round.level();

		named(objectId).forEach(object -> {
			if (Doors.isDoor(level, object.pos())) {
				if (open) {
					Doors.setLock(level, object.pos(), DoorLock.NONE);
				}

				Doors.set(level, object.pos(), open ? DoorOpening.OPEN : DoorOpening.CLOSED);
				Sfx.play(level, Doors.centre(object.pos()), open ? Sfx.DOOR_OPEN : Sfx.DOOR_CLOSE, SoundSource.BLOCKS);
				return;
			}

			for (BlockPos pos : List.of(object.pos(), object.pos().above())) {
				BlockState state = level.getBlockState(pos);

				if (state.hasProperty(BlockStateProperties.OPEN)) {
					level.setBlock(pos, state.setValue(BlockStateProperties.OPEN, open), BlockPlacer.FLAGS);
				}
			}

			Sfx.play(level, object.pos(), open ? Sfx.GATE_OPEN : Sfx.GATE_CLOSE, SoundSource.BLOCKS);
		});
	}

	/**
	 * Replaces the block of an object (a lamp lights up). Where the object's block can be lit and so can the block
	 * written, the object only lights up or goes out (stage 23): a lamp of the map keeps its kind, power and direction,
	 * and a signal lamp stays one, when a script lights a group ({@code "lamp_*"}) with {@code "polnoch:lamp[lit=true]"}.
	 */
	void setBlock(String objectId, BlockState state) {
		ServerLevel level = this.round.level();
		named(objectId).forEach(object -> {
			BlockState current = level.getBlockState(object.pos());
			BlockState next;

			if (current.hasProperty(BlockStateProperties.LIT) && state.hasProperty(BlockStateProperties.LIT)) {
				next = current.setValue(BlockStateProperties.LIT, state.getValue(BlockStateProperties.LIT));
			} else if (current.is(state.getBlock()) && current.hasProperty(BlockStateProperties.HORIZONTAL_FACING)
					&& state.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
				// Stage 16: the same block turned another way keeps the way it faces (a valve opened, a ladle filled).
				next = state.setValue(BlockStateProperties.HORIZONTAL_FACING, current.getValue(BlockStateProperties.HORIZONTAL_FACING));
			} else {
				next = state;
			}

			level.setBlock(object.pos(), next, BlockPlacer.FLAGS);
		});
	}
}
