package dev.polnoch.test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.map.WhiteBlock;
import dev.polnoch.net.AcousticsPayload;
import dev.polnoch.registry.PolnochSounds;
import dev.polnoch.sound.Mood;
import dev.polnoch.sound.Sfx;
import dev.polnoch.sound.SoundCatalog;
import dev.polnoch.sound.SoundCue;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.RoomSound;
import dev.polnoch.stealth.Surface;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundSound;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of stage 10, the sound: every sound of the catalog is a sound event of the game heard as far as the
 * catalog says; the mood a round shows a player follows what the enemies know of them, with the accents between the
 * moods; the announcer's lines take turns and the enemies say what they do; a player's microphone is a voice the
 * enemies come to; and a sound gets to a listener through a doorway, muffled by a closed door, as the clients carry it.
 *
 * <p>The files themselves — no gaps, every file at the loudness of its kind — are checked by {@code tools/gen_sounds.py
 * --check} and {@code tools/test_sounds.py}; what a client plays and draws, by the client test.
 */
public class SoundGameTests {
	private static final float WEST = 90.0F;
	private static final float NORTH = 180.0F;
	private static final float EAST = -90.0F;

	/**
	 * «В каталоге звуков нет пропусков»: every event and every variant of every wordless line is registered, a sound of
	 * the world with the range the catalog gives it; the code's names ({@link Sfx}, the accents) all exist, and every
	 * sound of the catalog has its constant. «Никто не говорит»: a line with words has no sound of its own — it is text,
	 * marked by a carrier of its speaker (the owner's playtest of 0.4.3: the speech is cut and does not come back).
	 */
	@GameTest
	public void catalogIsRegistered(GameTestHelper helper) {
		helper.assertTrue(SoundCatalog.events().size() >= 150, "the catalog has the sounds of the mod: " + SoundCatalog.events().size());
		Set<String> named = new HashSet<>();

		for (SoundCatalog.Event event : SoundCatalog.events()) {
			SoundEvent registered = BuiltInRegistries.SOUND_EVENT.getOptional(Polnoch.id(event.name()))
					.orElseThrow(() -> helper.assertionException("sound event " + event.name() + " is not registered"));
			helper.assertValueEqual(registered.fixedRange().orElse(0.0F), event.reach(), "how far " + event.name() + " carries");
		}

		for (SoundCatalog.Line line : SoundCatalog.lines()) {
			SoundCatalog.Speaker speaker = SoundCatalog.speakerOf(line);
			helper.assertTrue(speaker != null, "line " + line.id() + " has a speaker");
			helper.assertTrue(speaker.positional() == speaker.reach() > 0.0F, "a voice with a place carries a distance: " + speaker.id());

			// Words are text: what is heard with them is a carrier, an event of the catalog. A sound of a throat is its own.
			helper.assertTrue(line.words() != line.ownEvents(), "line " + line.id() + ": words have no sound of their own, a wordless line has");
			line.sound().ifPresent(sound -> helper.assertTrue(SoundCatalog.event(sound).isPresent(),
					"line " + line.id() + " is marked by a sound of the catalog: " + sound));

			for (int variant = 0; variant < line.variants(); variant++) {
				String name = line.event(variant);
				SoundEvent registered = BuiltInRegistries.SOUND_EVENT.getOptional(Polnoch.id(name))
						.orElseThrow(() -> helper.assertionException("voice event " + name + " is not registered"));

				if (line.ownEvents()) {
					helper.assertValueEqual(registered.fixedRange().orElse(0.0F), speaker.reach(), "how far " + name + " carries");
				}

				helper.assertTrue(line.ticks().get(variant) > 0, line.id() + " lasts");
				int heard = SoundCatalog.heardTicks(line, variant);
				helper.assertTrue(heard > 0 && (line.ownEvents() ? heard == line.ticks().get(variant) : heard < line.ticks().get(variant)),
						line.id() + ": what is heard is the whole of a wordless line and less than the reading of a line of text: " + heard);
			}
		}

		// The constants of the code: each is an event of the catalog, and together they are the whole catalog but the
		// footsteps of a floor and a gait, which are found by name.
		for (Field field : Sfx.class.getFields()) {
			if (Modifier.isStatic(field.getModifiers()) && field.getType() == SoundEvent.class) {
				try {
					SoundEvent sound = (SoundEvent) field.get(null);
					Identifier id = BuiltInRegistries.SOUND_EVENT.getKey(sound);
					helper.assertTrue(id != null && id.getNamespace().equals(Polnoch.MOD_ID), "Sfx." + field.getName() + " is a sound of the mod: " + id);
					named.add(id.getPath());
				} catch (IllegalAccessException e) {
					throw helper.assertionException("cannot read Sfx." + field.getName() + ": " + e.getMessage());
				}
			}
		}

		for (Surface surface : Surface.values()) {
			for (Sfx.Gait gait : Sfx.Gait.values()) {
				SoundEvent step = Sfx.step(surface, gait);
				named.add(BuiltInRegistries.SOUND_EVENT.getKey(step).getPath());
			}
		}

		for (SoundCatalog.Event event : SoundCatalog.events()) {
			helper.assertTrue(named.contains(event.name()), "the code has a name for " + event.name());
		}

		// A sneaking step is heard nearer than a run, on every floor.
		for (Surface surface : Surface.values()) {
			float sneak = Sfx.step(surface, Sfx.Gait.SNEAK).fixedRange().orElse(0.0F);
			float walk = Sfx.step(surface, Sfx.Gait.WALK).fixedRange().orElse(0.0F);
			float run = Sfx.step(surface, Sfx.Gait.RUN).fixedRange().orElse(0.0F);
			helper.assertTrue(sneak > 0.0F && sneak < walk && walk < run, "steps on " + surface + ": " + sneak + " < " + walk + " < " + run);
		}

		for (SoundCue cue : SoundCue.values()) {
			helper.assertTrue(cue.sound() != null && SoundCatalog.event(cue.soundName()).map(event -> event.reach() == 0.0F).orElse(false),
					"the accent " + cue + " is a sound with no place");
			helper.assertValueEqual(SoundCue.byOrdinal(cue.ordinal()), cue, "accents go over the network by their number");
		}

		for (Mood mood : Mood.values()) {
			helper.assertValueEqual(Mood.byOrdinal(mood.ordinal()), mood, "moods go over the network by their number");
		}

		// The enemies of the mod speak with voices of the catalog; every voice has what a spotted player hears.
		for (Identifier kind : List.of(EnemyDefinition.ORDERLY, EnemyDefinition.SHELEST, EnemyDefinition.BRUTE, EnemyDefinition.LISTENER,
				EnemyDefinition.CRAWLER, EnemyDefinition.WHISPERER)) {
			EnemyDefinition definition = ContentManager.ENEMY.get(kind)
					.orElseThrow(() -> helper.assertionException("enemy " + kind + " is not loaded"));
			String voice = definition.voice().orElseThrow(() -> helper.assertionException(kind + " has no voice"));
			helper.assertTrue(SoundCatalog.speaker(voice).map(SoundCatalog.Speaker::positional).orElse(false), kind + " speaks from where it stands");
			helper.assertTrue(SoundCatalog.lines().stream().anyMatch(line -> line.speaker().equals(voice)), kind + " has lines");
		}

		helper.assertTrue(SoundCatalog.line("orderly.spotted").map(line -> line.variants() >= 3 && !line.words()).orElse(false),
				"the orderly cries out in several ways, and without words");
		helper.assertTrue(SoundCatalog.line("brute.spotted").map(line -> !line.words()).orElse(false), "the brute has no words");
		helper.assertTrue(SoundCatalog.line("announcer.white_hospital.hint").map(line -> line.words() && line.sound().isPresent()).orElse(false),
				"the announcer's line is text with a carrier");
		helper.assertValueEqual(PolnochSounds.count(), SoundCatalog.events().size()
				+ SoundCatalog.lines().stream().filter(SoundCatalog.Line::ownEvents).mapToInt(SoundCatalog.Line::variants).sum(),
				"every event of the catalog and every variant of every wordless line is one sound event");
		helper.succeed();
	}

	/**
	 * «В каждой ситуации своя звуковая картина»: the mood the round shows a player. Alone — calm. An orderly five blocks
	 * away with its back turned — tension. Spotted — a chase at once, with the accent and the orderly's shout. Gone behind
	 * a door — the chase holds a moment, then they are looked for (the accent «потеряли»). The orderly gone — calm again,
	 * with the accent «отбой».
	 */
	@GameTest(maxTicks = 2400)
	public void moodFollowsTheHunt(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "sound_mood_a");
		Round round = start(helper, List.of(player), 10001L);
		RoundSound sound = round.sound();
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicBoolean walking = new AtomicBoolean();
		AtomicInteger direction = new AtomicInteger(1);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " mood " + sound.mood(player.getUUID()) + " tension " + sound.tension(player.getUUID()) + " said "
						+ sound.spoken() + " " + describe(enemy.get(), player))
				.everyTick(() -> wobble(player, walking, direction))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 12, 15), EAST);
					since.set(round.playTicks());
				})
				.then("alone", () -> round.playTicks() >= since.get() + 10, () -> {
					helper.assertValueEqual(sound.mood(player.getUUID()), Mood.CALM, "nobody is there: calm");
					helper.assertTrue(sound.tension(player.getUUID()) < 0.01, "and no tension: " + sound.tension(player.getUUID()));
					// Five blocks away, its back to the player, who stands still in the dark.
					enemy.set(spawn(round, 17, 15, EAST));
				})
				.then("an enemy is near", () -> sound.mood(player.getUUID()) == Mood.TENSION, () -> {
					double tension = sound.tension(player.getUUID());
					helper.assertTrue(tension > 0.45 && tension < 0.65, "five blocks of sixteen: " + tension);
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "it knows nothing");
					helper.assertValueEqual(sound.cues(SoundCue.SPOTTED), 0, "nobody was spotted");
					// Now in the light, walking, and the orderly turns round.
					light(round, 12, 15);
					walking.set(true);
					enemy.get().teleport(at(round, 20, 15), WEST);
					since.set(round.playTicks());
				})
				.then("spotted", () -> sound.mood(player.getUUID()) == Mood.CHASE, () -> {
					helper.assertValueEqual(enemy.get().state(), EnemyState.CHASE, "the orderly chases");
					helper.assertValueEqual(sound.cues(SoundCue.SPOTTED), 1, "the accent «заметили», once");
					helper.assertTrue(sound.spoken().contains("orderly.spotted"), "the orderly shouted: " + sound.spoken());
					// Gone without a sound: behind the card reader door of the control room, which an orderly cannot pass.
					walking.set(false);
					place(player, at(round, 3, 27), NORTH);
					since.set(round.playTicks());
				})
				.then("still a chase a second later", () -> round.playTicks() >= since.get() + 20, () ->
						helper.assertValueEqual(sound.mood(player.getUUID()), Mood.CHASE, "out of sight for a second is still a chase"))
				.then("looked for", () -> sound.mood(player.getUUID()) == Mood.SEARCH, () -> {
					helper.assertTrue(round.playTicks() - since.get() >= 45, "not before the orderly lost sight of them for good: "
							+ (round.playTicks() - since.get()) + " ticks");
					helper.assertValueEqual(sound.cues(SoundCue.LOST), 1, "the accent «потеряли»");
					helper.assertTrue(sound.spoken().contains("orderly.lost"), "the orderly said so: " + sound.spoken());
					helper.assertValueEqual(sound.cues(SoundCue.CLEAR), 0, "nobody has given up yet");
					since.set(round.playTicks());
				})
				.then("still looked for when the target is let go", () -> enemy.get().target().isEmpty(), () -> {
					helper.assertTrue(enemy.get().state() == EnemyState.HIDING_SEARCH || enemy.get().state() == EnemyState.SEARCH, "it searches");
					since.set(round.playTicks());
				})
				.then("a second into the search", () -> round.playTicks() >= since.get() + 20, () -> {
					helper.assertValueEqual(sound.mood(player.getUUID()), Mood.SEARCH, "the search for the one it lost is still their search");
					round.enemies().remove(enemy.get());
					since.set(round.playTicks());
				})
				.then("calm again", () -> sound.mood(player.getUUID()) == Mood.CALM, () -> {
					helper.assertTrue(round.playTicks() - since.get() >= RoundSound.HOLD_SEARCH - RoundSound.MOOD_EVERY,
							"the search holds a moment before it is called off: " + (round.playTicks() - since.get()) + " ticks");
					helper.assertValueEqual(sound.cues(SoundCue.CLEAR), 1, "the accent «отбой»");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("the end of the round is heard", () -> round.state() != RoundState.PLAYING, () ->
						helper.assertValueEqual(sound.cues(SoundCue.LOSE), 1, "a round that was not won ends with the accent of a loss"))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Реплики ведущих»: the lines of the script take turns on the air — a line waits until the one before it has been
	 * said, the same line does not wait twice, a line that is not in the catalog is not said; and the trial's own lines
	 * (the intro of Полигон-0) wait behind them the same way.
	 */
	@GameTest(maxTicks = 2400)
	public void linesTakeTurnsOnTheAir(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "sound_air_a");
		Round round = start(helper, List.of(player), 10002L);
		RoundSound sound = round.sound();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger said = new AtomicInteger();
		SoundCatalog.Line first = SoundCatalog.line("announcer.white_hospital.hint").orElseThrow();
		SoundCatalog.Line second = SoundCatalog.line("pa.white_hospital.scene_announcement_1").orElseThrow();
		String intro = "polygon.polygon_0.scene_intro_speaker1";

		new Scenario(helper)
				.diagnostics(() -> round + " said " + sound.spoken() + " waiting " + sound.waiting())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(sound.waiting(), 0, "nothing has been said yet: the intro of the trial speaks seconds later");
					said.set(sound.said());
					sound.say(first.id());
					sound.say(second.id());
					sound.say(second.id());
					sound.say("announcer.no_such_line");
					helper.assertValueEqual(sound.waiting(), 2, "two lines wait for the air: the same line does not wait twice, an unknown one is dropped");
					since.set(round.playTicks());
				})
				.then("the first line is on the air", () -> sound.said() == said.get() + 1, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 2, "at once");
					helper.assertValueEqual(sound.spoken().getLast(), first.id(), "the announcer first");
					helper.assertValueEqual(sound.waiting(), 1, "the loudspeaker waits");
					since.set(round.playTicks());
				})
				.then("the second line follows the first", () -> sound.said() == said.get() + 2, () -> {
					int waited = round.playTicks() - since.get();
					int length = first.ticks().getFirst();
					helper.assertTrue(length >= 40, "the hint is a few seconds long: " + length + " ticks");
					helper.assertTrue(waited >= length && waited <= length + 40, "when the first has been said (" + length + " ticks), took " + waited);
					helper.assertValueEqual(sound.spoken().getLast(), second.id(), "then the loudspeaker");
					since.set(round.playTicks());
				})
				.then("the trial's own line follows them", () -> sound.spoken().contains(intro), () -> {
					int waited = round.playTicks() - since.get();
					int length = second.ticks().getFirst();
					List<String> spoken = sound.spoken();
					helper.assertTrue(waited >= length, "not before the loudspeaker has finished (" + length + " ticks): " + waited);
					helper.assertTrue(spoken.indexOf(first.id()) < spoken.indexOf(second.id()) && spoken.indexOf(second.id()) < spoken.indexOf(intro),
							"in the order they were asked for: " + spoken);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Позиционные реплики врагов»: an orderly that hears a noise says so, and the player who made it gets the accent
	 * «услышали» and is in tension while the orderly looks into it; finding nothing, it gives up aloud, and back on its
	 * post it mutters to itself when someone is near enough to hear.
	 */
	@GameTest(maxTicks = 2400)
	public void enemiesSayWhatTheyDo(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "sound_voice_a");
		Round round = start(helper, List.of(player), 10005L);
		RoundSound sound = round.sound();
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger said = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " said " + sound.spoken() + " mood " + sound.mood(player.getUUID()) + " " + describe(enemy.get(), player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					// Out of the way, out of sight: in the control room behind its card reader door, which an orderly cannot
					// pass — thirteen blocks from the orderly's post, far from where the noise will be.
					place(player, at(round, 3, 27), NORTH);
					enemy.set(spawn(round, 8, 15, WEST));
					said.set(sound.said());
					since.set(round.playTicks());
				})
				.then("settled", () -> round.playTicks() >= since.get() + 5, () -> {
					helper.assertValueEqual(sound.said(), said.get(), "nothing to say yet");
					round.noise(at(round, 20, 15).add(0, 0.5, 0), NoiseKind.THROWN, 20.0, Optional.of(player.getUUID()));
					since.set(round.playTicks());
				})
				.then("it heard", () -> enemy.get().state() == EnemyState.ALERT || enemy.get().state() == EnemyState.INVESTIGATE, () -> {
				})
				.then("and said so", () -> sound.spoken().contains("orderly.alert") || sound.spoken().contains("orderly.investigate"), () -> {
					helper.assertTrue(sound.said() > said.get(), "a line was said");
					helper.assertValueEqual(sound.cues(SoundCue.HEARD), 1, "whoever made the noise is told they were heard");
					helper.assertTrue(!sound.mood(player.getUUID()).hunted(), "heard is not hunted: " + sound.mood(player.getUUID()));
				})
				.then("in tension while it looks into it", () -> sound.mood(player.getUUID()) == Mood.TENSION, () ->
						helper.assertTrue(sound.tension(player.getUUID()) >= RoundSound.SUSPECT_TENSION - 0.01,
								"an enemy looks into what the player did: " + sound.tension(player.getUUID())))
				.then("it gives up aloud", () -> sound.spoken().contains("orderly.give_up"), () -> {
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "back to its post");
					helper.assertValueEqual(round.enemies().detections(), 0, "nobody was seen");
					helper.assertValueEqual(sound.cues(SoundCue.HEARD), 1, "one noise, one accent");
					helper.assertValueEqual(sound.cues(SoundCue.SPOTTED), 0, "and nobody was spotted");
				})
				.then("it mutters on its post", () -> sound.spoken().contains("orderly.idle"), () -> {
					helper.assertTrue(player.position().distanceTo(enemy.get().mob().position()) <= SoundCatalog.speaker("orderly").orElseThrow().reach(),
							"the player is near enough to hear it");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Микрофон как источник шума»: the loudness a client measured is a voice noise at the player — the louder, the
	 * farther (4 to 24 blocks), no more often than the round takes it — and «голос в чате действительно привлекает
	 * врагов»: an orderly ten blocks away, its back turned, comes to look. Silence makes no noise, and neither does the
	 * microphone of an unconscious player.
	 */
	@GameTest(maxTicks = 2400)
	public void microphoneIsAVoice(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "sound_mic_a");
		Round round = start(helper, List.of(player), 10003L);
		RoundSound sound = round.sound();
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " mic noises " + sound.micNoises() + " " + describe(enemy.get(), player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 10, 15), EAST);
					since.set(round.playTicks());
				})
				.then("settled", () -> round.playTicks() >= since.get() + 8, () -> {
					long before = round.noiseCount();
					sound.micLevel(player, 0.0F);
					helper.assertValueEqual(round.noiseCount(), before, "silence is no noise");
					sound.micLevel(player, 1.0F);
					List<Noise> made = round.noisesSince(before);
					helper.assertValueEqual(made.size(), 1, "a shout is a noise");
					helper.assertValueEqual(made.getFirst().kind(), NoiseKind.VOICE, "of the voice");
					helper.assertTrue(Math.abs(made.getFirst().radius() - round.balance().noiseRadius().voiceMax()) < 1e-6, "as far as a voice carries: "
							+ made.getFirst().radius());
					helper.assertTrue(made.getFirst().source().filter(player.getUUID()::equals).isPresent(), "the player's own");
					sound.micLevel(player, 1.0F);
					helper.assertValueEqual(round.noiseCount(), before + 1, "not twice in the same moment");
					since.set(round.playTicks());
				})
				.then("a moment later", () -> round.playTicks() >= since.get() + RoundSound.MIC_EVERY + 1, () -> {
					long before = round.noiseCount();
					sound.micLevel(player, 0.25F);
					List<Noise> made = round.noisesSince(before);
					helper.assertValueEqual(made.size(), 1, "the next word is heard again");
					double quiet = round.balance().noiseRadius().voiceMin() + 0.25 * (round.balance().noiseRadius().voiceMax() - round.balance().noiseRadius().voiceMin());
					helper.assertTrue(Math.abs(made.getFirst().radius() - quiet) < 1e-6, "a quiet word carries less: " + made.getFirst().radius());
					helper.assertValueEqual(sound.micNoises(), 2, "two voice noises so far");

					// An orderly ten blocks away looks the other way; the player talks.
					enemy.set(spawn(round, 20, 15, EAST));
					noises.set(sound.micNoises());
					since.set(round.playTicks());
				})
				.then("it stands on its post", () -> round.playTicks() >= since.get() + 20, () -> {
					helper.assertValueEqual(enemy.get().state(), EnemyState.PATROL, "nobody made a sound");
					since.set(round.playTicks());
				})
				.then("the player talks", () -> {
					// What a client sends while its player speaks: the loudness, a few times a second.
					sound.micLevel(player, 0.8F);
					return enemy.get().state() == EnemyState.ALERT || enemy.get().state() == EnemyState.INVESTIGATE || enemy.get().state() == EnemyState.CHASE;
				}, () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 60, "it hears a voice within seconds: " + (round.playTicks() - since.get()) + " ticks");
					helper.assertTrue(sound.micNoises() > noises.get(), "the voice made its noises");
					helper.assertTrue(enemy.get().interest().map(point -> point.distanceTo(player.getEyePosition()) < 2.0).orElse(false)
							|| enemy.get().state() == EnemyState.CHASE, "it turns to where the voice is: " + enemy.get().interest());

					// Unconscious, a player is not heard.
					round.enemies().remove(enemy.get());
					player.hurtServer(round.level(), player.damageSources().generic(), 1000.0F);
				})
				.then("unconscious", () -> sound.mood(player.getUUID()) == Mood.DOWNED, () -> {
					helper.assertValueEqual(sound.cues(SoundCue.DOWN), 1, "the accent of going down");
					long before = round.noiseCount();
					sound.micLevel(player, 1.0F);
					helper.assertValueEqual(round.noiseCount(), before, "the unconscious make no voice");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Портальный звук»: how a sound gets to a listener over the rooms of the block, as the clients carry it. In the same
	 * room it comes straight. Into the corridor it comes through the doorway — a longer way than the straight line, from
	 * the door, unmuffled while the door is open; a closed door costs it its price and muffles it. A sound too quiet for
	 * the way is not heard at all. Off the rooms a sound goes straight, and a wall costs it. The round tells its clients
	 * the map, where it stands and these prices.
	 */
	@GameTest(environment = BlockGameTests.ENVIRONMENT, maxTicks = 600)
	public void soundComesThroughDoorways(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "sound_portal_a");
		Round round = SliceGameTests.start(helper, BlockGameTests.BLOCK, List.of(player), RoundOptions.instant(10004L));

		new Scenario(helper)
				.diagnostics(round::toString)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					ServerLevel level = round.level();
					RoomGraph.Placed rooms = round.rooms().orElseThrow();
					double doorCost = round.balance().stealth().doorCost();
					double wallCost = round.balance().stealth().wallCost();
					AcousticsPayload payload = round.sound().acoustics();
					helper.assertValueEqual(payload.map(), BlockGameTests.BLOCK.toString(), "the client is told the map");
					helper.assertValueEqual(payload.origin(), rooms.origin(), "where it stands");
					helper.assertTrue(Math.abs(payload.doorCost() - doorCost) < 1e-6 && Math.abs(payload.wallCost() - wallCost) < 1e-6,
							"and what a door and a wall cost a sound");

					// A sound in the cloakroom, two blocks from its door; listeners in the cloakroom and in the corridor outside.
					BlockPos door = round.toWorld(new BlockPos(15, WhiteBlock.GROUND_Y, 13));
					Vec3 source = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(17, WhiteBlock.GROUND_Y, 10))).add(0, 1.0, 0);
					Vec3 inside = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(20, WhiteBlock.GROUND_Y, 6))).add(0, 1.6, 0);
					Vec3 outside = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(19, WhiteBlock.GROUND_Y, 15))).add(0, 1.6, 0);
					helper.assertValueEqual(Doors.opening(level, door), Optional.of(DoorOpening.CLOSED), "the cloakroom door is shut");

					RoomSound.Arrival same = RoomSound.over(level, rooms, source, 24.0, doorCost, wallCost).orElseThrow().arrival(inside);
					helper.assertTrue(same.reaches() && same.portals() == 0 && same.blocked() == 0.0, "in the same room a sound comes straight: " + same);
					helper.assertTrue(Math.abs(same.cost() - source.distanceTo(inside)) < 1e-6, "as far as it is: " + same);
					helper.assertTrue(same.from().distanceTo(source) < 1e-6, "from where it is: " + same);

					RoomSound.Arrival shut = RoomSound.over(level, rooms, source, 24.0, doorCost, wallCost).orElseThrow().arrival(outside);
					Doors.set(level, door, DoorOpening.OPEN);
					RoomSound.Arrival open = RoomSound.over(level, rooms, source, 24.0, doorCost, wallCost).orElseThrow().arrival(outside);
					double straight = source.distanceTo(outside);
					helper.assertTrue(open.reaches() && open.portals() == 1, "into the corridor it comes through the doorway: " + open);
					helper.assertTrue(open.blocked() == 0.0, "an open door does not muffle: " + open);
					helper.assertTrue(open.cost() > straight + 1.0 && open.cost() < straight + wallCost, "a longer way than the straight line, shorter than "
							+ "through the wall: " + open.cost() + " against " + straight);
					helper.assertTrue(Math.hypot(open.from().x - (door.getX() + 0.5), open.from().z - (door.getZ() + 0.5)) < 0.1,
							"it is heard from the door: " + open.from());
					helper.assertTrue(shut.reaches() && shut.portals() == 1, "a closed door still lets it through: " + shut);
					helper.assertTrue(Math.abs(shut.blocked() - doorCost) < 1e-6 && Math.abs(shut.cost() - open.cost() - doorCost) < 1e-6,
							"for the price of a door: " + shut + " against " + open);

					RoomSound.Arrival quiet = RoomSound.over(level, rooms, source, 6.0, doorCost, wallCost).orElseThrow().arrival(outside);
					helper.assertTrue(!quiet.reaches(), "a sound too quiet for the way is not heard: " + quiet);

					// Off the rooms: the line itself, and what the wall on it costs.
					RoomSound.Arrival line = RoomSound.straight(level, source, outside, 24.0, doorCost, wallCost);
					helper.assertTrue(line.reaches() && line.portals() == 0 && line.blocked() >= wallCost - 1e-6, "straight through the wall: " + line);
					helper.assertTrue(Math.abs(line.cost() - straight - line.blocked()) < 1e-6, "the line and the wall: " + line);
					Polnoch.LOGGER.info("Sound through the cloakroom door of {}: {} blocks of way open, {} shut ({} straight, {} through the wall)",
							BlockGameTests.BLOCK, open.cost(), shut.cost(), straight, line.cost());
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers ----------------------------------------------------------------------------------------

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, long seed) {
		TrialManager manager = TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));

		try {
			return manager.start(PolygonZero.ID, players, RoundOptions.instant(seed));
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + PolygonZero.ID + ": " + e.getMessage());
		}
	}

	/** An orderly at map column (x, z) of Полигон-0, looking along {@code yaw}, on its post. */
	private static EnemyBrain spawn(Round round, int x, int z, float yaw) {
		List<BlockPos> route = new ArrayList<>();
		return round.enemies().spawn(EnemyDefinition.ORDERLY, route, at(round, x, z), yaw).orElseThrow(() -> new IllegalStateException("the orderly did not appear"));
	}

	private static void place(ServerPlayer player, Vec3 pos, float yaw) {
		player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
	}

	/** A light of 15 in the block at map column (x, z). */
	private static void light(Round round, int x, int z) {
		round.level().setBlockAndUpdate(round.toWorld(new BlockPos(x, 1, z)), Blocks.LIGHT.defaultBlockState());
	}

	/** Back and forth on the spot, a little each tick: walking, never far. */
	private static void wobble(ServerPlayer player, AtomicBoolean walking, AtomicInteger direction) {
		if (walking.get()) {
			direction.set(-direction.get());
			player.setOnGround(true);
			player.setPos(player.getX() + 0.05 * direction.get(), player.getY(), player.getZ());
		}
	}

	private static String describe(EnemyBrain brain, ServerPlayer player) {
		if (brain == null) {
			return "(no enemy)";
		}

		return brain.state() + "/" + brain.activity() + " at " + brain.mob().position() + " aware " + brain.awareness(player.getUUID()) + " target "
				+ brain.target() + " interest " + brain.interest();
	}

	/** Where a player stands on the floor of Полигон-0 at map column (x, z). */
	private static Vec3 at(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}
}
