package dev.polnoch.objective;

/** What the round does with a player's right click on a block. */
public enum UseResult {
	/** Not an objective object: the game handles the click as usual. */
	IGNORED,
	/** Handled, and the game still runs the block's own action (a lever flips, a button presses). */
	PASS,
	/** Handled; the block's own action is cancelled (a barrel does not open). */
	CONSUME
}
