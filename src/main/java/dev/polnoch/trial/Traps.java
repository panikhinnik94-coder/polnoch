package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.Motion;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trap.TripwireBlock;

/**
 * The traps of a round (stage 6). For now these are tripwires — «растяжки»: a wire with empty bottles across a corridor
 * or just inside a doorway.
 *
 * <ul>
 * <li>Where: the map names the places ({@link MapTemplate#tripwires()}), the trial says how many hang
 *     ({@code tripwires}: base + per_player × players), the round picks them by its seed.</li>
 * <li>Setting one off: a player in play whose feet are in a block of the wire, walking or running. The bottles clatter
 *     ({@link NoiseKind#TRIPWIRE}, as loud as a thrown bottle; the noise is the player's, so enemies come), the whole
 *     wire falls.</li>
 * <li>Not setting it off: crouching or crawling over it, or jumping over (the landing is its own noise). A slide takes
 *     the wire along. Enemies hung the wires and step over them.</li>
 * <li>Cutting it: hold the use key on the wire for {@code stealth.tripwire_disarm_seconds}; silent.</li>
 * </ul>
 * «Эхо» of the second level shows wires as it shows snares ({@link #wires()}).
 */
public final class Traps {
	/** Feet this far above the floor of the wire's block are over it (a jump). */
	static final double CLEAR_HEIGHT = 0.4;
	private static final long SEED_SALT = 0x5452495057495245L;

	private final Round round;
	/** Every block of a hung wire → the blocks of its whole line. */
	private final Map<BlockPos, List<BlockPos>> wires = new HashMap<>();
	private int hung;
	private int triggered;
	private int disarmed;

	Traps(Round round) {
		this.round = round;
	}

	/** Hangs the round's tripwires. Called once, when the map is placed and before the players come in. */
	void setUp(int players) {
		int count = this.round.definition().tripwiresFor(players);

		if (count <= 0) {
			return;
		}

		MapTemplate map = this.round.map();
		List<List<BlockPos>> places = new ArrayList<>(map.tripwires());
		Collections.shuffle(places, new Random(this.round.seed() ^ SEED_SALT));
		ServerLevel level = this.round.level();

		for (List<BlockPos> place : places.subList(0, Math.min(count, places.size()))) {
			BlockState state = PolnochBlocks.TRIPWIRE.defaultBlockState().setValue(TripwireBlock.AXIS, axisOf(map, place));
			List<BlockPos> line = place.stream().map(this.round::toWorld).toList();

			for (BlockPos pos : line) {
				level.setBlock(pos, state, Block.UPDATE_CLIENTS);
				this.wires.put(pos, line);
			}

			this.hung++;
		}

		Polnoch.LOGGER.info("Round #{}: {} tripwire(s) hung of {} places", this.round.id(), this.hung, places.size());
	}

	/**
	 * The way a wire runs. A line of several blocks runs along itself; a single block hangs across the way in: behind a
	 * door it runs along the wall the door is in, otherwise between the two walls it touches.
	 */
	static Direction.Axis axisOf(MapTemplate map, List<BlockPos> place) {
		if (place.size() > 1) {
			return place.get(0).getX() != place.get(1).getX() ? Direction.Axis.X : Direction.Axis.Z;
		}

		BlockPos cell = place.getFirst();
		boolean doorNorthSouth = isDoor(map, cell.north()) || isDoor(map, cell.south());
		boolean doorWestEast = isDoor(map, cell.west()) || isDoor(map, cell.east());

		if (doorNorthSouth != doorWestEast) {
			return doorNorthSouth ? Direction.Axis.X : Direction.Axis.Z;
		}

		boolean wallsWestEast = isSolid(map, cell.west()) && isSolid(map, cell.east());
		boolean wallsNorthSouth = isSolid(map, cell.north()) && isSolid(map, cell.south());
		return wallsNorthSouth && !wallsWestEast ? Direction.Axis.Z : Direction.Axis.X;
	}

	private static boolean isDoor(MapTemplate map, BlockPos pos) {
		return map.getState(pos.getX(), pos.getY(), pos.getZ()).getBlock() instanceof InstituteDoorBlock;
	}

	private static boolean isSolid(MapTemplate map, BlockPos pos) {
		return map.getState(pos.getX(), pos.getY(), pos.getZ()).canOcclude();
	}

	/** Every tick of the playing state: whoever walks into a wire sets it off. */
	void tick() {
		if (this.wires.isEmpty()) {
			return;
		}

		for (ServerPlayer player : this.round.playersInPlay()) {
			BlockPos feet = player.blockPosition();
			List<BlockPos> line = this.wires.get(feet);

			if (line == null || player.getY() - feet.getY() > CLEAR_HEIGHT || careful(player)) {
				continue;
			}

			trigger(player, feet, line);
		}
	}

	/** Crouching or crawling: the player lifts the wire over themselves or steps over it. A slide takes it along. */
	private boolean careful(ServerPlayer player) {
		Optional<BodyState> body = this.round.body(player.getUUID()).map(Body::state);

		if (body.map(state -> state.motion() == Motion.SLIDE).orElse(false)) {
			return false;
		}

		Pose pose = player.getPose();
		return body.map(BodyState::prone).orElse(false) || player.isShiftKeyDown() || pose == Pose.CROUCHING || pose == Pose.SWIMMING;
	}

	private void trigger(ServerPlayer player, BlockPos at, List<BlockPos> line) {
		remove(line);
		this.triggered++;
		Vec3 where = Vec3.atCenterOf(at);
		ServerLevel level = this.round.level();
		level.playSound(null, at, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.6F, 0.7F);
		level.playSound(null, at, SoundEvents.TRIPWIRE_CLICK_ON, SoundSource.BLOCKS, 1.4F, 0.6F);
		this.round.noise(player, NoiseKind.TRIPWIRE, where);
		this.round.actionBar(player, Component.translatable("message.polnoch.tripwire.triggered"));
		Polnoch.LOGGER.info("Round #{}: {} set off a tripwire at {}", this.round.id(), player.getName().getString(), at.toShortString());
	}

	private void remove(List<BlockPos> line) {
		ServerLevel level = this.round.level();

		for (BlockPos pos : line) {
			this.wires.remove(pos);

			if (level.getBlockState(pos).is(PolnochBlocks.TRIPWIRE)) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
			}
		}
	}

	/** Cutting the wire a player looks at: a silent hold. Empty when the block is not a wire of this round. */
	Optional<Interaction> interaction(ServerPlayer player, BlockPos pos) {
		List<BlockPos> line = this.wires.get(pos);

		if (line == null) {
			return Optional.empty();
		}

		int ticks = (int) Math.round(this.round.balance().stealth().tripwireDisarmSeconds() * 20);
		return Interaction.hold("tripwire:" + line.getFirst().asLong(), Component.translatable("hud.polnoch.hint.tripwire"),
						Component.translatable("hud.polnoch.action.tripwire"), ticks, holder -> disarm(holder, line))
				.valid(holder -> this.wires.get(pos) == line)
				.optional();
	}

	private void disarm(ServerPlayer player, List<BlockPos> line) {
		if (this.wires.get(line.getFirst()) != line) {
			return;
		}

		remove(line);
		this.disarmed++;
		this.round.level().playSound(null, line.getFirst(), SoundEvents.SHEEP_SHEAR, SoundSource.BLOCKS, 0.3F, 1.4F);
		this.round.actionBar(player, Component.translatable("message.polnoch.tripwire.disarmed"));
	}

	/** Forgets the wires (the instance is wiped with the map). */
	void clear() {
		this.wires.clear();
	}

	/** Blocks of the wires that still hang, in the world. */
	public Set<BlockPos> wires() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(this.wires.keySet()));
	}

	/** Whether a wire of this round hangs in this block. */
	public boolean isWire(BlockPos pos) {
		return this.wires.containsKey(pos);
	}

	/** Tripwires hung at the start of the round. */
	public int hung() {
		return this.hung;
	}

	/** Tripwires players walked into. */
	public int triggered() {
		return this.triggered;
	}

	/** Tripwires players cut. */
	public int disarmed() {
		return this.disarmed;
	}
}
