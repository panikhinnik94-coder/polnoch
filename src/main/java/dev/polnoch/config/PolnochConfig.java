package dev.polnoch.config;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.PolnochCodecs;

/**
 * Contents of {@code config/polnoch.json}. Options missing from the file take their values from
 * {@link #DEFAULTS} (see {@link ConfigManager}); {@code schema_version} drives migrations.
 *
 * @param schemaVersion format version of the file, see {@link #CURRENT_SCHEMA}
 * @param debugOnStart  whether debug mode ({@code /polnoch debug}) is on when a server starts
 */
public record PolnochConfig(int schemaVersion, boolean debugOnStart) {
	public static final int CURRENT_SCHEMA = 1;
	public static final PolnochConfig DEFAULTS = new PolnochConfig(CURRENT_SCHEMA, false);

	/** Every option is required here; {@link ConfigManager} fills missing ones from {@link #DEFAULTS} first. */
	public static final MapCodec<PolnochConfig> MAP_CODEC = RecordCodecBuilder.<PolnochConfig>mapCodec(instance -> instance.group(
			PolnochCodecs.field("schema_version", Codec.INT).forGetter(PolnochConfig::schemaVersion),
			PolnochCodecs.field("debug_on_start", Codec.BOOL).forGetter(PolnochConfig::debugOnStart)
	).apply(instance, PolnochConfig::new));

	public static final Codec<PolnochConfig> CODEC = MAP_CODEC.codec();
}
