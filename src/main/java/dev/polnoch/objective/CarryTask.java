package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.player.PlayerRole;

/**
 * A heavy load carried together. Players grab it with a right click; when enough of them grabbed it
 * within {@value #GRAB_WINDOW_TICKS} ticks, it is lifted: the block disappears and the carriers walk slowly.
 * They only walk: the round sees them in {@link ObjectiveTracker#carrying} and their bodies take sprinting,
 * jumping and the moves away ({@code Body.setBurdened}).
 * If they move more than {@value #MAX_DISTANCE} blocks apart, or one of them drops out, the load falls
 * where they are. When every carrier is inside the target zone, the load is put down there and the task
 * is done. A player alone in the round can carry it alone, but much slower.
 */
final class CarryTask extends TaskRuntime {
	static final int GRAB_WINDOW_TICKS = 60;
	static final double MAX_DISTANCE = 4.5;
	private static final int EFFECT_REFRESH_TICKS = 10;

	private final Map<UUID, Integer> grabs = new LinkedHashMap<>();
	private final List<UUID> carriers = new ArrayList<>();
	private BlockState load = Blocks.BARREL.defaultBlockState();
	private Vec3 lastPosition = Vec3.ZERO;
	private int carriedTicks;

	CarryTask(TaskDefinition definition, RoundContext round, StageRuntime stage) {
		super(definition, round, stage);
	}

	@Override
	public int progress() {
		return isDone() ? 1 : 0;
	}

	@Override
	public int target() {
		return 1;
	}

	@Override
	public boolean ownsObject(String objectId) {
		return this.definition.object().map(objectId::equals).orElse(false);
	}

	@Override
	public boolean cooperative() {
		return true;
	}

	@Override
	public Component hint(ServerPlayer player, RoundObject object) {
		return Component.translatable("hud.polnoch.hint.lift", title());
	}

	@Override
	public int holdTicks(ServerPlayer player, RoundObject object) {
		return this.carriers.isEmpty() ? super.holdTicks(player, object) : 0;
	}

	/** Players carrying the load right now. */
	List<UUID> carriers() {
		return List.copyOf(this.carriers);
	}

	boolean carries(UUID player) {
		return this.carriers.contains(player);
	}

	@Override
	protected void onActivate() {
		this.round.object(objectId()).ifPresent(object -> {
			this.load = this.round.level().getBlockState(object.pos());
			this.lastPosition = Vec3.atBottomCenterOf(object.pos());
		});
	}

	@Override
	protected UseResult use(ServerPlayer player, RoundObject object) {
		if (!this.carriers.isEmpty()) {
			return UseResult.CONSUME;
		}

		int now = this.round.playTicks();
		this.grabs.entrySet().removeIf(entry -> now - entry.getValue() > GRAB_WINDOW_TICKS || !inPlay(entry.getKey()));
		this.grabs.put(player.getUUID(), now);
		int needed = playersNeeded();

		if (this.grabs.size() >= needed) {
			lift(object, List.copyOf(this.grabs.keySet()).subList(0, needed));
		} else {
			this.round.actionBar(player, Component.translatable("message.polnoch.trial.carry.need_more", this.grabs.size(), needed));

			for (ServerPlayer other : this.round.playersAble()) {
				if (other != player) {
					this.round.actionBar(other, Component.translatable("message.polnoch.trial.carry.help", player.getName()));
				}
			}
		}

		return UseResult.CONSUME;
	}

	private void lift(RoundObject object, List<UUID> lifting) {
		this.carriers.addAll(lifting);
		this.grabs.clear();
		this.carriedTicks = 0;
		this.lastPosition = Vec3.atBottomCenterOf(object.pos());
		this.round.level().setBlock(object.pos(), Blocks.AIR.defaultBlockState(), CollectTask.FLAGS);
		this.round.level().playSound(null, object.pos(), SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 1.0F, 0.6F);
		for (UUID carrier : this.carriers) {
			this.round.player(carrier).ifPresent(player -> this.round.message(player, Component.translatable("message.polnoch.trial.carry.lifted")));
		}
	}

	@Override
	protected void tick() {
		if (this.carriers.isEmpty()) {
			return;
		}

		List<ServerPlayer> players = new ArrayList<>();

		for (UUID carrier : this.carriers) {
			Optional<ServerPlayer> player = this.round.player(carrier).filter(p -> p.level() == this.round.level() && inPlay(carrier));
			player.ifPresent(players::add);
		}

		if (players.size() < this.carriers.size()) {
			drop("message.polnoch.trial.carry.dropped_gone");
			return;
		}

		Vec3 sum = Vec3.ZERO;

		for (ServerPlayer player : players) {
			sum = sum.add(player.position());
		}

		this.lastPosition = sum.scale(1.0 / players.size());

		for (int i = 0; i < players.size(); i++) {
			for (int j = i + 1; j < players.size(); j++) {
				if (players.get(i).position().distanceTo(players.get(j).position()) > MAX_DISTANCE) {
					drop("message.polnoch.trial.carry.dropped_apart");
					return;
				}
			}
		}

		if (this.carriedTicks++ % EFFECT_REFRESH_TICKS == 0) {
			int amplifier = players.size() > 1 ? 1 : 3;

			for (ServerPlayer player : players) {
				player.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, EFFECT_REFRESH_TICKS + 10, amplifier, false, false));
			}
		}

		AABB zone = this.round.zoneBox(this.definition.zone().orElseThrow());

		if (players.stream().allMatch(player -> zone.contains(player.position()))) {
			putDown(zone);
			complete(players.getFirst());
		}
	}

	@Override
	protected void onComplete() {
		if (!this.carriers.isEmpty()) {
			putDown(this.round.zoneBox(this.definition.zone().orElseThrow()));
		} else {
			// Forced completion: the load moves into the zone as if it had been carried.
			Optional<RoundObject> object = this.round.object(objectId());
			AABB zone = this.round.zoneBox(this.definition.zone().orElseThrow());

			if (object.isPresent() && !zone.contains(Vec3.atCenterOf(object.get().pos()))) {
				this.round.level().setBlock(object.get().pos(), Blocks.AIR.defaultBlockState(), CollectTask.FLAGS);
				putDown(zone);
			}
		}
	}

	@Override
	protected void playerGone(UUID player) {
		this.grabs.remove(player);

		if (this.carriers.contains(player)) {
			drop("message.polnoch.trial.carry.dropped_gone");
		}
	}

	private void drop(String messageKey) {
		BlockPos spot = findSpot(this.round.level(), this.lastPosition);
		place(spot);

		for (UUID carrier : this.carriers) {
			this.round.player(carrier).ifPresent(player -> {
				this.round.message(player, Component.translatable(messageKey));
				player.removeEffect(MobEffects.SLOWNESS);
			});
		}

		this.carriers.clear();
	}

	private void putDown(AABB zone) {
		Vec3 center = new Vec3(zone.getCenter().x, zone.minY, zone.getCenter().z);
		place(findSpot(this.round.level(), center));

		for (UUID carrier : this.carriers) {
			this.round.player(carrier).ifPresent(player -> player.removeEffect(MobEffects.SLOWNESS));
		}

		this.carriers.clear();
	}

	private void place(BlockPos spot) {
		this.round.level().setBlock(spot, this.load, CollectTask.FLAGS);
		this.round.level().playSound(null, spot, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 1.0F, 0.6F);
		this.round.moveObject(objectId(), spot);
	}

	private String objectId() {
		return this.definition.object().orElseThrow();
	}

	/** On their feet and online: an unconscious carrier drops the load. */
	private boolean inPlay(UUID player) {
		return this.round.role(player).map(PlayerRole::able).orElse(false) && this.round.player(player).isPresent();
	}

	/** Nearest air block with a solid floor and no player in it, around {@code near}. */
	static BlockPos findSpot(ServerLevel level, Vec3 near) {
		BlockPos base = BlockPos.containing(near.x, near.y + 0.5, near.z);
		int[] heights = {0, 1, -1, 2, -2};

		for (int radius = 0; radius <= 3; radius++) {
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
						continue;
					}

					for (int dy : heights) {
						BlockPos pos = base.offset(dx, dy, dz);

						if (level.getBlockState(pos).isAir()
								&& !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty()
								&& level.getEntitiesOfClass(Player.class, new AABB(pos)).isEmpty()) {
							return pos;
						}
					}
				}
			}
		}

		return base;
	}
}
