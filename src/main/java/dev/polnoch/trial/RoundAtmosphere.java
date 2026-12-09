package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.net.AtmospherePayload;
import dev.polnoch.net.LightSourcesPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.stealth.LightField;

/**
 * The picture of a round (stage 9): what the round tells its players' clients so they can draw the zone —
 *
 * <ul>
 * <li><b>the atmosphere</b> of the trial ({@link Atmosphere}: fog, sky, the colour of the lamps, the darkness, faulty
 *     lamps) when a player comes into the pavilion;</li>
 * <li><b>the sources of the light field</b> ({@link LightField}: the lamps of the hosts, spotlights, emergency lamps)
 *     when the player comes in and whenever they change, at most every {@value #SEND_EVERY} ticks — the clients light
 *     the world with them, so what a player sees is the light the visibility is counted by;</li>
 * <li><b>the emergency lights</b>: when a power section that had light loses it (the blackout, a breaker pulled down),
 *     every so many of its lamps become dim coloured point sources of the light field ({@link Atmosphere.Emergency});
 *     the power coming back puts them out.</li>
 * </ul>
 */
public final class RoundAtmosphere {
	/** The sources go to the clients at most this often, ticks. */
	static final int SEND_EVERY = 2;
	/** Sides a lamp's emergency light may shine from, the first open one wins: ceiling lamps light the floor. */
	private static final Direction[] SIDES = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP};

	private final Round round;
	/** The emergency sources of each dark section, by the section's id. */
	private final Map<String, List<Integer>> emergency = new LinkedHashMap<>();
	/** Sections that have had light in this round: only they can lose it. */
	private final Set<String> hadLight = new HashSet<>();
	private long sentChanges = -1;
	private int ticks;

	RoundAtmosphere(Round round) {
		this.round = round;
	}

	public Atmosphere atmosphere() {
		return this.round.definition().atmosphere();
	}

	/** What a client is told about the look of the zone. */
	public AtmospherePayload payload() {
		return AtmospherePayload.of(atmosphere());
	}

	/** The sources of the round's light as a client gets them. */
	public LightSourcesPayload lights() {
		return LightSourcesPayload.of(this.round.light().sources());
	}

	/** The emergency sources of a section that has lost its light (empty when it has light or has none). */
	public List<Integer> emergency(String section) {
		return List.copyOf(this.emergency.getOrDefault(section, List.of()));
	}

	/** A player came into the pavilion (or back into it): the look of the zone and its light. */
	void enter(ServerPlayer player) {
		PolnochNetwork.send(player, payload());
		PolnochNetwork.send(player, lights());
	}

	void tick() {
		if (++this.ticks % SEND_EVERY != 0) {
			return;
		}

		long changes = this.round.light().changes();

		if (changes == this.sentChanges) {
			return;
		}

		this.sentChanges = changes;
		LightSourcesPayload payload = lights();

		for (ServerPlayer player : inside()) {
			PolnochNetwork.send(player, payload);
		}
	}

	/** The online players in the pavilion, whatever their role: the watchers see the light too. */
	private List<ServerPlayer> inside() {
		List<ServerPlayer> players = new ArrayList<>();
		this.round.instance().ifPresent(instance -> {
			for (ServerPlayer player : this.round.connectedPlayers()) {
				if (player.level() == instance.level()) {
					players.add(player);
				}
			}
		});
		return players;
	}

	/**
	 * A power section got its light or lost it ({@link RoundPower}). Lost, after it had it: its emergency lamps come on;
	 * got: they go out.
	 */
	void powerChanged(String section, List<RoundObject> lamps, boolean lit) {
		List<Integer> on = this.emergency.remove(section);

		if (on != null) {
			on.forEach(this.round.light()::remove);
		}

		if (lit) {
			this.hadLight.add(section);
			return;
		}

		Atmosphere.Emergency rule = atmosphere().emergency();

		if (!rule.on() || !this.hadLight.contains(section)) {
			return;
		}

		ServerLevel level = this.round.level();
		List<RoundObject> ordered = lamps.stream().sorted(Comparator.comparing(RoundObject::id)).toList();
		List<Integer> ids = new ArrayList<>();

		for (int i = 0; i < ordered.size(); i += rule.every()) {
			Vec3 at = lightPoint(level, ordered.get(i).pos());
			ids.add(this.round.light().addPoint(at, rule.level(), rule.range(), rule.color()).id());
		}

		this.emergency.put(section, ids);
	}

	/**
	 * Where the light of a lamp block comes from: just outside its first open side (a lamp is a solid block — a ray from
	 * inside it would see nothing).
	 */
	static Vec3 lightPoint(ServerLevel level, BlockPos lamp) {
		Vec3 middle = Vec3.atCenterOf(lamp);

		for (Direction side : SIDES) {
			BlockPos next = lamp.relative(side);

			if (level.getBlockState(next).getCollisionShape(level, next).isEmpty()) {
				return middle.add(side.getStepX() * 0.75, side.getStepY() * 0.75, side.getStepZ() * 0.75);
			}
		}

		return middle;
	}

	/** The round ends: the light field goes with it, and so do its emergency lamps. */
	void clear() {
		for (List<Integer> ids : this.emergency.values()) {
			ids.forEach(this.round.light()::remove);
		}

		this.emergency.clear();
		this.hadLight.clear();
		this.sentChanges = -1;
	}
}
