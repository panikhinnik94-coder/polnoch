package dev.polnoch.data;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;

/**
 * Codec helpers that turn DataFixerUpper errors into messages a person can act on:
 * every error names the field it belongs to, missing and unknown fields are spelled out,
 * and typos get a "did you mean" hint.
 */
public final class PolnochCodecs {
	private PolnochCodecs() {
	}

	/** A required field whose decoding errors are prefixed with the field name. */
	public static <A> MapCodec<A> field(String name, Codec<A> codec) {
		return named(name, codec).fieldOf(name);
	}

	/** Prefixes every decoding error of {@code codec} with {@code name}. */
	public static <A> Codec<A> named(String name, Codec<A> codec) {
		return new Codec<>() {
			@Override
			public <T> DataResult<Pair<A, T>> decode(DynamicOps<T> ops, T input) {
				return codec.decode(ops, input).mapError(message -> name + ": " + message);
			}

			@Override
			public <T> DataResult<T> encode(A input, DynamicOps<T> ops, T prefix) {
				return codec.encode(input, ops, prefix);
			}

			@Override
			public String toString() {
				return name + "=" + codec;
			}
		};
	}

	/** An object codec that rejects fields it does not know, so typos never pass silently. */
	public static <A> Codec<A> strict(MapCodec<A> mapCodec) {
		Codec<A> plain = mapCodec.codec();

		return new Codec<>() {
			@Override
			public <T> DataResult<Pair<A, T>> decode(DynamicOps<T> ops, T input) {
				Optional<MapLike<T>> map = ops.getMap(input).result();

				if (map.isEmpty()) {
					return DataResult.error(() -> "expected a JSON object { ... }, got " + input);
				}

				Set<String> known = new TreeSet<>();
				mapCodec.keys(ops).forEach(key -> ops.getStringValue(key).result().ifPresent(known::add));

				List<String> problems = new ArrayList<>();
				map.get().entries().forEach(entry -> ops.getStringValue(entry.getFirst()).result().ifPresent(key -> {
					if (!known.contains(key)) {
						problems.add(unknownField(key, known));
					}
				}));

				DataResult<A> decoded = mapCodec.decode(ops, map.get());
				decoded.error().ifPresent(error -> problems.add(humanize(error.message())));

				if (!problems.isEmpty()) {
					String message = String.join("; ", problems);
					return DataResult.error(() -> message);
				}

				return DataResult.success(Pair.of(decoded.getOrThrow(), input));
			}

			@Override
			public <T> DataResult<T> encode(A input, DynamicOps<T> ops, T prefix) {
				return plain.encode(input, ops, prefix);
			}

			@Override
			public String toString() {
				return "strict " + mapCodec;
			}
		};
	}

	/** Rewrites DataFixerUpper's "No key x in MapLike[...]" (with the whole object dumped) as "missing field 'x'". */
	public static String humanize(String message) {
		final String noKey = "No key ";
		final String inMap = " in MapLike[";
		StringBuilder out = new StringBuilder();
		int index = 0;

		while (index < message.length()) {
			int start = message.indexOf(noKey, index);
			int mapStart = start < 0 ? -1 : message.indexOf(inMap, start);

			if (start < 0 || mapStart < 0) {
				out.append(message, index, message.length());
				break;
			}

			out.append(message, index, start)
					.append("missing field '")
					.append(message, start + noKey.length(), mapStart)
					.append('\'');

			int position = mapStart + inMap.length();
			int depth = 1;

			while (position < message.length() && depth > 0) {
				char c = message.charAt(position++);

				if (c == '[') {
					depth++;
				} else if (c == ']') {
					depth--;
				}
			}

			index = position;
		}

		return out.toString();
	}

	static String unknownField(String key, Set<String> known) {
		String best = null;
		int bestDistance = Integer.MAX_VALUE;

		for (String candidate : known) {
			int distance = levenshtein(key, candidate);

			if (distance < bestDistance) {
				best = candidate;
				bestDistance = distance;
			}
		}

		if (best != null && bestDistance <= Math.max(2, key.length() / 3)) {
			return "unknown field '" + key + "' (did you mean '" + best + "'?)";
		}

		return "unknown field '" + key + "' (allowed: " + String.join(", ", known) + ")";
	}

	static int levenshtein(String a, String b) {
		int[] previous = new int[b.length() + 1];
		int[] current = new int[b.length() + 1];

		for (int j = 0; j <= b.length(); j++) {
			previous[j] = j;
		}

		for (int i = 1; i <= a.length(); i++) {
			current[0] = i;

			for (int j = 1; j <= b.length(); j++) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
			}

			int[] swap = previous;
			previous = current;
			current = swap;
		}

		return previous[b.length()];
	}
}
