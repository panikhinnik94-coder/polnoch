package dev.polnoch.trial;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * States of a round, in order: ожидание → брифинг → загрузка → игра → финал → итоги → возврат.
 *
 * <ul>
 *     <li>{@link #WAITING}: the group gathers; others can join. Ends after the trial's waiting time.</li>
 *     <li>{@link #BRIEFING}: the trial is announced; a free instance is taken and the map starts to be placed.</li>
 *     <li>{@link #LOADING}: the map is being placed; when it is ready, the players are moved in.</li>
 *     <li>{@link #PLAYING}: the objectives run until they are done, everyone is out or time is up.</li>
 *     <li>{@link #FINALE}: the outcome is shown.</li>
 *     <li>{@link #RESULTS}: the results are counted and shown.</li>
 *     <li>{@link #RETURNING}: everyone goes back with their own things; the instance is freed.</li>
 *     <li>{@link #CLOSED}: the round is over and forgotten.</li>
 * </ul>
 */
public enum RoundState {
	WAITING,
	BRIEFING,
	LOADING,
	PLAYING,
	FINALE,
	RESULTS,
	RETURNING,
	CLOSED;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "trial.polnoch.state." + id();
	}

	/** Whether players are inside the instance in this state. */
	public boolean playersInside() {
		return this == PLAYING || this == FINALE || this == RESULTS;
	}

	/** Whether new players can still join as participants. */
	public boolean acceptsPlayers() {
		return this == WAITING;
	}

	public static Optional<RoundState> byId(String id) {
		return Arrays.stream(values()).filter(state -> state.id().equals(id)).findFirst();
	}

	public static List<String> ids() {
		return Arrays.stream(values()).map(RoundState::id).toList();
	}
}
