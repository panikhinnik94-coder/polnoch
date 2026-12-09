package dev.polnoch.test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntitySpawnReason;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.model.AnimationSet;
import dev.polnoch.enemy.model.BodyDefinition;
import dev.polnoch.enemy.model.Channel;
import dev.polnoch.enemy.model.Clip;
import dev.polnoch.enemy.model.EntityModels;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.registry.PolnochSounds;

/**
 * Server GameTests of stage 8, the looks of the enemies: every body has its model, textures and animations, and they fit
 * one another (every bone an animation moves is in every model of the body, every sound it plays is the mod's); the
 * animations sample as the previews of {@code tools/entitylib.py} draw them; gestures and poses reach the entity's data.
 */
public class EnemyModelGameTests {
	/** Every body of the game wears its files, and they agree. */
	@GameTest(maxTicks = 100)
	public void everyBodyWearsItsModel(GameTestHelper helper) {
		EntityModels.Library library = EntityModels.get();
		helper.assertTrue(library.problems().isEmpty(), "the files of the models have no problems: " + library.problems());

		for (Identifier id : EnemyDefinition.BODIES) {
			BodyDefinition body = library.body(id).orElse(null);
			helper.assertTrue(body != null, "body " + id + " is loaded");
			helper.assertValueEqual(PolnochEntities.bodyOf(PolnochEntities.enemyBody(id)), id, "body " + id + " has an entity type of its own");
			AnimationSet set = library.animationsOf(id).orElseThrow();

			for (String clip : EntityModels.REQUIRED) {
				helper.assertTrue(set.has(clip), id + " has «" + clip + "»");
			}

			for (String gait : List.of("walk", "run")) {
				Clip clip = set.clip(gait).orElseThrow();
				helper.assertTrue(clip.byDistance(), id + ": «" + gait + "» goes by the distance walked");
				helper.assertValueEqual(clip.loop(), Clip.Loop.LOOP, id + ": «" + gait + "» loops");
				helper.assertTrue(!clip.sounds().isEmpty(), id + ": «" + gait + "» has its steps");
			}

			Clip attack = set.clip("attack").orElseThrow();
			float strike = attack.marker(Clip.STRIKE, -1.0F);
			helper.assertTrue(strike > 0.0F && strike < attack.length(), id + ": the blow of «attack» lands inside it: " + strike);

			for (Clip clip : set.clips().values()) {
				for (Clip.SoundKey key : clip.sounds()) {
					helper.assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(key.sound()), id + ": «" + clip.name() + "» plays a registered sound: " + key.sound());
				}
			}
		}

		BodyDefinition orderly = library.body(EnemyDefinition.ORDERLY).orElseThrow();
		Set<String> looks = new HashSet<>(EnemyDefinition.LOOKS);
		looks.remove(EnemyDefinition.DEFAULT_LOOK);
		helper.assertValueEqual(orderly.looks().keySet(), looks, "the orderly has a model for the dress of every other zone");

		for (String look : looks) {
			helper.assertTrue(!orderly.look(look).model().equals(orderly.base().model()), "the dress of " + look + " is a model of its own");
		}

		helper.assertTrue(library.body(EnemyDefinition.WHISPERER).orElseThrow().nightVisionOnly(), "the whisperer is seen through night vision only");
		helper.assertTrue(library.animationsOf(EnemyDefinition.BRUTE).orElseThrow().has("smash"), "the brute smashes");
		helper.assertTrue(library.animationsOf(EnemyDefinition.WHISPERER).orElseThrow().has("steal"), "the whisperer steals");
		helper.assertTrue(library.animationsOf(EnemyDefinition.CRAWLER).orElseThrow().has("drag"), "the crawler drags");

		for (String clip : EntityModels.PLAYER_CLIPS) {
			helper.assertTrue(library.player().has(clip), "the player has «" + clip + "»");
		}

		for (String name : PolnochSounds.ENEMY) {
			helper.assertTrue(BuiltInRegistries.SOUND_EVENT.containsKey(dev.polnoch.Polnoch.id(name)), "sound event " + name);
		}

		// Smashes and throws are sent ahead by the strike of their clip (EnemyBrain.smashLead, throwLead).
		helper.assertValueEqual(library.strikeTicks(EnemyDefinition.BRUTE, "smash"), 11, "the brute's fists come down 11 ticks into «smash»");
		helper.assertValueEqual(library.strikeTicks(EnemyDefinition.ORDERLY, "throw"), 6, "the orderly flings 6 ticks into «throw»");
		helper.succeed();
	}

	/** Keyframes sample as the previews draw them (the numbers are tools/entitylib.py's sample_channel). */
	@GameTest(maxTicks = 100)
	public void animationsSampleLikeThePreviews(GameTestHelper helper) {
		String json = """
				{
				  "format_version": "1.8.0",
				  "animations": {
				    "animation.polnoch.probe.probe": {
				      "loop": true,
				      "animation_length": 1.5,
				      "timeline": {"0.4": "strike"},
				      "sound_effects": {"0.5": {"effect": "polnoch:enemy.step"}},
				      "bones": {
				        "head": {"rotation": {
				          "0.0": {"post": [0, 0, 0], "lerp_mode": "catmullrom"},
				          "0.5": {"post": [10, -4, 2], "lerp_mode": "catmullrom"},
				          "1.0": {"post": [4, 6, -8], "lerp_mode": "catmullrom"},
				          "1.5": {"post": [0, 0, 0], "lerp_mode": "catmullrom"}}},
				        "body": {"position": {"0.0": [0, 0, 0], "1.0": [2, -1, 4]}},
				        "torso": {"scale": {
				          "0.0": {"post": [1, 1, 1], "lerp_mode": "step"},
				          "0.6": {"post": [1.5, 1.5, 1.5], "lerp_mode": "step"},
				          "1.2": [1, 1, 1]}}
				      }
				    },
				    "animation.polnoch.probe.walk": {
				      "loop": true, "animation_length": 2, "anim_time_update": "query.modified_distance_moved",
				      "bones": {"head": {"rotation": [5, 0, 0]}}
				    }
				  }
				}""";
		JsonObject root = JsonParser.parseString(json).getAsJsonObject();
		AnimationSet set = AnimationSet.parse("polnoch:probe", root);
		Clip clip = set.clip("probe").orElseThrow();
		helper.assertValueEqual(clip.loop(), Clip.Loop.LOOP, "loops");
		helper.assertTrue(Math.abs(clip.marker(Clip.STRIKE, -1.0F) - 0.4F) < 1e-6, "the strike marker");
		helper.assertValueEqual(clip.sounds().size(), 1, "one sound key");
		Channel head = clip.tracks().get("head").rotation();
		expect(helper, head, 0.25F, 5.375F, -2.625F, 1.625F);
		expect(helper, head, 0.75F, 7.875F, 1.125F, -3.375F);
		expect(helper, head, 1.2F, 2.064F, 4.464F, -5.712F);
		Channel body = clip.tracks().get("body").position();
		expect(helper, body, 0.25F, 0.5F, -0.25F, 1.0F);
		expect(helper, body, 1.3F, 2.0F, -1.0F, 4.0F);
		Channel torso = clip.tracks().get("torso").scale();
		expect(helper, torso, 0.3F, 1.0F, 1.0F, 1.0F);
		expect(helper, torso, 0.7F, 1.5F, 1.5F, 1.5F);
		expect(helper, torso, 1.3F, 1.0F, 1.0F, 1.0F);
		helper.assertTrue(Math.abs(clip.localTime(2.0F) - 0.5F) < 1e-5, "a loop wraps");
		Clip walk = set.clip("walk").orElseThrow();
		helper.assertTrue(walk.byDistance(), "the walk goes by distance");
		expect(helper, walk.tracks().get("head").rotation(), 1.7F, 5.0F, 0.0F, 0.0F);
		helper.succeed();
	}

	private static void expect(GameTestHelper helper, Channel channel, float time, float x, float y, float z) {
		float[] value = new float[3];
		channel.sample(time, value);
		helper.assertTrue(Math.abs(value[0] - x) < 2e-3 && Math.abs(value[1] - y) < 2e-3 && Math.abs(value[2] - z) < 2e-3,
				"at " + time + ": expected " + x + ", " + y + ", " + z + ", got " + value[0] + ", " + value[1] + ", " + value[2]);
	}

	/** Gestures and poses are entity data every client gets; the pose command sets and clears them. */
	@GameTest(maxTicks = 100)
	public void gesturesAndPosesReachTheClients(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		EnemyEntity enemy = PolnochEntities.BRUTE.create(helper.getLevel(), EntitySpawnReason.COMMAND);

		if (enemy == null) {
			throw new AssertionError("no brute");
		}

		BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
		enemy.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0F, 0.0F);
		helper.getLevel().addFreshEntity(enemy);

		helper.assertValueEqual(enemy.action(), 0, "no gesture yet");
		enemy.gesture(EnemyGesture.ATTACK, 7);
		int first = enemy.action();
		helper.assertValueEqual(first >> 8 & 0xFF, EnemyGesture.ATTACK.ordinal(), "the gesture");
		helper.assertValueEqual(first & 0xFF, 7, "its length in ticks");
		enemy.gesture(EnemyGesture.ATTACK, 7);
		helper.assertTrue(enemy.action() != first, "the same gesture twice still changes the data");
		helper.assertValueEqual(enemy.gestures(EnemyGesture.ATTACK), 2, "counted");

		String selector = "@e[type=polnoch:brute,x=" + at.getX() + ",y=" + at.getY() + ",z=" + at.getZ() + ",distance=..2]";
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "polnoch enemy pose " + selector + " smash 0.56");
		helper.assertValueEqual(enemy.show(), "smash@0.560", "the pose command stops it at the blow");
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "polnoch enemy pose " + selector + " no_such_clip");
		helper.assertValueEqual(enemy.show(), "smash@0.560", "an animation it does not have changes nothing");
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "polnoch enemy pose " + selector + " walk");
		helper.assertValueEqual(enemy.show(), "walk", "a pose without a time plays the animation");
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "polnoch enemy pose " + selector + " none");
		helper.assertValueEqual(enemy.show(), "", "none lets it go");
		enemy.discard();
		helper.succeed();
	}
}
