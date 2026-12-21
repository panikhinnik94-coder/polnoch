package dev.polnoch.enemy;

/**
 * A one-off move of an enemy that every client plays over whatever the body is doing (stage 8): the swing of a blow
 * or a grab, the alarm shout, the throw of a grabbed player, pulling someone out of a hiding spot, «Громила» smashing a
 * locker, «Шептун» snatching something. The server says when ({@link EnemyEntity#gesture}); the clip of the body's
 * animations is named after it. Timed so the moment it lands ({@code strike} of the clip) comes with the event:
 *
 * <ul>
 * <li>{@link #ATTACK} starts with the windup and carries its length: the client stretches the swing so it lands when
 *     the hit does;</li>
 * <li>{@link #THROW} and {@link #SMASH} the server sends ahead of the event, by the {@code strike} of the clip;</li>
 * <li>{@link #STEAL} comes with the theft: the client starts it just before its {@code strike};</li>
 * <li>{@link #SCREAM} and {@link #PULL} start with the event, so do the Librarian's (stage 17) — {@link #HUSH}, a finger to
 *     her lips, and {@link #SCATTER}, whose {@code strike} the server waits for before the book lies on the floor.</li>
 * </ul>
 */
public enum EnemyGesture {
	ATTACK("attack"),
	SCREAM("scream"),
	THROW("throw"),
	PULL("pull"),
	SMASH("smash"),
	STEAL("steal"),
	HUSH("hush"),
	SCATTER("scatter");

	private final String clip;

	EnemyGesture(String clip) {
		this.clip = clip;
	}

	/** The animation it plays. */
	public String clip() {
		return this.clip;
	}

	public static EnemyGesture byOrdinal(int ordinal) {
		EnemyGesture[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
