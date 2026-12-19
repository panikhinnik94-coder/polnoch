package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import dev.polnoch.Polnoch;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.Doors;
import dev.polnoch.map.MapObject;

/**
 * v0.6.4 (stage 24, «варианты по сиду: часть дверей заперта или заколочена по-разному, поэтому маршрут меняется от раунда к
 * раунду»): the doors of the seed. The map names plain doors that may be shut (objects {@code door_variant_<n>}, the lower
 * half); the trial says how many to board up and how many to lock ({@link TrialDefinition.DoorVariants}); the round picks
 * them by its seed when its map stands — before the traps, which hang no bell or spring over a door it shut.
 *
 * <p>A boarded door ({@link DoorLock#BOARDED}) a player tears open by hand, long and loud; an enemy breaks it only on the
 * hunt. A locked one ({@link DoorLock#LOCKED}) only a lock pick opens; enemies never. The map keeps a way round every door of
 * the seed, all of them shut at once (tools/map_white_hospital.py, {@code variant_doors}; checked by its plan), so the
 * doors change the way, never whether it is there: the enemies' and the bots' way finding goes round them as they stand.
 */
public final class RoundDoors {
	/** The objects of the map that are doors of the seed: {@code door_variant_<n>}. */
	public static final String PLACE_PREFIX = "door_variant_";
	private static final long SEED_SALT = 0x444F4F5253454544L;

	private final Round round;
	/** The doors this round shut, by their lower half in the world, with their lock. */
	private final Map<BlockPos, DoorLock> shut = new LinkedHashMap<>();

	RoundDoors(Round round) {
		this.round = round;
	}

	/** Boards up and locks the round's doors of the seed. Called once, when the map stands and before the players come in. */
	void setUp(int players) {
		this.shut.clear();
		TrialDefinition.DoorVariants doors = this.round.definition().doors();
		int boarded = Math.max(0, doors.boarded().of(players));
		int locked = Math.max(0, doors.locked().of(players));

		if (boarded + locked == 0) {
			return;
		}

		List<MapObject> places = new ArrayList<>();
		List<String> which = new ArrayList<>();

		for (MapObject object : this.round.map().objects().values()) {
			if (object.id().startsWith(PLACE_PREFIX)) {
				places.add(object);
			}
		}

		// The order of the map's objects is not the seed's business: sorted first, then shuffled by the seed.
		places.sort(Comparator.comparing(MapObject::id));
		Collections.shuffle(places, new Random(this.round.seed() ^ SEED_SALT));
		ServerLevel level = this.round.level();

		for (MapObject place : places) {
			if (boarded + locked == 0) {
				break;
			}

			BlockPos door = this.round.toWorld(place.pos());

			if (Doors.lock(level, door).orElse(null) != DoorLock.NONE) {
				continue;
			}

			DoorLock lock = boarded > 0 ? DoorLock.BOARDED : DoorLock.LOCKED;
			Doors.setLock(level, door, lock);
			this.shut.put(door.immutable(), lock);
			which.add(place.id() + " " + place.pos().toShortString() + " " + lock.id());

			if (lock == DoorLock.BOARDED) {
				boarded--;
			} else {
				locked--;
			}
		}

		Polnoch.LOGGER.info("Round #{}: doors of the seed shut: {} of {} places ({})", this.round.id(), this.shut.size(), places.size(),
				String.join("; ", which));
	}

	/** The doors this round shut — boarded up or locked —, by their lower half in the world. */
	public Map<BlockPos, DoorLock> shut() {
		return Collections.unmodifiableMap(this.shut);
	}

	void clear() {
		this.shut.clear();
	}
}
