package dev.polnoch.trial;

import java.util.UUID;

import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;

/** A player of a round: role, connection and what they did. */
public final class Participant {
	private final UUID id;
	private String name;
	private PlayerRole role;
	private boolean connected = true;
	private boolean inside;
	private boolean left;
	private int tasks;
	private TrialHudPayload lastHud;

	Participant(UUID id, String name, PlayerRole role) {
		this.id = id;
		this.name = name;
		this.role = role;
	}

	public UUID id() {
		return this.id;
	}

	public String name() {
		return this.name;
	}

	void setName(String name) {
		this.name = name;
	}

	public PlayerRole role() {
		return this.role;
	}

	void setRole(PlayerRole role) {
		this.role = role;
	}

	/** Whether the player is online. */
	public boolean connected() {
		return this.connected;
	}

	void setConnected(boolean connected) {
		this.connected = connected;
	}

	/** Whether the player was moved into the instance (and has a return point). */
	public boolean inside() {
		return this.inside;
	}

	void setInside(boolean inside) {
		this.inside = inside;
	}

	/** Left the round with {@code /polnoch trial leave}: already back home, never moved in again. */
	public boolean left() {
		return this.left;
	}

	void setLeft(boolean left) {
		this.left = left;
	}

	/** Still in play and online. */
	public boolean activeAndConnected() {
		return this.role.inPlay() && this.connected && !this.left;
	}

	public int tasks() {
		return this.tasks;
	}

	void creditTask() {
		this.tasks++;
	}

	TrialHudPayload lastHud() {
		return this.lastHud;
	}

	void setLastHud(TrialHudPayload hud) {
		this.lastHud = hud;
	}
}
