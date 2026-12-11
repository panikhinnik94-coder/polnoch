package dev.polnoch.ping;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.net.PingPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.sound.Sfx;
import dev.polnoch.trial.Round;

/**
 * Team marks of a round («метки»): a player looks at something and presses the mark key; the whole team sees a
 * marker there for {@code pings.lifetime_seconds}. The server decides the kind by what was marked: a creature that
 * is not a player is an enemy (the mark follows it), an item or an object of the round is an item, anything else is
 * a point. One mark per player: a new one replaces the old.
 */
public final class Pings {
	/** Shortest time between two marks of one player. */
	public static final int COOLDOWN_TICKS = 10;
	private static final double SLACK = 2.0;

	private final Round round;
	private final Map<UUID, Ping> active = new LinkedHashMap<>();
	private final Map<UUID, Integer> lastPing = new LinkedHashMap<>();
	private final Map<UUID, Integer> ids = new LinkedHashMap<>();

	public Pings(Round round) {
		this.round = round;
	}

	/**
	 * A mark.
	 *
	 * @param id        number of the mark (one per player)
	 * @param kind      point, enemy or item
	 * @param pos       where it is
	 * @param entity    id of the entity it follows, or -1
	 * @param owner     the player who put it
	 * @param ownerName their name
	 * @param expires   play tick of the round when it goes away
	 */
	public record Ping(int id, PingKind kind, Vec3 pos, int entity, UUID owner, String ownerName, int expires) {
	}

	/** Marks shown now, oldest first. */
	public List<Ping> active() {
		return List.copyOf(this.active.values());
	}

	/**
	 * A player asks for a mark at {@code pos} (on the entity {@code entityId}, or -1 for a block).
	 *
	 * @return the mark, or empty when it is refused (not in play and at no camera, too far, too often)
	 */
	public Optional<Ping> request(ServerPlayer player, Vec3 pos, int entityId) {
		// Stage 7: a player who dropped out and watches a camera marks for the team too, from the camera.
		boolean operator = this.round.cameras().operating(player.getUUID());

		if (!this.round.participant(player.getUUID()).map(participant -> (participant.role().inPlay() || operator) && participant.inside()).orElse(false)
				|| player.level() != this.round.level()) {
			return Optional.empty();
		}

		int now = this.round.playTicks();
		Integer last = this.lastPing.get(player.getUUID());

		if (last != null && now - last < COOLDOWN_TICKS) {
			return Optional.empty();
		}

		double range = this.round.balance().pings().range();

		if (this.round.cameras().viewpoint(player.getUUID()).orElse(player.getEyePosition()).distanceTo(pos) > range + SLACK) {
			return Optional.empty();
		}

		ServerLevel level = this.round.level();
		Entity entity = entityId >= 0 ? level.getEntity(entityId) : null;
		PingKind kind;
		Vec3 at = pos;
		int follows = -1;

		if (entity != null && entity.isAlive() && entity != player && entity.position().distanceTo(pos) < 4.0) {
			if (entity instanceof ItemEntity) {
				kind = PingKind.ITEM;
				at = entity.position();
			} else if (entity instanceof LivingEntity && !(entity instanceof Player)) {
				kind = PingKind.ENEMY;
				follows = entity.getId();
				at = entity.position();
			} else {
				kind = PingKind.POINT;
				at = entity.position();
			}
		} else {
			kind = objectNear(pos, player) ? PingKind.ITEM : PingKind.POINT;
		}

		this.lastPing.put(player.getUUID(), now);
		int id = this.ids.computeIfAbsent(player.getUUID(), uuid -> this.ids.size() + 1);
		int ticks = (int) Math.round(this.round.balance().pings().lifetimeSeconds() * 20);
		Ping ping = new Ping(id, kind, at, follows, player.getUUID(), player.getName().getString(), now + ticks);
		this.active.put(player.getUUID(), ping);
		send(ping, ticks);
		level.sendParticles(ParticleTypes.GLOW, at.x, at.y + 0.3, at.z, 8, 0.15, 0.25, 0.15, 0.0);
		// One sound, three heights: a place, an enemy (low), a thing (high).
		float pitch = switch (kind) {
			case POINT -> 1.0F;
			case ENEMY -> 0.75F;
			case ITEM -> 1.33F;
		};
		this.round.playSoundToAll(Sfx.UI_PING, 1.0F, pitch);
		this.round.actionBar(player, Component.translatable("message.polnoch.ping.sent", Component.translatable(kind.langKey())));
		return Optional.of(ping);
	}

	/** Marks go away when their time is up or their player stops playing. */
	public void tick() {
		int now = this.round.playTicks();

		for (Ping ping : List.copyOf(this.active.values())) {
			boolean ownerGone = this.round.role(ping.owner()).map(role -> !role.inPlay()).orElse(true) && !this.round.cameras().operating(ping.owner());

			if (now >= ping.expires() || ownerGone) {
				this.active.remove(ping.owner());
				send(ping, 0);
			}
		}
	}

	/** Shows the current marks to a player who just came in. */
	public void sendAll(ServerPlayer player) {
		int now = this.round.playTicks();

		for (Ping ping : this.active.values()) {
			PolnochNetwork.send(player, payload(ping, Math.max(1, ping.expires() - now)));
		}
	}

	/** Removes every mark from a player's screen (they go home). */
	public void clearFor(ServerPlayer player) {
		for (Ping ping : this.active.values()) {
			PolnochNetwork.send(player, payload(ping, 0));
		}
	}

	private void send(Ping ping, int ticks) {
		PingPayload payload = payload(ping, ticks);

		for (ServerPlayer player : this.round.connectedPlayers()) {
			PolnochNetwork.send(player, payload);
		}
	}

	private static PingPayload payload(Ping ping, int ticks) {
		return new PingPayload(ping.id(), ping.kind(), ping.pos(), ping.entity(), ping.ownerName(), ticks);
	}

	/** An object of the round (an item at its slot, the fuse box, the crate…) right where the player looked. */
	private boolean objectNear(Vec3 pos, ServerPlayer player) {
		Vec3 towards = pos.subtract(player.getEyePosition()).normalize().scale(0.05);
		List<BlockPos> candidates = new ArrayList<>(List.of(BlockPos.containing(pos), BlockPos.containing(pos.add(towards)),
				BlockPos.containing(pos.subtract(towards))));
		return candidates.stream().anyMatch(block -> this.round.objectAt(block).isPresent());
	}
}
