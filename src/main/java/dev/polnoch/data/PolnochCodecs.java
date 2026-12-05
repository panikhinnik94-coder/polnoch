package dev.polnoch.data;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Codec helpers that turn DataFixerUpper errors into messages a person can act on:
 * every error names the field it belongs to, missing and unknown fields are spelled out,
 * and typos get a "did you mean" hint.
 */
public final class PolnochCodecs {
	/**
	 * A block state written as in commands: {@code "minecraft:waxed_copper_bulb[lit=true]"}. Properties left out keep
	 * their default values. Vanilla's codec of 26.3 takes only a bare block id as a string, which cannot say
	 * "a lit bulb", and its object form is wordier than what map builders already type in {@code /setblock}.
	 */
	public static final Codec<BlockState> BLOCK_STATE = Codec.STRING.comapFlatMap(PolnochCodecs::parseBlockState, BlockStateParser::serialize);

	private PolnochCodecs() {
	}

	private static DataResult<BlockState> parseBlockState(String text) {
		try {
			return DataResult.success(BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, text, false).blockState());
		} catch (CommandSyntaxException e) {
			return DataResult.error(() -> "invalid block state '" + text + "': " + e.getRawMessage().getString());
		}
	}

	/** A required field whose decoding errors are prefixed with the field name. */
	public static <A> MapCodec<A> field(String name, Codec<A> codec) {
		return named(name, codec).fieldOf(name);
	}

	/** An optional field: {@code defaultValue} when absent; a present but invalid value is an error naming the field. */
	public static <A> MapCodec<A> optional(String name, Codec<A> codec, A defaultValue) {
		return named(name, codec).optionalFieldOf(name, defaultValue);
	}

	/** An optional field without a default. */
	public static <A> MapCodec<Optional<A>> optional(String name, Codec<A> codec) {
		return named(name, codec).optionalFieldOf(name);
	}

	/**
	 * An enum written as its id ({@code "collect"}). An unknown value lists the allowed ones and suggests the
	 * closest: {@code unknown value 'colect' (did you mean 'collect'?)}.
	 */
	public static <E extends Enum<E>> Codec<E> enumCodec(Class<E> type, Function<E, String> id) {
		Map<String, E> byId = new LinkedHashMap<>();

		for (E value : type.getEnumConstants()) {
			byId.put(id.apply(value), value);
		}

		return Codec.STRING.comapFlatMap(text -> {
			E value = byId.get(text);
			return value != null ? DataResult.success(value) : DataResult.error(() -> unknownValue(text, byId.keySet()));
		}, id);
	}

	/** "unknown value 'x' (did you mean 'y'?)" or "unknown value 'x' (allowed: a, b, c)". */
	public static String unknownValue(String value, Collection<String> allowed) {
		String best = closest(value, allowed);

		if (best != null) {
			return "unknown value '" + value + "' (did you mean '" + best + "'?)";
		}

		return "unknown value '" + value + "' (allowed: " + String.join(", ", allowed) + ")";
	}

	/** The allowed value closest to {@code value}, if it is close enough to be a typo. */
	public static String closest(String value, Collection<String> allowed) {
		String best = null;
		int bestDistance = Integer.MAX_VALUE;

		for (String candidate : allowed) {
			int distance = levenshtein(value, candidate);

			if (distance < bestDistance) {
				best = candidate;
				bestDistance = distance;
			}
		}

		return best != null && bestDistance <= Math.max(2, value.length() / 3) ? best : null;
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
		String best = closest(key, known);

		if (best != null) {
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
