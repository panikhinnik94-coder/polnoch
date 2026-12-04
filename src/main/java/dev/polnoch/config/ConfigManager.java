package dev.polnoch.config;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;

import net.minecraft.util.StrictJsonParser;

import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;

/**
 * Reads and writes {@code config/polnoch.json}.
 *
 * <ul>
 *     <li>A missing file is created with all options at their defaults.</li>
 *     <li>A broken file (bad JSON, wrong types) is left untouched: the error is logged with the
 *     reason and the defaults are used, so a typo never stops the game from starting.</li>
 *     <li>Unknown options are logged as warnings and kept; missing options are filled in and the file is
 *     written back, so it always lists every option.</li>
 * </ul>
 */
public final class ConfigManager {
	public static final String FILE_NAME = "polnoch.json";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private static volatile PolnochConfig current = PolnochConfig.DEFAULTS;

	private ConfigManager() {
	}

	/**
	 * Result of reading a config file.
	 *
	 * @param config       the config to use (defaults when there are errors)
	 * @param errors       problems that made the file unusable
	 * @param warnings     problems that were tolerated
	 * @param needsRewrite whether the file should be written back (missing options, old schema)
	 * @param unknown      options this version does not know; kept when the file is rewritten
	 */
	public record LoadResult(PolnochConfig config, List<String> errors, List<String> warnings, boolean needsRewrite, JsonObject unknown) {
		static LoadResult failed(String error) {
			return new LoadResult(PolnochConfig.DEFAULTS, List.of(error), List.of(), false, new JsonObject());
		}
	}

	public static PolnochConfig get() {
		return current;
	}

	public static Path path() {
		return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
	}

	/** Loads the config file (creating it when missing) and makes it current. Never throws. */
	public static LoadResult load() {
		Path file = path();
		LoadResult result;

		if (Files.notExists(file)) {
			result = new LoadResult(PolnochConfig.DEFAULTS, List.of(), List.of(), true, new JsonObject());
		} else {
			try {
				result = parse(Files.readString(file, StandardCharsets.UTF_8));
			} catch (IOException e) {
				result = LoadResult.failed("cannot read the file: " + e);
			}
		}

		for (String error : result.errors()) {
			Polnoch.LOGGER.error("Config {}: {}. Using default values; fix the file and run /polnoch reload.", file, error);
		}

		for (String warning : result.warnings()) {
			Polnoch.LOGGER.warn("Config {}: {}", file, warning);
		}

		if (result.errors().isEmpty() && result.needsRewrite()) {
			write(file, result.config(), result.unknown());
		}

		current = result.config();
		return result;
	}

	/** Parses config text without touching the disk; used by {@link #load()} and by tests. */
	public static LoadResult parse(String text) {
		JsonElement json;

		try (Reader reader = new StringReader(text)) {
			json = StrictJsonParser.parse(reader);
		} catch (IOException | RuntimeException e) {
			return LoadResult.failed("invalid JSON: " + e.getMessage());
		}

		if (json == null || !json.isJsonObject()) {
			return LoadResult.failed("the file must contain a JSON object { ... }");
		}

		JsonObject user = json.getAsJsonObject();
		Set<String> known = knownKeys();
		JsonObject merged = encode(PolnochConfig.DEFAULTS);
		JsonObject unknown = new JsonObject();
		List<String> warnings = new ArrayList<>();
		boolean missing = false;

		for (String key : known) {
			if (!user.has(key)) {
				missing = true;
			}
		}

		for (Map.Entry<String, JsonElement> entry : user.entrySet()) {
			if (known.contains(entry.getKey())) {
				merged.add(entry.getKey(), entry.getValue());
			} else {
				unknown.add(entry.getKey(), entry.getValue());
				warnings.add("option '" + entry.getKey() + "' is unknown and ignored (known options: " + String.join(", ", known) + ")");
			}
		}

		DataResult<PolnochConfig> decoded = PolnochConfig.CODEC.parse(JsonOps.INSTANCE, merged);
		Optional<PolnochConfig> config = decoded.result();

		if (config.isEmpty()) {
			String message = decoded.error().map(DataResult.Error::message).orElse("unknown error");
			return new LoadResult(PolnochConfig.DEFAULTS, List.of(message), List.copyOf(warnings), false, unknown);
		}

		PolnochConfig value = config.get();
		boolean needsRewrite = missing;

		if (value.schemaVersion() > PolnochConfig.CURRENT_SCHEMA) {
			warnings.add("schema_version " + value.schemaVersion() + " is newer than this mod understands ("
					+ PolnochConfig.CURRENT_SCHEMA + "); the file is not rewritten");
			needsRewrite = false;
		} else if (value.schemaVersion() < PolnochConfig.CURRENT_SCHEMA) {
			value = migrate(value);
			needsRewrite = true;
		}

		return new LoadResult(value, List.of(), List.copyOf(warnings), needsRewrite, unknown);
	}

	/** Upgrades an older config to {@link PolnochConfig#CURRENT_SCHEMA}. No older schemas exist yet. */
	private static PolnochConfig migrate(PolnochConfig old) {
		return new PolnochConfig(PolnochConfig.CURRENT_SCHEMA, old.debugOnStart());
	}

	private static Set<String> knownKeys() {
		Set<String> keys = new TreeSet<>();
		PolnochConfig.MAP_CODEC.keys(JsonOps.INSTANCE).forEach(key -> keys.add(key.getAsString()));
		return keys;
	}

	private static JsonObject encode(PolnochConfig config) {
		return PolnochConfig.CODEC.encodeStart(JsonOps.INSTANCE, config).getOrThrow().getAsJsonObject();
	}

	private static void write(Path file, PolnochConfig config, JsonObject unknown) {
		JsonObject json = encode(config);

		for (Map.Entry<String, JsonElement> entry : unknown.entrySet()) {
			json.add(entry.getKey(), entry.getValue());
		}

		try {
			Files.createDirectories(file.getParent());
			Path temp = file.resolveSibling(FILE_NAME + ".tmp");
			Files.writeString(temp, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
			Polnoch.LOGGER.info("Wrote config {}", file);
		} catch (IOException e) {
			Polnoch.LOGGER.warn("Could not write config {}: {}", file, e.toString());
		}
	}
}
