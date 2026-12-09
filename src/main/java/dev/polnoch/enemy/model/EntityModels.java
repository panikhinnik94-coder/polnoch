package dev.polnoch.enemy.model;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyDefinition;

/**
 * The models, animations and bodies of the enemies (stage 8), read from the mod's own files — the same on the client,
 * which draws them, and on the server, which times a smash or a throw by them and checks them in its tests. Made by
 * {@code tools/gen_entities.py}; Blockbench opens and saves them (docs/architecture/client.md, «Модели врагов»).
 *
 * <pre>
 * assets/polnoch/bodies/&lt;body&gt;.json                 which model, animations and textures a body wears ({@link BodyDefinition})
 * assets/polnoch/geo/&lt;model&gt;.geo.json               a model ({@link GeoModel})
 * assets/polnoch/animations/&lt;set&gt;.animation.json    the animations of a body ({@link AnimationSet})
 * assets/polnoch/animations/player.animation.json   the player's poses in an enemy's hands
 * </pre>
 *
 * <p>A broken file does not stop the game: its body is left out and the problem is logged; the server's GameTest
 * ({@code EnemyModelGameTests}) fails on every problem.
 */
public final class EntityModels {
	/** Clips every body has: the game asks for them by these names; the others fall back to these. */
	public static final List<String> REQUIRED = List.of("idle", "walk", "run", "attack", "grab", "scream", "stun");
	/** The player's poses in an enemy's hands, on the clock of its animation: grab, pull, throw, the crawler's drag. */
	public static final List<String> PLAYER_CLIPS = List.of("grabbed", "pulled_out", "thrown", "dragged");
	/** Bones the game moves itself: the head looks where the enemy looks, the body leans into turns. */
	public static final List<String> REQUIRED_BONES = List.of("body", "head");
	public static final Identifier PLAYER = Polnoch.id("player");

	private static Library library;

	private EntityModels() {
	}

	/**
	 * Everything that loaded and the problems found.
	 *
	 * @param bodies     by body id ({@code polnoch:orderly} ...)
	 * @param models     by model id
	 * @param animations by animation set id
	 * @param player     the player's poses (empty when the file did not load)
	 * @param problems   what is wrong, a line each
	 */
	public record Library(Map<Identifier, BodyDefinition> bodies, Map<Identifier, GeoModel> models, Map<Identifier, AnimationSet> animations,
			AnimationSet player, List<String> problems) {
		public Optional<BodyDefinition> body(Identifier id) {
			return Optional.ofNullable(this.bodies.get(id));
		}

		public Optional<AnimationSet> animationsOf(Identifier body) {
			return body(body).map(definition -> this.animations.get(definition.animations()));
		}

		/** When the {@code strike} of a body's clip comes, in ticks from its start (0 without one). */
		public int strikeTicks(Identifier body, String clip) {
			return animationsOf(body).flatMap(set -> set.clip(clip)).map(found -> Math.round(found.marker(Clip.STRIKE, 0.0F) * 20.0F)).orElse(0);
		}
	}

	/** The library, read on first use. */
	public static synchronized Library get() {
		if (library == null) {
			library = load(EntityModels::open);

			for (String problem : library.problems()) {
				Polnoch.LOGGER.error("Enemy models: {}", problem);
			}

			Polnoch.LOGGER.info("Enemy models loaded: {} bodies, {} models, {} animation sets ({} problems)", library.bodies().size(),
					library.models().size(), library.animations().size(), library.problems().size());
		}

		return library;
	}

	/** A file of the mod by its path in the jar ({@code /assets/...}), or null. */
	private static InputStream open(String path) {
		return EntityModels.class.getResourceAsStream(path);
	}

	/** Reads every body of {@link EnemyDefinition#BODIES} and what they wear; {@code open} gives a file by its path, or null. */
	public static Library load(Function<String, InputStream> open) {
		List<String> problems = new ArrayList<>();
		Map<Identifier, BodyDefinition> bodies = new LinkedHashMap<>();
		Map<Identifier, GeoModel> models = new LinkedHashMap<>();
		Map<Identifier, AnimationSet> animations = new LinkedHashMap<>();
		Set<String> sounds = soundEvents(open, problems);

		for (Identifier id : EnemyDefinition.BODIES) {
			String path = "/assets/" + id.getNamespace() + "/bodies/" + id.getPath() + ".json";
			Optional<JsonObject> json = read(open, path, problems);

			if (json.isEmpty()) {
				continue;
			}

			BodyDefinition body;

			try {
				body = BodyDefinition.parse(id, json.get());
			} catch (RuntimeException e) {
				problems.add(path + ": " + e.getMessage());
				continue;
			}

			AnimationSet set = animations.computeIfAbsent(body.animations(), key -> animationSet(open, key, problems));
			boolean whole = set != null;
			List<BodyDefinition.Look> looks = new ArrayList<>();
			looks.add(body.base());
			looks.addAll(body.looks().values());

			for (BodyDefinition.Look look : looks) {
				GeoModel model = models.computeIfAbsent(look.model(), key -> geoModel(open, key, problems));

				if (model == null) {
					whole = false;
					continue;
				}

				whole &= texture(open, look.texture(), path, problems);

				if (look.glow() != null) {
					whole &= texture(open, look.glow(), path, problems);
				}

				if (set != null) {
					whole &= check(model, set, sounds, problems);
				}
			}

			if (set != null) {
				for (String clip : REQUIRED) {
					if (!set.has(clip)) {
						problems.add("animations " + body.animations() + " (body " + id + "): no «" + clip + "»");
						whole = false;
					}
				}
			}

			if (whole) {
				bodies.put(id, body);
			}
		}

		AnimationSet player = animationSet(open, PLAYER, problems);

		if (player == null) {
			player = new AnimationSet(PLAYER.toString(), Map.of());
		} else {
			for (String clip : PLAYER_CLIPS) {
				if (!player.has(clip)) {
					problems.add("animations " + PLAYER + ": no «" + clip + "»");
				}
			}
		}

		animations.values().removeIf(set -> set == null);
		models.values().removeIf(model -> model == null);
		return new Library(Map.copyOf(bodies), Map.copyOf(models), Map.copyOf(animations), player, List.copyOf(problems));
	}

	/** Bones the animations move and the game turns must be in the model; sounds must be in sounds.json. */
	private static boolean check(GeoModel model, AnimationSet set, Set<String> sounds, List<String> problems) {
		Set<String> bones = model.byName().keySet();
		boolean fine = true;

		for (String bone : REQUIRED_BONES) {
			if (!bones.contains(bone)) {
				problems.add("model " + model.name() + ": no bone «" + bone + "» (the game turns it)");
				fine = false;
			}
		}

		for (Clip clip : set.clips().values()) {
			for (String bone : clip.tracks().keySet()) {
				if (!bones.contains(bone)) {
					problems.add("animation " + set.name() + "." + clip.name() + " moves bone «" + bone + "», which model " + model.name() + " does not have");
					fine = false;
				}
			}

			for (Clip.SoundKey key : clip.sounds()) {
				if (!sounds.contains(key.sound().toString())) {
					problems.add("animation " + set.name() + "." + clip.name() + " plays " + key.sound() + ", which no sounds.json defines");
					fine = false;
				}
			}
		}

		for (GeoModel.Bone bone : model.bones()) {
			for (GeoModel.Cube cube : bone.cubes()) {
				float width = cube.size()[0];
				float height = cube.size()[1];
				float depth = cube.size()[2];

				if (cube.uv()[0] + 2 * (width + depth) > model.textureWidth() || cube.uv()[1] + depth + height > model.textureHeight()) {
					problems.add("model " + model.name() + ": a cube of bone «" + bone.name() + "» lies off its " + model.textureWidth() + "x"
							+ model.textureHeight() + " texture");
					fine = false;
				}
			}
		}

		return fine;
	}

	private static GeoModel geoModel(Function<String, InputStream> open, Identifier id, List<String> problems) {
		String path = "/assets/" + id.getNamespace() + "/geo/" + id.getPath() + ".geo.json";
		Optional<JsonObject> json = read(open, path, problems);

		try {
			return json.map(root -> GeoModel.parse(id.toString(), root)).orElse(null);
		} catch (RuntimeException e) {
			problems.add(path + ": " + e.getMessage());
			return null;
		}
	}

	private static AnimationSet animationSet(Function<String, InputStream> open, Identifier id, List<String> problems) {
		String path = "/assets/" + id.getNamespace() + "/animations/" + id.getPath() + ".animation.json";
		Optional<JsonObject> json = read(open, path, problems);

		try {
			return json.map(root -> AnimationSet.parse(id.toString(), root)).orElse(null);
		} catch (RuntimeException e) {
			problems.add(path + ": " + e.getMessage());
			return null;
		}
	}

	private static boolean texture(Function<String, InputStream> open, Identifier texture, String body, List<String> problems) {
		String path = "/assets/" + texture.getNamespace() + "/" + texture.getPath();

		try (InputStream in = open.apply(path)) {
			if (in == null) {
				problems.add(body + ": texture " + texture + " is missing");
				return false;
			}
		} catch (IOException e) {
			problems.add(body + ": texture " + texture + ": " + e.getMessage());
			return false;
		}

		return true;
	}

	/** The sound events of the mod's sounds.json ({@code polnoch:enemy.step} ...). */
	private static Set<String> soundEvents(Function<String, InputStream> open, List<String> problems) {
		Set<String> out = new LinkedHashSet<>();
		read(open, "/assets/" + Polnoch.MOD_ID + "/sounds.json", problems)
				.ifPresent(json -> json.keySet().forEach(name -> out.add(Polnoch.MOD_ID + ":" + name)));
		return out;
	}

	private static Optional<JsonObject> read(Function<String, InputStream> open, String path, List<String> problems) {
		try (InputStream in = open.apply(path)) {
			if (in == null) {
				problems.add(path + ": missing");
				return Optional.empty();
			}

			try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
				JsonElement element = JsonParser.parseReader(reader);

				if (!element.isJsonObject()) {
					problems.add(path + ": not a JSON object");
					return Optional.empty();
				}

				return Optional.of(element.getAsJsonObject());
			}
		} catch (IOException | RuntimeException e) {
			problems.add(path + ": " + e.getMessage());
			return Optional.empty();
		}
	}
}
