package dev.polnoch.data;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * One kind of data-driven content (enemies, trials, modules, balance...).
 *
 * <p>Files live in {@code data/<namespace>/polnoch/<name>/<path>.json} of the mod or of any data pack;
 * the file {@code data/polnoch/polnoch/balance/default.json} becomes the entry {@code polnoch:default}
 * of the {@code balance} type. Loading happens in {@link ContentManager} on every data reload.
 *
 * @param <T> the decoded value
 */
public final class ContentType<T> {
	private final String name;
	private final Codec<T> codec;
	private final Validator<T> validator;
	private volatile Map<Identifier, T> entries = Map.of();

	public ContentType(String name, Codec<T> codec, Validator<T> validator) {
		this.name = name;
		this.codec = codec;
		this.validator = validator;
	}

	public String name() {
		return this.name;
	}

	public Codec<T> codec() {
		return this.codec;
	}

	/** Directory inside {@code data/<namespace>/}. */
	public String directory() {
		return Polnoch.MOD_ID + "/" + this.name;
	}

	FileToIdConverter lister() {
		return FileToIdConverter.json(this.directory());
	}

	/** All valid entries of the last reload, sorted by id. */
	public Map<Identifier, T> entries() {
		return this.entries;
	}

	public Optional<T> get(Identifier id) {
		return Optional.ofNullable(this.entries.get(id));
	}

	void replace(Map<Identifier, T> newEntries) {
		this.entries = Collections.unmodifiableMap(new TreeMap<>(newEntries));
	}

	/** Decodes and validates one JSON document. Never throws. */
	public Decoded<T> decode(JsonElement json) {
		DataResult<T> result = this.codec.parse(JsonOps.INSTANCE, json);
		Optional<T> value = result.result();

		if (value.isEmpty()) {
			String message = result.error().map(DataResult.Error::message).orElse("unknown error");
			return Decoded.failed(List.of(PolnochCodecs.humanize(message)));
		}

		List<String> problems = this.validator.validate(value.get());
		return problems.isEmpty() ? Decoded.ok(value.get()) : Decoded.failed(problems);
	}

	@Override
	public String toString() {
		return "ContentType[" + this.name + "]";
	}

	/** Checks rules a codec cannot express: ranges, relations between fields. */
	@FunctionalInterface
	public interface Validator<T> {
		/** Returns problems as "field.path: what is wrong" messages; empty when the value is valid. */
		List<String> validate(T value);
	}

	/**
	 * Outcome of decoding one document.
	 *
	 * @param value    the value when there are no problems
	 * @param problems human-readable problems, each naming the field it is about
	 */
	public record Decoded<T>(Optional<T> value, List<String> problems) {
		static <T> Decoded<T> ok(T value) {
			return new Decoded<>(Optional.of(value), List.of());
		}

		static <T> Decoded<T> failed(List<String> problems) {
			return new Decoded<>(Optional.empty(), List.copyOf(problems));
		}
	}
}
