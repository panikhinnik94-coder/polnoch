package dev.polnoch.data;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Summary of the last content reload.
 *
 * @param counts   number of valid entries per content type, in registration order
 * @param problems files that were skipped
 */
public record ContentReport(Map<String, Integer> counts, List<ContentProblem> problems) {
	public static final ContentReport EMPTY = new ContentReport(Map.of(), List.of());

	public int totalEntries() {
		return this.counts.values().stream().mapToInt(Integer::intValue).sum();
	}

	public String summary() {
		return this.counts.entrySet().stream()
				.map(entry -> entry.getKey() + "=" + entry.getValue())
				.collect(Collectors.joining(", "));
	}
}
