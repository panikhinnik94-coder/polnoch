package dev.polnoch.trial;

import java.util.UUID;

import dev.polnoch.body.Body;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.Concealment;

/** A player of a round: role, connection, body and what they did. */
public final class Participant {
	private final UUID id;
	private final Body body;
	private final Concealment concealment;
	private String name;
	private PlayerRole role;
	private boolean connected = true;
	private boolean inside;
	private boolean left;
	private int tasks;
	private int revives;
	private boolean freeCamera;
	private UUID watching;
	private TrialHudPayload lastHud;

	Participant(UUID id, String name, PlayerRole role, Body body, Concealment concealment) {
		this.id = id;
		this.name = name;
		this.role = role;
		this.body = body;
		this.concealment = concealment;
	}

	/** The player's stealth in this round: visibility, footsteps, hiding, breath. */
	public Concealment concealment() {
		return this.concealment;
	}

	/** The player's body in this round: health stage, stamina, moves. */
	public Body body() {
		return this.body;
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

	/** Teammates this player helped up. */
	public int revives() {
		return this.revives;
	}

	void creditRevive() {
		this.revives++;
	}

	/** A watching player left the teammate's camera on purpose: do not put them back into it. */
	boolean freeCamera() {
		return this.freeCamera;
	}

	void setFreeCamera(boolean value) {
		this.freeCamera = value;
	}

	/** The teammate whose camera the round last gave this watching player. */
	UUID watching() {
		return this.watching;
	}

	void setWatching(UUID player) {
		this.watching = player;
	}

	TrialHudPayload lastHud() {
		return this.lastHud;
	}

	void setLastHud(TrialHudPayload hud) {
		this.lastHud = hud;
	}
}
