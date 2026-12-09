package dev.polnoch.trial;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * How a zone looks (stage 9), the field {@code atmosphere} of a trial: its fog, the colour of its sky and of its lamps,
 * how deep its darkness is, how the picture is graded, how many of its lamps are faulty and flicker, and the emergency
 * lights of a power section left in the dark. The server sends it to the players of the round
 * ({@code net.AtmospherePayload}); everything but the emergency lights is drawn by the client.
 *
 * @param fogColor   colour of the fog, {@code "#rrggbb"}
 * @param fogStart   where the fog begins, blocks from the eyes
 * @param fogEnd     where nothing shows through it any more, blocks
 * @param skyColor   colour of the sky and of the void beyond the map; empty — the dimension's
 * @param lightTint  colour of the light of lamps (the block light of the lightmap); empty — the game's
 * @param ambient    colour of the deepest dark (the ambient light of the lightmap); empty — the dimension's
 * @param darkness   0–1: how much of the dim picture the darkness swallows (0 — the game's light as it is)
 * @param tint       colour the picture is graded towards ({@code "#ffffff"} — none)
 * @param saturation colour of the picture: 1 — as the game draws it, less — greyer
 * @param flicker    share of the lit lamps (0–0.5) that are faulty and flicker now and then
 * @param emergency  the emergency lights of a dark section
 */
public record Atmosphere(int fogColor, double fogStart, double fogEnd, Optional<Integer> skyColor, Optional<Integer> lightTint, Optional<Integer> ambient,
		double darkness, int tint, double saturation, double flicker, Emergency emergency) {
	/** A colour as {@code "#rrggbb"}. */
	public static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(Atmosphere::parseColor, Atmosphere::formatColor);

	/** The emergency lights when a trial says nothing: none. */
	public static final Emergency NO_EMERGENCY = new Emergency(0, 5, 6.0, 0xFF2614);

	/**
	 * A trial without its own atmosphere: the dark of the pavilion's dimension (its fog colour), the fog closing in at
	 * 48 blocks, half the darkness of a real zone, a little grey, a few faulty lamps, no emergency lights.
	 */
	public static final Atmosphere DEFAULT = new Atmosphere(0x07080B, 10.0, 48.0, Optional.empty(), Optional.empty(), Optional.empty(), 0.5, 0xFFFFFF,
			0.9, 0.04, NO_EMERGENCY);

	public static final Codec<Atmosphere> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Atmosphere>mapCodec(instance -> instance.group(
			PolnochCodecs.optional("fog_color", COLOR, DEFAULT.fogColor()).forGetter(Atmosphere::fogColor),
			PolnochCodecs.optional("fog_start", Codec.DOUBLE, DEFAULT.fogStart()).forGetter(Atmosphere::fogStart),
			PolnochCodecs.optional("fog_end", Codec.DOUBLE, DEFAULT.fogEnd()).forGetter(Atmosphere::fogEnd),
			PolnochCodecs.optional("sky_color", COLOR).forGetter(Atmosphere::skyColor),
			PolnochCodecs.optional("light_tint", COLOR).forGetter(Atmosphere::lightTint),
			PolnochCodecs.optional("ambient", COLOR).forGetter(Atmosphere::ambient),
			PolnochCodecs.optional("darkness", Codec.DOUBLE, DEFAULT.darkness()).forGetter(Atmosphere::darkness),
			PolnochCodecs.optional("tint", COLOR, DEFAULT.tint()).forGetter(Atmosphere::tint),
			PolnochCodecs.optional("saturation", Codec.DOUBLE, DEFAULT.saturation()).forGetter(Atmosphere::saturation),
			PolnochCodecs.optional("flicker", Codec.DOUBLE, DEFAULT.flicker()).forGetter(Atmosphere::flicker),
			PolnochCodecs.optional("emergency", Emergency.CODEC, NO_EMERGENCY).forGetter(Atmosphere::emergency)
	).apply(instance, Atmosphere::new)));

	/**
	 * The emergency lights of a power section (stage 9): when a section that had light loses it (the blackout, a breaker
	 * pulled down), every {@code every}-th of its lamps turns into a dim emergency lamp — a point source of the round's
	 * light field ({@code stealth.LightField}), so the players see and the enemies count the same light. When the power
	 * comes back, they go out.
	 *
	 * @param every 0 — no emergency lights; else every so many lamps of the section (by the map's order of their names)
	 * @param level the light of an emergency lamp, 1–15 (one less per block away)
	 * @param range how far it reaches, blocks
	 * @param color the colour the client tints the picture near it with
	 */
	public record Emergency(int every, int level, double range, int color) {
		public static final Codec<Emergency> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Emergency>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("every", Codec.INT, 0).forGetter(Emergency::every),
				PolnochCodecs.optional("level", Codec.INT, 5).forGetter(Emergency::level),
				PolnochCodecs.optional("range", Codec.DOUBLE, 6.0).forGetter(Emergency::range),
				PolnochCodecs.optional("color", COLOR, 0xFF2614).forGetter(Emergency::color)
		).apply(instance, Emergency::new)));

		public boolean on() {
			return this.every > 0;
		}

		List<String> validate() {
			Checks checks = new Checks();
			checks.range("every", this.every, 0, 64).range("level", this.level, 1, 15).range("range", this.range, 1, 16);
			return checks.problems();
		}
	}

	public List<String> validate() {
		Checks checks = new Checks();
		checks.range("fog_start", this.fogStart, 0, 512)
				.range("fog_end", this.fogEnd, 1, 1024)
				.range("darkness", this.darkness, 0, 1)
				.range("saturation", this.saturation, 0, 1.5)
				.range("flicker", this.flicker, 0, 0.5);
		checks.require(this.fogStart < this.fogEnd, "fog_end", "must be more than fog_start (" + this.fogStart + ")");
		checks.nested("emergency", this.emergency.validate());
		return checks.problems();
	}

	static DataResult<Integer> parseColor(String value) {
		String hex = value.startsWith("#") ? value.substring(1) : value;

		if (hex.length() != 6) {
			return DataResult.error(() -> "a colour is \"#rrggbb\", got '" + value + "'");
		}

		try {
			return DataResult.success(Integer.parseInt(hex, 16));
		} catch (NumberFormatException e) {
			return DataResult.error(() -> "a colour is \"#rrggbb\", got '" + value + "'");
		}
	}

	static String formatColor(int color) {
		return String.format(Locale.ROOT, "#%06x", color & 0xFFFFFF);
	}
}
