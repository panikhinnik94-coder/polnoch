package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Small graph helpers for stage and task dependencies. */
public final class Graphs {
	private Graphs() {
	}

	/**
	 * Finds a dependency loop. {@code graph} maps a node to the nodes it requires; unknown nodes are ignored.
	 *
	 * @return the loop as a path that starts and ends with the same node, or empty
	 */
	public static Optional<List<String>> findCycle(Map<String, List<String>> graph) {
		Map<String, Integer> state = new HashMap<>(); // 1 = on the current path, 2 = done
		List<String> path = new ArrayList<>();

		for (String start : graph.keySet()) {
			Optional<List<String>> cycle = visit(start, graph, state, path);

			if (cycle.isPresent()) {
				return cycle;
			}
		}

		return Optional.empty();
	}

	private static Optional<List<String>> visit(String node, Map<String, List<String>> graph, Map<String, Integer> state, List<String> path) {
		Integer current = state.get(node);

		if (current != null && current == 2) {
			return Optional.empty();
		}

		if (current != null && current == 1) {
			List<String> cycle = new ArrayList<>(path.subList(path.indexOf(node), path.size()));
			cycle.add(node);
			return Optional.of(cycle);
		}

		state.put(node, 1);
		path.add(node);

		for (String next : graph.getOrDefault(node, List.of())) {
			if (graph.containsKey(next)) {
				Optional<List<String>> cycle = visit(next, graph, state, path);

				if (cycle.isPresent()) {
					return cycle;
				}
			}
		}

		path.removeLast();
		state.put(node, 2);
		return Optional.empty();
	}
}
