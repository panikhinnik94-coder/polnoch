package dev.polnoch.trial;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;

import dev.polnoch.Polnoch;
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
 * @param sight      v0.5.1: what the eyes still make out in the dark ({@link Sight})
 * @param departmentLight v0.6.1 (stage 24, «у отделения свой оттенок»): the colour of the lamps of each department of
 *                   the map (its id, {@code MapTemplate.departmentAt}) in place of {@code lightTint} while a player is in
 *                   it: warm bulbs over the wards, the cold tubes of surgery; the client blends one colour into the next
 *                   as the player goes through the door
 * @param departmentSounds v0.6.1 (stage 24, «звуковой фон» of a department): which sounds of the building are heard in
 *                   each department, and how often (the name of an {@code amb.*} event → its weight): the wind at the
 *                   doors of admission, the creak of the wooden floors of the wards, the buzz of the laboratory's
 *                   switch room, the drips and the boiler of the morgue; out of every department, all of them
 */
public record Atmosphere(int fogColor, double fogStart, double fogEnd, Optional<Integer> skyColor, Optional<Integer> lightTint, Optional<Integer> ambient,
		double darkness, int tint, double saturation, double flicker, Emergency emergency, Sight sight, Map<String, Integer> departmentLight,
		Map<String, Map<String, Integer>> departmentSounds) {
	/** A colour as {@code "#rrggbb"}. */
	public static final Codec<Integer> COLOR = Codec.STRING.comapFlatMap(Atmosphere::parseColor, Atmosphere::formatColor);

	/** The emergency lights when a trial says nothing: none. */
	public static final Emergency NO_EMERGENCY = new Emergency(0, 5, 6.0, 0xFF2614);

	/**
	 * A trial without its own atmosphere: the dark of the pavilion's dimension (its fog colour), the fog closing in at
	 * 48 blocks, half the darkness of a real zone, a little grey, a few faulty lamps, no emergency lights.
	 */
	public static final Atmosphere DEFAULT = new Atmosphere(0x07080B, 10.0, 48.0, Optional.empty(), Optional.empty(), Optional.empty(), 0.5, 0xFFFFFF,
			0.9, 0.04, NO_EMERGENCY, Sight.DEFAULT, Map.of(), Map.of());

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
			PolnochCodecs.optional("emergency", Emergency.CODEC, NO_EMERGENCY).forGetter(Atmosphere::emergency),
			PolnochCodecs.optional("sight", Sight.CODEC, Sight.DEFAULT).forGetter(Atmosphere::sight),
			PolnochCodecs.optional("department_light", Codec.unboundedMap(Codec.STRING, COLOR), Map.of()).forGetter(Atmosphere::departmentLight),
			PolnochCodecs.optional("department_sounds", Codec.unboundedMap(Codec.STRING, Codec.unboundedMap(Codec.STRING, Codec.INT)), Map.of())
					.forGetter(Atmosphere::departmentSounds)
	).apply(instance, Atmosphere::new)));

	/** The prefix of the sounds of the building a department names ({@code tools/sound_music.py}). */
	public static final String BUILDING_SOUND = "amb.";

	/** v0.6.1: the sounds of the building of a department, by weight; empty — all of them, as the client weighs them. */
	public Map<String, Integer> soundsIn(Optional<String> department) {
		return department.map(this.departmentSounds::get).orElse(Map.of());
	}

	/** v0.6.1: the colour of the lamps where a player is: their department's, or the zone's (−1 — the game's). */
	public int lightTintIn(Optional<String> department) {
		return department.map(this.departmentLight::get).orElse(this.lightTint.orElse(-1));
	}

	/**
	 * What the eyes still make out in the dark (v0.5.1, the playtest of v0.5.0: without the night vision device the
	 * morgue and the procedure room were all but black — the darkness has to frighten, not hide everything). The post
	 * effect {@code polnoch:world} draws it, the light the enemies count by stays as it is.
	 *
	 * @param floor  0–1: the share of its light the darkest of the picture keeps against {@code darkness} (0 — it sinks into
	 *               black, as before v0.5.1): pale tiles and doors stand out of the dark as silhouettes
	 * @param glints 0–1: how much of a light spills over the dark around it — a lamp, an emergency light, a strip of light
	 *               under a door gleams on the glazed tiles and the floor near it
	 * @param edges  0–1: how much the eye picks out the edges of what is dim (the local contrast of the dark)
	 */
	public record Sight(double floor, double glints, double edges) {
		/** A zone that says nothing. */
		public static final Sight DEFAULT = new Sight(0.4, 0.5, 0.35);

		public static final Codec<Sight> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Sight>mapCodec(instance -> instance.group(
				PolnochCodecs.optional("floor", Codec.DOUBLE, DEFAULT.floor()).forGetter(Sight::floor),
				PolnochCodecs.optional("glints", Codec.DOUBLE, DEFAULT.glints()).forGetter(Sight::glints),
				PolnochCodecs.optional("edges", Codec.DOUBLE, DEFAULT.edges()).forGetter(Sight::edges)
		).apply(instance, Sight::new)));

		List<String> validate() {
			Checks checks = new Checks();
			checks.range("floor", this.floor, 0, 1).range("glints", this.glints, 0, 1).range("edges", this.edges, 0, 1);
			return checks.problems();
		}
	}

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
		checks.nested("sight", this.sight.validate());
		this.departmentSounds.forEach((department, sounds) -> sounds.forEach((sound, weight) -> {
			String path = "department_sounds." + department + "." + sound;
			checks.require(BuiltInRegistries.SOUND_EVENT.containsKey(Polnoch.id(BUILDING_SOUND + sound)), path, "no sound polnoch:" + BUILDING_SOUND + sound);
			checks.range(path, weight, 1, 100);
		}));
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
