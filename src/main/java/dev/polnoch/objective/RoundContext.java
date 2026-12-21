package dev.polnoch.objective;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * What objectives, triggers and the director may ask of the round they run in. Implemented by
 * {@code dev.polnoch.trial.Round}; keeping it narrow keeps the task logic testable and the round in charge.
 */
public interface RoundContext {
	int id();

	/** Seed of the round: all of its randomness comes from it. */
	long seed();

	/** Ticks since the round started playing. */
	int playTicks();

	/** The instance level. */
	ServerLevel level();

	MapTemplate map();

	/** World position of a map-relative position. */
	BlockPos toWorld(BlockPos relative);

	/** World box of a map zone. */
	AABB zoneBox(String zone);

	Optional<RoundObject> object(String id);

	/** The object at a world position, if any. */
	Optional<RoundObject> objectAt(BlockPos pos);

	/** Adds an object that exists only in this round (an item that appeared at a slot). */
	RoundObject addObject(String id, BlockPos pos, Optional<String> label);

	void removeObject(String id);

	/** Moves an object (a carried load put down elsewhere). */
	RoundObject moveObject(String id, BlockPos pos);

	/** The balance numbers the round uses. */
	BalanceDefinition balance();

	/** Players still in play who are connected and inside the instance (unconscious ones included). */
	List<ServerPlayer> playersInPlay();

	/** Players in play who are on their feet: they can carry, hold a zone, use objects. */
	List<ServerPlayer> playersAble();

	/** A noise in the round (doors, landing): logged and posted as a {@code noise} event. */
	void noise(Vec3 pos, NoiseKind kind, Optional<UUID> source);

	/**
	 * Stage 16: hurts a player by a share of their full health — the heat of the foundry, a splash of metal (the round
	 * lets the body follow through the damage at once).
	 */
	default void hurt(ServerPlayer player, double percent) {
		player.hurtServer(player.level(), player.damageSources().generic(), player.getMaxHealth() * (float) percent / 100.0F);
	}

	/** Connected players in play inside a zone. */
	List<ServerPlayer> playersInPlayIn(String zone);

	Optional<ServerPlayer> player(UUID id);

	Optional<PlayerRole> role(UUID player);

	void setRole(ServerPlayer player, PlayerRole role);

	/** Counts a finished task for the player's results. */
	void creditTask(UUID player);

	void post(TrialEvent event);

	/** Chat message to every connected player of the round. */
	void broadcast(Component message);

	/** Action bar message to one player. */
	void actionBar(ServerPlayer player, Component message);

	/** A message to one player: over their kit, where what they read comes (v0.6.2; it went to the chat before). */
	void message(ServerPlayer player, Component message);

	boolean isTaskDone(String task);

	boolean isStageDone(String stage);

	/**
	 * v0.6.1: the lift whose cabin (or the zone it goes to) is {@code zone}, as a task moves it by hand (the winch of
	 * «Корпус «Белый»»). Empty when no lift of the trial has the zone.
	 */
	default Optional<HandLift> handLift(String zone) {
		return Optional.empty();
	}

	/** Stage 17: the mobile stacks of the round, where the task «Дела» puts its files; empty on a map without them. */
	default Optional<Shelving> shelving() {
		return Optional.empty();
	}
}
