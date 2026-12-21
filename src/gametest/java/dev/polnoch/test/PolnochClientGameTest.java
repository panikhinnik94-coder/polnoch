package dev.polnoch.test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.Motion;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.atmosphere.ClientAtmosphere;
import dev.polnoch.client.atmosphere.ClientZone;
import dev.polnoch.client.atmosphere.LampFlicker;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.broadcast.ClientBroadcast;
import dev.polnoch.client.editor.ClientMapEditor;
import dev.polnoch.client.enemy.ClientEnemies;
import dev.polnoch.client.enemy.EnemyAnimations;
import dev.polnoch.client.fx.Clouding;
import dev.polnoch.client.fx.FxParams;
import dev.polnoch.client.fx.FxSettings;
import dev.polnoch.client.fx.FxSettingsScreen;
import dev.polnoch.client.fx.ScreenEffects;
import dev.polnoch.client.fx.Shake;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.gear.LoadoutScreen;
import dev.polnoch.client.hud.ObjectiveGlowHud;
import dev.polnoch.client.hud.PingHud;
import dev.polnoch.client.hud.ResultsHud;
import dev.polnoch.client.hud.TrialHud;
import dev.polnoch.client.hud.VanillaHud;
import dev.polnoch.client.light.ClientLights;
import dev.polnoch.client.lobby.ClientLobby;
import dev.polnoch.client.lobby.LobbyScreen;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.results.ResultsScreen;
import dev.polnoch.client.sound.ClientAcoustics;
import dev.polnoch.client.sound.ClientSound;
import dev.polnoch.client.sound.ClientVoice;
import dev.polnoch.client.sound.MicInput;
import dev.polnoch.client.sound.MusicDirector;
import dev.polnoch.client.sound.SoundHud;
import dev.polnoch.client.sound.SoundSettings;
import dev.polnoch.client.sound.SoundSettingsScreen;
import dev.polnoch.client.sound.StateSounds;
import dev.polnoch.client.stealth.ClientSilence;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.client.ui.InterfaceSettingsScreen;
import dev.polnoch.client.ui.Notices;
import dev.polnoch.client.ui.SettingsScreen;
import dev.polnoch.client.ui.UiSettings;
import dev.polnoch.data.ContentManager;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.editor.EditSession;
import dev.polnoch.editor.MapEditor;
import dev.polnoch.enemy.EnemyActivity;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.gear.Loadout;
import dev.polnoch.gear.Loot;
import dev.polnoch.gear.LootContainerBlock;
import dev.polnoch.gear.StrongboxBlock;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.map.MapPackage;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.map.WhiteAnnex;
import dev.polnoch.map.WhiteBlock;
import dev.polnoch.map.RustFoundry;
import dev.polnoch.map.SilenceArchive;
import dev.polnoch.map.WhiteHospital;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LobbyStatePayload;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.objective.TaskRuntime;
import dev.polnoch.player.Habit;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.sound.Mood;
import dev.polnoch.sound.Sfx;
import dev.polnoch.sound.SoundCue;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.StealthState;
import dev.polnoch.trap.TrapKind;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundSound;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.instance.InstancePool;

/**
 * Client test: a real client creates a world, plays a trial round and joins a dedicated server with the mod.
 * It checks the network layer end to end (protocol handshake, server → client payloads), the commands,
 * content reload, the registry, a trial from start to return (with a real right click on an objective),
 * the body of stage 2 with real keys (doors, vault, crawl, helping a teammate up, getting up, team marks)
 * and leaving and rejoining a dedicated server mid-round; screenshots are taken for review.
 *
 * <p>Screenshots land in {@code <run dir>/screenshots/polnoch-<variant>-*.png}; the variant
 * ({@code -Dpolnoch.test.variant}) tells apart the plain production run and the run with
 * every mod of the .mrpack.
 */
@SuppressWarnings("UnstableApiUsage")
public class PolnochClientGameTest implements FabricClientGameTest {
	private static final int TIMEOUT_TICKS = 20 * 30;
	private static final String TRIAL = "polnoch:polygon_0";
	/** The test teammate of the stage 2 part (a server-side test player). */
	private static final String TEAMMATE = "Teammate";

	@Override
	public void runTest(ClientGameTestContext context) {
		String variant = System.getProperty("polnoch.test.variant", "dev");

		// Stage 9: the effects as a new player has them, whatever an earlier run left in the config folder. No lamp is
		// faulty outside the part that tests them: a lamp out at the moment of a screenshot would make the frame differ
		// from its reference by chance.
		// Stage 10: the sound as a new player has it too. The subtitles are off outside the part that tests them: a line of
		// the announcer on the screen at the moment of a screenshot would make the frame differ from its reference by chance.
		// Stage 11: the interface as a new player has it too. The tutorial hints are off outside the part that tests them: a
		// card of a hint at the moment of a screenshot would make the frame differ from its reference by chance.
		context.runOnClient(client -> {
			FxSettings.reset();
			LampFlicker.forceShare(0.0F);
			SoundSettings.reset();
			SoundSettings.setSubtitles(false);
			SoundHud.setOverlay(false);
			UiSettings.reset();
			UiSettings.setHints(false);
		});

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			waitForWorld(context, world.getConnection(), variant);

			world.getServer().runCommand("polnoch debug on");
			context.waitFor(client -> ClientDebugState.isEnabled(), TIMEOUT_TICKS);

			world.getServer().runCommand("give @a polnoch:debug_marker");
			context.waitFor(client -> client.player != null && client.player.getMainHandItem().is(PolnochItems.DEBUG_MARKER), TIMEOUT_TICKS);
			context.waitTicks(10);
			context.takeScreenshot("polnoch-" + variant + "-world");

			int reloads = ContentManager.reloadCount();
			world.getServer().runCommand("polnoch reload");
			context.waitFor(client -> ContentManager.reloadCount() > reloads, TIMEOUT_TICKS);

			if (!ContentManager.lastReport().problems().isEmpty()) {
				throw new AssertionError("content errors after /polnoch reload: " + ContentManager.lastReport().problems());
			}

			world.getServer().runCommand("polnoch debug off");
			context.waitFor(client -> !ClientDebugState.isEnabled(), TIMEOUT_TICKS);

			playTrial(context, world.getServer(), world.getConnection(), variant);
			playBody(context, world.getServer(), world.getConnection(), variant);
			playStealth(context, world.getServer(), world.getConnection(), variant);
			playEnemies(context, world.getServer(), world.getConnection(), variant);
			playGear(context, world.getServer(), world.getConnection(), variant);
			playSlice(context, world.getServer(), world.getConnection(), variant);
			playHospital(context, world.getServer(), world.getConnection(), variant);
			playFoundry(context, world.getServer(), world.getConnection(), variant);
			playArchive(context, world.getServer(), world.getConnection(), variant);
			playSampleRooms(context, world.getServer(), world.getConnection(), variant);

			// Stage 24, part 3: the gallery of every type of place — once, in the run of the mod alone.
			if (variant.equals("prod")) {
				playGallery(context, world.getServer(), world.getConnection(), variant);
			}

			playAtmosphere(context, world.getServer(), world.getConnection(), variant);
			playSound(context, world.getServer(), world.getConnection(), variant);
			playMenagerie(context, world.getServer(), world.getConnection(), variant);
			playTurntable(context, world.getServer(), world.getConnection(), variant);
			playEditor(context, world.getServer(), world.getConnection(), variant);
			playInterface(context, world.getServer(), world.getConnection(), variant);
			playRussian(context, world.getServer(), world.getConnection(), variant);
		}

		// The pack run turns this off: the test's dedicated server runs inside the client JVM with every client mod
		// loaded, and e4mc 6.2.3 crashes a dedicated 26.x server on player join (see docs/ARCHITECTURE.md).
		if (Boolean.parseBoolean(System.getProperty("polnoch.test.dedicatedServer", "true"))) {
			acceptEulaIfAllowed();

			try (TestDedicatedServerContext server = context.worldBuilder().createServer()) {
				try (TestDedicatedServerConnection connection = server.connect()) {
					// Being in the world means the server accepted our network protocol version.
					waitForWorld(context, connection, variant);

					server.runCommand("polnoch debug on");
					context.waitFor(client -> ClientDebugState.isEnabled(), TIMEOUT_TICKS);
					context.waitTicks(10);
					context.takeScreenshot("polnoch-" + variant + "-dedicated-server");
					server.runCommand("polnoch debug off");
					context.waitFor(client -> !ClientDebugState.isEnabled(), TIMEOUT_TICKS);

					server.runCommand("give @a minecraft:emerald 3");
					context.waitFor(client -> count(client, Items.EMERALD) == 3, TIMEOUT_TICKS);
					server.runCommand("polnoch trial start " + TRIAL + " @a 7 no_enemies");
					context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
					enterInstance(context, server);
					waitForWorld(context, connection, variant);
				}

				// Disconnected mid-round: the round goes on and waits for the player.
				server.waitFor(TrialClientChecks::roundMissesAPlayer, TIMEOUT_TICKS);

				try (TestDedicatedServerConnection connection = server.connect()) {
					context.waitFor(client -> inInstance(client) && ClientTrialState.inRound(), TIMEOUT_TICKS);
					waitForWorld(context, connection, variant);
					context.waitTicks(20);
					context.takeScreenshot("polnoch-" + variant + "-trial-rejoined");

					server.runCommand("polnoch trial finish");
					returnHome(context, server);
					context.waitFor(client -> count(client, Items.EMERALD) == 3, TIMEOUT_TICKS);
				}
			}
		}

		Polnoch.LOGGER.info("Polnoch client gametest passed (variant {})", variant);
	}

	/**
	 * A round of Полигон-0 in singleplayer: start, a real right click on a fuse, the results, the way back
	 * with the things the player had.
	 */
	private static void playTrial(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		server.runCommand("clear @a");
		server.runCommand("give @a minecraft:diamond 5");
		context.waitFor(client -> count(client, Items.DIAMOND) == 5, TIMEOUT_TICKS);

		// The command from the roadmap: the short id means polnoch:polygon_0.
		server.runCommand("polnoch trial start polygon_0 @a 20261205 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitTicks(60);
		context.takeScreenshot("polnoch-" + variant + "-trial-start");

		// Walk up to the first fuse, look at it and right-click it, as a player does.
		TrialClientChecks.Spot spot = server.computeOnServer(TrialClientChecks::fuseSpot);
		server.runCommand("execute in " + spot.dimension() + " run tp @a " + (spot.feet().getX() + 0.5) + " " + spot.feet().getY() + " "
				+ (spot.feet().getZ() + 0.5) + " 0 0");
		context.waitTicks(10);
		context.getInput().lookAt(spot.target());
		context.waitTicks(5);
		// v0.5.1: the fuse lies as a task item of the Institute (its picture in the red stencil, the tag) in its glow; the
		// briefing in the chat would cover it, so the chat is hidden for the frame.
		context.waitFor(client -> ObjectiveGlowHud.shown() > 0, TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		context.waitTicks(2);
		context.takeScreenshot("polnoch-" + variant + "-trial-task-item");
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> TrialClientChecks.progress(s, "fuses") >= 1, TIMEOUT_TICKS);
		context.waitFor(client -> count(client, PolnochItems.FUSE) == 1, TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-trial-pickup");

		server.runCommand("polnoch trial finish");
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.RESULTS.ordinal(), TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-trial-results");

		returnHome(context, server);
		waitForWorld(context, connection, variant);

		if (context.computeOnClient(client -> count(client, Items.DIAMOND)) != 5) {
			throw new AssertionError("the diamonds did not come back after the trial");
		}

		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-trial-returned");
	}

	/**
	 * Stage 2 on Полигон-0 with real input, as the roadmap asks: open and slam a door, vault the barricade, crawl
	 * through the duct, help an unconscious teammate up, fall unconscious and get up, put a team mark, carry the crate
	 * with the teammate at a walk. The teammate is a test player of the integrated server (no client): what it does is
	 * done by commands. Screenshots are taken of each, some in third person to see the poses.
	 */
	private static void playBody(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runOnServer(s -> {
			TestPlayers.join(s, TEAMMATE);
		});
		server.runCommand("polnoch trial start polygon_0 @a 20261206 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		// Chat and the intro title would cover the hints and the ring on the screenshots.
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		context.waitTicks(20);

		// A door: a click pushes it open with a bang, a click slams it, holding opens it slowly through «ajar».
		TrialClientChecks.Spot door = server.computeOnServer(s -> BodyClientChecks.doorSpot(s, "door_storage"));
		teleport(server, door.dimension(), Vec3.atBottomCenterOf(door.feet()), 180.0F, 0.0F);
		context.waitTicks(10);
		context.getInput().lookAt(door.target());
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> BodyClientChecks.opening(s, "door_storage") == DoorOpening.OPEN, TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-body-door-pushed");
		// The open door stands at the side of the doorway (hinge on the left, facing south: the east edge).
		lookAt(context, new Vec3(door.target().getX() + 0.9, door.target().getY() + 0.4, door.target().getZ() + 0.5));
		context.waitTicks(5);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> BodyClientChecks.opening(s, "door_storage") == DoorOpening.CLOSED, TIMEOUT_TICKS);
		context.getInput().lookAt(door.target());
		context.waitTicks(5);
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> BodyClientChecks.opening(s, "door_storage") == DoorOpening.AJAR, TIMEOUT_TICKS);
		// The block update reaches the client a tick later: picture the door once the client has it ajar.
		BlockPos doorLower = door.target().below();
		context.waitFor(client -> client.level.getBlockState(doorLower).getBlock() instanceof InstituteDoorBlock
				&& client.level.getBlockState(doorLower).getValue(InstituteDoorBlock.AJAR), TIMEOUT_TICKS);
		context.takeScreenshot("polnoch-" + variant + "-body-door-ajar");
		server.waitFor(s -> BodyClientChecks.opening(s, "door_storage") == DoorOpening.OPEN, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(10);

		// The barricade: walk into it and jump.
		Vec3 barricade = server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.BARRIER_X - 1, 14));
		String dimension = door.dimension();
		teleport(server, dimension, barricade, -90.0F, 10.0F);
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(2);
		// Jumping reads the held key (a press shorter than a tick is never seen by the movement).
		context.getInput().holdKeyFor(options -> options.keyJump, 2);
		context.waitFor(client -> ClientBody.get().motion() == Motion.VAULT || client.player.getX() > barricade.x + 1.5, TIMEOUT_TICKS);
		context.takeScreenshot("polnoch-" + variant + "-body-vault");
		context.waitFor(client -> ClientBody.get().motion() == Motion.NONE && client.player.onGround(), TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUp);
		context.waitTicks(10);
		Vec3 landed = context.computeOnClient(client -> client.player.position());

		if (landed.x < barricade.x + 1.5) {
			throw new AssertionError("the vault did not get over the barricade: from " + barricade + " to " + landed);
		}

		if (server.computeOnServer(s -> BodyClientChecks.position(s, me)).distanceTo(landed) > 0.5) {
			throw new AssertionError("the server does not agree where the vault ended: client " + landed);
		}

		// The duct: crouch and walk into it, crawl through, get up behind it. Seen from behind (third person).
		Vec3 duct = server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.BARRIER_X - 1, 16));
		teleport(server, dimension, duct, -90.0F, 10.0F);
		context.waitTicks(10);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.getInput().holdKey(options -> options.keyShift);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitFor(client -> ClientBody.get().motion() == Motion.PRONE, TIMEOUT_TICKS);
		context.waitTicks(8);
		context.takeScreenshot("polnoch-" + variant + "-body-crawl");
		context.waitFor(client -> client.player.getX() > duct.x + 2.2, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUp);
		context.getInput().releaseKey(options -> options.keyShift);
		context.waitFor(client -> ClientBody.get().motion() == Motion.NONE && client.player.getPose() == Pose.STANDING, TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(10);

		// A slide: run along the corridor and crouch.
		Vec3 run = server.computeOnServer(s -> BodyClientChecks.feet(s, 4, 15));
		teleport(server, dimension, run, -90.0F, 5.0F);
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keySprint);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitFor(client -> client.player.isSprinting(), TIMEOUT_TICKS);
		context.waitTicks(5);
		context.getInput().holdKeyFor(options -> options.keyShift, 2);
		context.waitFor(client -> ClientBody.get().motion() == Motion.SLIDE, TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		context.waitTicks(4);
		context.takeScreenshot("polnoch-" + variant + "-body-slide");
		context.getInput().releaseKey(options -> options.keyUp);
		context.getInput().releaseKey(options -> options.keySprint);
		context.waitFor(client -> ClientBody.get().motion() == Motion.NONE, TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
		context.waitTicks(10);
		Vec3 slid = context.computeOnClient(client -> client.player.position());

		if (server.computeOnServer(s -> BodyClientChecks.position(s, me)).distanceTo(slid) > 0.5) {
			throw new AssertionError("the server does not agree where the slide ended: client " + slid);
		}

		// An unconscious teammate: look at them and hold the button until they are up.
		server.runCommand("polnoch trial role " + TEAMMATE + " downed");
		server.waitFor(s -> BodyClientChecks.role(s, TEAMMATE) == PlayerRole.DOWNED, TIMEOUT_TICKS);
		Vec3 teammate = server.computeOnServer(s -> BodyClientChecks.position(s, TEAMMATE));
		Vec3 beside = teammate.add(1.6, 0.0, 0.0);
		teleport(server, dimension, beside, 90.0F, 40.0F);
		context.waitFor(PolnochClientGameTest::teammateSeen, TIMEOUT_TICKS);
		context.waitTicks(10);
		lookAtTeammate(context);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-body-teammate-down");
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> BodyClientChecks.reviveProgress(s, TEAMMATE) > 300, TIMEOUT_TICKS);
		context.takeScreenshot("polnoch-" + variant + "-body-reviving");
		server.waitFor(s -> BodyClientChecks.role(s, TEAMMATE) == PlayerRole.BADLY_WOUNDED, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(10);

		// A team mark on the floor ahead.
		context.getInput().lookAt(-90.0F, 30.0F);
		context.waitTicks(2);
		context.getInput().pressKey(ClientPings.key());
		context.waitFor(client -> !ClientPings.marks().isEmpty(), TIMEOUT_TICKS);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-body-mark");

		// Unconscious ourselves: the screen darkens; «Стальной хребет» gets us up by holding the button.
		server.runCommand("polnoch trial habit " + me + " steel_spine on");
		server.runCommand("polnoch trial role " + me + " downed");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::downed).orElse(false), TIMEOUT_TICKS);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-body-downed");
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> BodyClientChecks.role(s, me) == PlayerRole.BADLY_WOUNDED, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-body-limp");

		// The crate, lifted together with the teammate, is carried at a walk. Jumping along used to make it faster (in
		// the air slowness does not count): now the jump and sprint keys change nothing while carrying.
		server.runCommand("polnoch trial next_stage");
		server.runCommand("title @a clear");
		TrialClientChecks.Spot crate = server.computeOnServer(BodyClientChecks::crateSpot);
		teleport(server, crate.dimension(), Vec3.atBottomCenterOf(crate.feet()), -90.0F, 0.0F);
		server.runOnServer(BodyClientChecks::teammateGrabsCrate);
		context.waitTicks(10);
		context.getInput().lookAt(crate.target());
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> BodyClientChecks.carrying(s, me), TIMEOUT_TICKS);
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::burdened).orElse(false), TIMEOUT_TICKS);

		if (context.computeOnClient(client -> client.gui.screen() != null)) {
			throw new AssertionError("lifting the crate opened a screen");
		}

		context.getInput().lookAt(-90.0F, 0.0F);
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(10);
		double walking = carrySpeed(context, 15);
		context.getInput().holdKey(options -> options.keySprint);
		context.getInput().holdKey(options -> options.keyJump);
		context.waitTicks(5);
		double jumping = carrySpeed(context, 15);
		context.getInput().releaseKey(options -> options.keyJump);
		context.getInput().releaseKey(options -> options.keySprint);
		context.getInput().releaseKey(options -> options.keyUp);
		context.waitTicks(10);

		String speeds = String.format(Locale.ROOT, "%.3f blocks a tick walking, %.3f with jump and sprint held", walking, jumping);

		if (walking < 0.03 || jumping > walking * 1.15 + 0.003) {
			throw new AssertionError("carrying the crate: " + speeds);
		}

		Polnoch.LOGGER.info("Carrying the crate ({}): {}, never off the ground, no sprint", variant, speeds);

		if (!server.computeOnServer(s -> BodyClientChecks.carrying(s, me))) {
			throw new AssertionError("the crate fell while it was carried at a walk");
		}

		Vec3 carried = context.computeOnClient(client -> client.player.position());

		if (server.computeOnServer(s -> BodyClientChecks.position(s, me)).distanceTo(carried) > 0.5) {
			throw new AssertionError("the server does not agree where the carrier is: client " + carried);
		}

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
	}

	/**
	 * Stage 3 on Полигон-0 with real input: the eye of visibility in the light and in the dark, getting into a locker
	 * by holding the use button (the view through its louvres), holding the breath with the B key while a creature is
	 * near (the heart beats), bursting out with a click, the stealth debug overlay with the teammate in view, and a
	 * bottle thrown with a right click that shatters into broken glass. Screenshots of each.
	 */
	private static void playStealth(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runOnServer(s -> {
			TestPlayers.join(s, TEAMMATE);
		});
		server.runCommand("polnoch trial start polygon_0 @a 20261207 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		context.waitTicks(20);
		String dimension = server.computeOnServer(StealthClientChecks::dimension);

		// In the lit spawn room, looking at the lockers: the eye is open.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 6, 6)), 180.0F, 10.0F);
		context.waitTicks(25);
		context.takeScreenshot("polnoch-" + variant + "-stealth-light");
		int lit = context.computeOnClient(client -> ClientStealth.state(client.player).visibility());

		// Into a locker: aim at it and hold the use button.
		TrialClientChecks.Spot locker = server.computeOnServer(StealthClientChecks::lockerSpot);
		teleport(server, dimension, Vec3.atBottomCenterOf(locker.feet()), 180.0F, 0.0F);
		context.waitTicks(10);
		context.getInput().lookAt(locker.target());
		context.waitTicks(5);
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.hiding(s, me) == HidingKind.LOCKER, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitFor(client -> ClientStealth.hiding(client.player) == HidingKind.LOCKER, TIMEOUT_TICKS);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-stealth-locker");
		int hidden = context.computeOnClient(client -> ClientStealth.state(client.player).visibility());

		if (hidden > 20 || hidden >= lit) {
			throw new AssertionError("visibility in the locker must be at most 20 %: " + hidden + " % (in the room " + lit + " %)");
		}

		// Keys do not move a player shut in.
		Vec3 inside = context.computeOnClient(client -> client.player.position());
		context.getInput().holdKeyFor(options -> options.keyLeft, 10);
		context.waitTicks(5);

		if (context.computeOnClient(client -> client.player.position()).distanceTo(inside) > 0.05) {
			throw new AssertionError("a player shut in a locker walked: from " + inside);
		}

		// A creature near the locker: hold the breath, the heart beats.
		server.runOnServer(StealthClientChecks::creatureNearLocker);
		int beats = context.computeOnClient(client -> ClientStealth.beats());
		context.getInput().holdKey(ClientStealth.breathKey());
		context.waitFor(client -> ClientStealth.state(client.player).holding() && ClientStealth.beats() > beats + 1, TIMEOUT_TICKS);
		context.waitTicks(2);
		context.takeScreenshot("polnoch-" + variant + "-stealth-heartbeat");
		context.getInput().releaseKey(ClientStealth.breathKey());
		server.runOnServer(StealthClientChecks::removeCreatures);

		// A click bursts out with a bang.
		long before = server.computeOnServer(StealthClientChecks::noiseCount);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.hiding(s, me) == HidingKind.NONE, TIMEOUT_TICKS);

		if (!server.computeOnServer(s -> StealthClientChecks.made(s, before, NoiseKind.DOOR_SLAM))) {
			throw new AssertionError("bursting out of the locker made no slam");
		}

		context.waitFor(client -> ClientStealth.hiding(client.player) == HidingKind.NONE, TIMEOUT_TICKS);
		context.waitTicks(10);

		// The debug overlay: the teammate in the corridor ahead, our own steps marked.
		server.runOnServer(StealthClientChecks::teammateInCorridor);
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 13, 15)), -90.0F, 5.0F);
		server.runCommand("polnoch debug on");
		context.waitFor(client -> ClientDebugState.isEnabled(), TIMEOUT_TICKS);
		context.getInput().holdKeyFor(options -> options.keyUp, 12);
		context.waitFor(client -> ClientStealth.debugPlayers().size() == 2, TIMEOUT_TICKS);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-stealth-debug");
		server.runCommand("polnoch debug off");
		context.waitFor(client -> !ClientDebugState.isEnabled(), TIMEOUT_TICKS);

		// The new blocks of the map: the loud floors of the corridor, the beds and the crate.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.GLASS_X - 3, 15)), -90.0F, 35.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-stealth-floors");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.COT_X + 1, PolygonZero.COT_Z - 3)), 0.0F, 35.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-stealth-cots");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.CRATE_X - 2, PolygonZero.CRATE_Z - 1)), -45.0F, 30.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-stealth-crate");

		// Stage 9: the view from inside the crate (between its boards) and from under the cot (below its edge).
		hideIn(context, server, me, server.computeOnServer(s -> EnemyClientChecks.cell(s, PolygonZero.CRATE_X, 1, PolygonZero.CRATE_Z)), HidingKind.CRATE);
		context.takeScreenshot("polnoch-" + variant + "-stealth-in-crate");
		leaveHiding(context, server, me);
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.COT_X, PolygonZero.COT_Z - 2)), 0.0F, 30.0F);
		context.waitTicks(10);
		hideIn(context, server, me, server.computeOnServer(s -> EnemyClientChecks.cell(s, PolygonZero.COT_X, 1, PolygonZero.COT_Z)), HidingKind.UNDER_BED);
		context.takeScreenshot("polnoch-" + variant + "-stealth-under-cot");
		crawlOut(context, server, me, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.COT_X, PolygonZero.COT_Z - 2)));

		// The dark corner of the loading bay, crouching: the eye almost shut.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 30, 26)), 90.0F, 10.0F);
		context.waitTicks(10);
		context.getInput().holdKey(options -> options.keyShift);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-stealth-dark");
		int dark = context.computeOnClient(client -> ClientStealth.state(client.player).visibility());
		context.getInput().releaseKey(options -> options.keyShift);

		if (dark > 20) {
			throw new AssertionError("crouching in the dark must keep visibility low: " + dark + " %");
		}

		// The bottle from its consumable slot (the second hotbar slot, stage 5), thrown along the corridor at its end wall.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 10, 15)), 90.0F, 0.0F);
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
		context.waitFor(client -> client.player.getMainHandItem().is(PolnochItems.BOTTLE), TIMEOUT_TICKS);
		long thrown = server.computeOnServer(StealthClientChecks::noiseCount);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.made(s, thrown, NoiseKind.THROWN), TIMEOUT_TICKS);
		BlockPos glass = server.computeOnServer(s -> StealthClientChecks.brokenGlass(s, thrown));
		context.waitFor(client -> client.level.getBlockState(glass).is(PolnochBlocks.BROKEN_GLASS), TIMEOUT_TICKS);
		teleport(server, dimension, Vec3.atBottomCenterOf(glass).add(2.5, 0.0, 0.0), 90.0F, 0.0F);
		context.waitTicks(10);
		lookAt(context, Vec3.atBottomCenterOf(glass));
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-stealth-thrown");
		Polnoch.LOGGER.info("Stealth ({}): visibility {} % in the light, {} % in a locker, {} % crouching in the dark; bottle glass at {}", variant, lit,
				hidden, dark, glass);

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
	}

	/**
	 * Stage 4 on Полигон-0 with real input: the orderly (the dummy model) in the dark loading bay, looking at the player
	 * who crouches in the dark five blocks away and is not seen; the AI debug overlay (its cone, the short arc of how far
	 * it sees this player, its state); a chase in the lit corridor; a grab broken with real presses of the jump key (the
	 * orderly is left stunned); an orderly that saw the player get into a locker opening it (seen through the louvres;
	 * the search is told never to find anyone here). Screenshots of each.
	 */
	private static void playEnemies(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start polygon_0 @a 20261208 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		context.waitTicks(20);
		String dimension = server.computeOnServer(StealthClientChecks::dimension);

		// The dummy in the dark loading bay, a dim lamp over it, looking at the player crouching in the dark 5 blocks away.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 30, 26)), 180.0F, 0.0F);
		context.getInput().holdKey(options -> options.keyShift);
		context.waitTicks(10);
		BlockPos lamp = server.computeOnServer(s -> EnemyClientChecks.cell(s, 30, 2, 21));
		server.runCommand(String.format(Locale.ROOT, "execute in %s run setblock %d %d %d minecraft:light[level=10]", dimension, lamp.getX(), lamp.getY(),
				lamp.getZ()));
		server.runOnServer(s -> EnemyClientChecks.spawn(s, 30, 21, 0.0F));
		context.waitFor(EnemyClientChecks::orderlySeen, TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-enemy-dummy");
		server.runCommand("polnoch debug on");
		context.waitFor(client -> ClientDebugState.isEnabled() && ClientEnemies.debug().isPresent(), TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-enemy-overlay");

		if (server.computeOnServer(s -> EnemyClientChecks.awareness(s, me)) > 0.0 || server.computeOnServer(EnemyClientChecks::state) != EnemyState.PATROL) {
			throw new AssertionError("the orderly noticed the player crouching in the dark: " + server.computeOnServer(EnemyClientChecks::state));
		}

		context.getInput().releaseKey(options -> options.keyShift);
		server.runOnServer(EnemyClientChecks::clear);

		// A chase in the lit corridor, then the grip.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 5.0F);
		context.waitTicks(10);
		server.runOnServer(s -> EnemyClientChecks.spawn(s, 14, 15, 90.0F));
		server.waitFor(s -> EnemyClientChecks.state(s) == EnemyState.CHASE, TIMEOUT_TICKS);
		context.waitFor(client -> ClientEnemies.debug().map(payload -> payload.enemies().stream()
				.anyMatch(line -> line.state() == EnemyState.CHASE.ordinal())).orElse(false), TIMEOUT_TICKS);
		context.waitTicks(3);
		context.takeScreenshot("polnoch-" + variant + "-enemy-chase");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::grabbed).orElse(false), TIMEOUT_TICKS);
		// The hold settled (its base animation blends in over a quarter of a second): the orderly's face, eye to eye.
		context.waitTicks(8);
		context.takeScreenshot("polnoch-" + variant + "-enemy-grabbed");
		int pressed = context.computeOnClient(client -> ClientEnemies.presses());

		for (int attempt = 0; attempt < 14 && server.computeOnServer(s -> EnemyClientChecks.grabbed(s, me)); attempt++) {
			context.getInput().holdKeyFor(options -> options.keyJump, 2);
			context.waitTicks(1);
		}

		if (server.computeOnServer(s -> EnemyClientChecks.grabbed(s, me))) {
			throw new AssertionError("pressing jump did not break free: " + server.computeOnServer(s -> EnemyClientChecks.struggle(s, me)));
		}

		int presses = context.computeOnClient(client -> ClientEnemies.presses()) - pressed;

		if (presses < 6 || !server.computeOnServer(EnemyClientChecks::stunned)) {
			throw new AssertionError("broke free with " + presses + " presses; the orderly must be stunned");
		}

		context.waitTicks(3);
		context.takeScreenshot("polnoch-" + variant + "-enemy-free");
		server.runCommand("polnoch debug off");
		context.waitFor(client -> !ClientDebugState.isEnabled(), TIMEOUT_TICKS);
		server.runOnServer(EnemyClientChecks::clear);

		// Into a locker before the eyes of an orderly: it comes and opens it.
		server.runOnServer(s -> EnemyClientChecks.forceRolls(s, 1.0));
		TrialClientChecks.Spot locker = server.computeOnServer(StealthClientChecks::lockerSpot);
		BlockPos lower = locker.feet().north();
		teleport(server, dimension, Vec3.atBottomCenterOf(locker.feet()), 180.0F, 0.0F);
		context.waitTicks(15);
		context.getInput().lookAt(locker.target());
		context.waitTicks(5);
		server.runOnServer(s -> EnemyClientChecks.spawn(s, PolygonZero.LOCKER_X, 9, 180.0F));
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.hiding(s, me) == HidingKind.LOCKER, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		server.waitFor(s -> EnemyClientChecks.activity(s) == EnemyActivity.CHECK_SPOT && EnemyClientChecks.open(s, lower), TIMEOUT_TICKS);
		context.waitTicks(4);
		context.takeScreenshot("polnoch-" + variant + "-enemy-search");
		server.waitFor(s -> EnemyClientChecks.checked(s, lower), TIMEOUT_TICKS);

		if (server.computeOnServer(s -> StealthClientChecks.hiding(s, me)) != HidingKind.LOCKER) {
			throw new AssertionError("with every search roll failing, the player must stay in the locker");
		}

		server.runOnServer(EnemyClientChecks::clear);
		server.runOnServer(s -> EnemyClientChecks.forceRolls(s, null));
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.hiding(s, me) == HidingKind.NONE, TIMEOUT_TICKS);
		Polnoch.LOGGER.info("Enemies ({}): unseen crouching in the dark, chased, broke free with {} presses, a locker checked", variant, presses);

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
	}

	/**
	 * Stage 5, gear: the loadout chosen with the mouse on its screen before the start; the round inventory (an empty
	 * hand, the consumables in slots 2–5, no inventory screen); the night vision device in the dark, then with a low
	 * battery; a bandage held on until it heals; the lock pick's game on the side door, pressed in its zones; a supply
	 * box searched by holding; «Искра», «Эхо», «Сверчок», «Капкан», the shocker, «Туман»; the radio room's gas.
	 */
	private static void playGear(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start polygon_0 @a 20261209 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);

		// The loadout screen, before the trial starts: «Искра» upgraded once, «Запасливый» (a fourth slot) and «Ловкач»,
		// four consumables.
		context.getInput().pressKey(ClientGear.loadoutKey());
		context.waitForScreen(LoadoutScreen.class);
		context.clickScreenButton("module.polnoch.spark");
		context.clickScreenButton("screen.polnoch.loadout.level.1");
		context.clickScreenButton("trial.polnoch.habit.hoarder");
		context.clickScreenButton("trial.polnoch.habit.nimble_fingers");
		context.clickScreenButton("screen.polnoch.loadout.clear");

		// Stage 11: where the three panels do not fit side by side (the window of the test), the store is a tab.
		if (context.computeOnClient(client -> client.gui.screen() instanceof LoadoutScreen screen && screen.tabbed())) {
			context.clickScreenButton("screen.polnoch.loadout.tab.store");
		}

		for (String item : List.of("bandage", "battery", "lockpick", "shocker")) {
			context.clickScreenButton("item.polnoch." + item);
		}

		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(3);
		context.takeScreenshot("polnoch-" + variant + "-gear-loadout");
		context.clickScreenButton("screen.polnoch.loadout.done");
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);
		server.waitFor(s -> GearClientChecks.CHOSEN.equals(GearClientChecks.loadout(s, me)), TIMEOUT_TICKS);

		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		context.waitFor(client -> ClientGear.inPlay(client.player) && ClientGear.state(client.player).slots() == 4, TIMEOUT_TICKS);
		context.waitTicks(20);
		String dimension = server.computeOnServer(StealthClientChecks::dimension);

		// The round inventory.
		String hotbar = context.computeOnClient(client -> GearClientChecks.hotbar(client.player));

		if (!GearClientChecks.KIT.equals(hotbar)) {
			throw new AssertionError("the round's hotbar must be " + GearClientChecks.KIT + ", is " + hotbar);
		}

		context.takeScreenshot("polnoch-" + variant + "-gear-kit");
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(5);

		if (context.computeOnClient(client -> client.gui.screen() != null)) {
			throw new AssertionError("the inventory opened inside a round");
		}

		// The night vision device in the dark loading bay, then with 4 % left.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 30, 26)), 180.0F, 0.0F);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-gear-dark");
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-gear-night-vision");
		server.runCommand("polnoch gear battery " + me + " 4");
		context.waitFor(client -> ClientGear.state(client.player).flicker(), TIMEOUT_TICKS);
		context.waitTicks(4);
		context.takeScreenshot("polnoch-" + variant + "-gear-night-vision-low");
		server.runCommand("polnoch gear battery " + me + " 100");
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);

		// A bandage, held on until it heals.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 0.0F);
		context.waitTicks(10);
		server.runCommand("polnoch trial role " + me + " wounded");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::stage).orElse(HealthStage.INTACT) == HealthStage.WOUNDED, TIMEOUT_TICKS);
		context.getInput().pressKey(options -> options.keyHotbarSlots[1]);
		context.waitTicks(2);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(25);
		context.takeScreenshot("polnoch-" + variant + "-gear-bandage");
		server.waitFor(s -> BodyClientChecks.role(s, me) == PlayerRole.INTACT, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitFor(client -> count(client, PolnochItems.BANDAGE) == 0, TIMEOUT_TICKS);
		context.getInput().pressKey(options -> options.keyHotbarSlots[0]);

		// The lock pick on the side door, from the control room (its lock hangs on that side only): every press in its zone
		// («Ловкач» makes them wide).
		BlockPos door = server.computeOnServer(GearClientChecks::sideDoor);

		// The door from both sides through the night vision device (both rooms are dark): a plain door from the bay, a bolt
		// with a padlock from the control room.
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 13, 22)), 90.0F, 10.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-gear-bolt-back");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 22)), -90.0F, 10.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-gear-bolt");
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		server.runCommand("polnoch gear battery " + me + " 100");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 10, 22)), -90.0F, 0.0F);
		context.waitTicks(10);
		lookAt(context, Vec3.atCenterOf(door.above()));
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> ClientGear.lockpick().active(), TIMEOUT_TICKS);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-gear-lockpick");
		int pressed = context.computeOnClient(client -> ClientGear.presses());

		for (int attempt = 0; attempt < 6 && !server.computeOnServer(s -> GearClientChecks.unlocked(s, door)); attempt++) {
			context.waitFor(client -> Math.abs(ClientGear.marker(0.0F) - ClientGear.lockpick().center()) < 0.04F, TIMEOUT_TICKS);
			context.getInput().pressKey(options -> options.keyAttack);
			context.waitTicks(4);
		}

		int presses = context.computeOnClient(client -> ClientGear.presses()) - pressed;

		if (!server.computeOnServer(s -> GearClientChecks.unlocked(s, door))) {
			throw new AssertionError("the lock pick did not open the side door in " + presses + " presses");
		}

		context.waitFor(client -> !ClientGear.lockpick().active(), TIMEOUT_TICKS);

		// A supply box, searched by holding.
		BlockPos box = server.computeOnServer(s -> EnemyClientChecks.cell(s, 13, 1, 6));
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 14, 6)), 90.0F, 0.0F);
		context.waitTicks(10);
		lookAt(context, Vec3.atCenterOf(box));
		context.waitTicks(2);
		context.getInput().holdKey(options -> options.keyUse);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-gear-search");
		server.waitFor(s -> GearClientChecks.searched(s, box), TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitFor(client -> client.level.getBlockState(box).getValue(LootContainerBlock.OPEN), TIMEOUT_TICKS);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-gear-searched");

		// «Искра»: an orderly three blocks ahead (its back to the player) is stunned; the module goes on cooldown.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 0.0F);
		context.waitTicks(10);
		server.runOnServer(s -> EnemyClientChecks.spawn(s, 11, 15, -90.0F));
		context.waitFor(EnemyClientChecks::orderlySeen, TIMEOUT_TICKS);
		context.getInput().pressKey(ClientGear.moduleKey());
		server.waitFor(EnemyClientChecks::stunned, TIMEOUT_TICKS);
		context.waitFor(client -> ClientGear.state(client.player).cooldown() > 0, TIMEOUT_TICKS);
		context.waitTicks(2);
		context.takeScreenshot("polnoch-" + variant + "-gear-spark");
		server.runOnServer(EnemyClientChecks::clear);

		// «Эхо», upgraded: an orderly in the switchboard room, the containers and the loud floors, through the walls.
		server.runCommand("polnoch gear module " + me + " polnoch:echo 2");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 20, 15)), -115.0F, 5.0F);
		server.runOnServer(s -> EnemyClientChecks.spawn(s, 28, 7, 0.0F));
		context.waitTicks(10);
		int echoes = context.computeOnClient(client -> ClientGear.echoCount());
		context.getInput().pressKey(ClientGear.moduleKey());
		context.waitFor(client -> ClientGear.echoCount() > echoes && !ClientGear.echoes().isEmpty(), TIMEOUT_TICKS);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-gear-echo");
		server.runOnServer(EnemyClientChecks::clear);

		// «Сверчок»: the decoy thrown along the corridor chirps.
		server.runCommand("polnoch gear module " + me + " polnoch:cricket 0");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 4, 15)), -90.0F, 10.0F);
		context.waitTicks(10);
		context.getInput().pressKey(ClientGear.moduleKey());
		server.waitFor(s -> GearClientChecks.decoys(s) > 0, TIMEOUT_TICKS);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-gear-cricket");

		// «Капкан» on the floor where the player looks.
		server.runCommand("polnoch gear module " + me + " polnoch:snare 0");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 3, 15)), -90.0F, 50.0F);
		context.waitTicks(10);
		context.getInput().pressKey(ClientGear.moduleKey());
		server.waitFor(s -> GearClientChecks.snares(s) > 0, TIMEOUT_TICKS);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-gear-snare");

		// The shocker on an orderly two blocks away.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 0.0F);
		context.waitTicks(10);
		server.runOnServer(s -> EnemyClientChecks.spawn(s, 10, 15, -90.0F));
		context.waitFor(EnemyClientChecks::orderlySeen, TIMEOUT_TICKS);
		Vec3 orderly = context.computeOnClient(client -> client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(8.0))
				.getFirst().getBoundingBox().getCenter());
		lookAt(context, orderly);
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(EnemyClientChecks::stunned, TIMEOUT_TICKS);
		context.waitFor(client -> count(client, PolnochItems.SHOCKER) == 0, TIMEOUT_TICKS);
		context.waitTicks(2);
		context.takeScreenshot("polnoch-" + variant + "-gear-shocker");
		server.runOnServer(EnemyClientChecks::clear);

		// The first playtest of v0.1.0, through the night vision device. The strongbox by the north wall of the bay: a
		// padlock first (the lock pick's other use, the same little game as a door's), then it is searched like any box. The
		// pockets are stuffed beforehand, so what it holds stays inside — and the hint names it.
		server.runOnServer(s -> GearClientChecks.stuff(s, me));
		BlockPos strongbox = server.computeOnServer(s -> EnemyClientChecks.cell(s, PolygonZero.STRONGBOX_X, 1, PolygonZero.STRONGBOX_Z));
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, PolygonZero.STRONGBOX_X, PolygonZero.STRONGBOX_Z + 2)), 180.0F,
				0.0F);
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		context.waitTicks(10);
		lookAt(context, Vec3.atCenterOf(strongbox));
		server.waitFor(s -> "hud.polnoch.hint.loot.pick".equals(SliceClientChecks.hint(s, me)), TIMEOUT_TICKS);
		context.waitTicks(3);
		context.takeScreenshot("polnoch-" + variant + "-gear-strongbox");
		context.getInput().pressKey(options -> options.keyUse);
		context.waitFor(client -> ClientGear.lockpick().active(), TIMEOUT_TICKS);

		for (int attempt = 0; attempt < 6 && server.computeOnServer(s -> GearClientChecks.padlocked(s, strongbox)); attempt++) {
			context.waitFor(client -> Math.abs(ClientGear.marker(0.0F) - ClientGear.lockpick().center()) < 0.04F, TIMEOUT_TICKS);
			context.getInput().pressKey(options -> options.keyAttack);
			context.waitTicks(4);
		}

		if (server.computeOnServer(s -> GearClientChecks.padlocked(s, strongbox))) {
			throw new AssertionError("the lock pick did not take the padlock off the strongbox");
		}

		context.waitFor(client -> !ClientGear.lockpick().active() && !client.level.getBlockState(strongbox).getValue(StrongboxBlock.LOCKED), TIMEOUT_TICKS);
		context.waitTicks(5);
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> GearClientChecks.searched(s, strongbox), TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitFor(client -> client.level.getBlockState(strongbox).getValue(LootContainerBlock.OPEN), TIMEOUT_TICKS);
		String left = server.computeOnServer(s -> GearClientChecks.left(s, strongbox));

		if (left.isEmpty()) {
			throw new AssertionError("with the pockets full, what the strongbox holds must stay inside it");
		}

		server.waitFor(s -> "hud.polnoch.hint.loot.take".equals(SliceClientChecks.hint(s, me)), TIMEOUT_TICKS);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-gear-strongbox-open");

		// A brick into an orderly three blocks away (its back to the player): the orderly is stunned, and the brick falls at
		// its feet cracked, to be thrown once more. Lying on the floor, it is named.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 0.0F);
		context.waitTicks(10);
		server.runOnServer(s -> EnemyClientChecks.spawn(s, 11, 15, -90.0F));
		context.waitFor(EnemyClientChecks::orderlySeen, TIMEOUT_TICKS);
		int brick = context.computeOnClient(client -> slot(client, PolnochItems.BRICK));

		if (brick < 0) {
			throw new AssertionError("no brick in the pockets: " + context.computeOnClient(client -> GearClientChecks.hotbar(client.player)));
		}

		context.getInput().pressKey(options -> options.keyHotbarSlots[brick]);
		context.waitFor(client -> client.player.getMainHandItem().is(PolnochItems.BRICK), TIMEOUT_TICKS);
		Vec3 target = context.computeOnClient(client -> client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(8.0))
				.getFirst().getBoundingBox().getCenter());
		lookAt(context, target);
		context.waitTicks(2);
		context.getInput().pressKey(options -> options.keyUse);
		server.waitFor(EnemyClientChecks::stunned, TIMEOUT_TICKS);
		String cracked = context.computeOnClient(client -> new ItemStack(PolnochItems.CRACKED_BRICK).getHoverName().getString());
		context.waitFor(client -> PingHud.itemLabels().contains(cracked), TIMEOUT_TICKS);
		context.waitTicks(8);
		context.takeScreenshot("polnoch-" + variant + "-gear-brick");
		server.runOnServer(EnemyClientChecks::clear);

		// The drop key: one of the consumable in the hand flies a couple of blocks ahead and lies there under its name.
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 26, 22)), -90.0F, 15.0F);
		context.waitTicks(10);
		int battery = context.computeOnClient(client -> slot(client, PolnochItems.BATTERY));

		if (battery < 0) {
			throw new AssertionError("no battery in the pockets: " + context.computeOnClient(client -> GearClientChecks.hotbar(client.player)));
		}

		context.getInput().pressKey(options -> options.keyHotbarSlots[battery]);
		context.waitFor(client -> client.player.getMainHandItem().is(PolnochItems.BATTERY), TIMEOUT_TICKS);
		int batteries = context.computeOnClient(client -> count(client, PolnochItems.BATTERY));
		context.getInput().pressKey(options -> options.keyDrop);
		context.waitFor(client -> count(client, PolnochItems.BATTERY) == batteries - 1, TIMEOUT_TICKS);
		String dropped = context.computeOnClient(client -> new ItemStack(PolnochItems.BATTERY).getHoverName().getString());
		context.waitFor(client -> PingHud.itemLabels().contains(dropped), TIMEOUT_TICKS);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-gear-dropped");
		context.getInput().pressKey(options -> options.keyHotbarSlots[0]);
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		server.runCommand("polnoch gear battery " + me + " 100");

		// «Туман»: the canister thrown along the corridor, the smoke.
		server.runCommand("polnoch gear module " + me + " polnoch:fog 0");
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 4, 15)), -90.0F, 15.0F);
		context.waitTicks(10);
		context.getInput().pressKey(ClientGear.moduleKey());
		server.waitFor(s -> GearClientChecks.clouds(s) > 0, TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-gear-fog");

		// The gas of the radio room clouds the player.
		teleport(server, dimension, server.computeOnServer(GearClientChecks::radio), 0.0F, 0.0F);
		context.waitFor(client -> ClientGear.state(client.player).clouded() > 0, TIMEOUT_TICKS);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-gear-gas");
		Polnoch.LOGGER.info("Gear ({}): loadout chosen on its screen, night vision, a bandage, the lock pick in {} presses, a box searched, a strongbox "
				+ "picked and searched ({} left inside), a brick thrown and a battery dropped (both named on the floor), modules, gas", variant, presses, left);

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
	}

	/**
	 * Stage 6, the slice, as a player meets it: the lobby with real clicks (the key, a room, the gear, «Готов», «Старт»),
	 * Корпус «Белый» in the dark and in night vision — the reception hall under its gallery, a corridor, a stairwell, the
	 * general ward, the canteen — the team row with the room the player is in, a tripwire cut by holding the use button
	 * and another one walked into, the power that opens the gate, the alarm of the archive, the way out and the results.
	 */
	private static void playSlice(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());

		// The lobby: its key opens the screen; outside debug mode it offers the campaign: the whole hospital (stage 15), then
		// the foundry (stage 16), then the archive (stage 17). The slice walks the block of v0.2, a developers' trial now: its
		// room is asked for as the screen's button would ask.
		context.getInput().pressKey(ClientLobby.lobbyKey());
		context.waitForScreen(LobbyScreen.class);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-slice-lobby");
		List<String> offered = context.computeOnClient(client -> ClientLobby.state().trials().stream().map(LobbyStatePayload.Trial::id).toList());

		if (!offered.equals(List.of("polnoch:white_hospital", "polnoch:rust_foundry", "polnoch:silence_archive"))) {
			throw new AssertionError("outside debug mode the lobby offers the hospital, the foundry and the archive, in this order; offers " + offered);
		}

		context.runOnClient(client -> ClientLobby.request(LobbyRequestPayload.Action.CREATE, "polnoch:white_block"));
		context.waitFor(client -> ClientLobby.state().room().map(LobbyStatePayload.Inside::host).orElse(false), TIMEOUT_TICKS);

		// The gear is chosen from the room, and the loadout screen comes back to it.
		context.clickScreenButton("screen.polnoch.lobby.loadout");
		context.waitForScreen(LoadoutScreen.class);
		context.clickScreenButton("module.polnoch.echo");
		context.clickScreenButton("screen.polnoch.loadout.level.2");
		context.clickScreenButton("screen.polnoch.loadout.done");
		context.waitForScreen(LobbyScreen.class);
		context.clickScreenButton("screen.polnoch.lobby.ready");
		context.waitFor(client -> ClientLobby.state().room().map(room -> room.members().stream().anyMatch(member -> member.self() && member.ready()
				&& member.level() == 2 && member.module().equals("module.polnoch.echo"))).orElse(false), TIMEOUT_TICKS);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-slice-room");

		// The host starts the round: the screen closes by itself, the briefing begins.
		context.clickScreenButton("screen.polnoch.lobby.start");
		context.waitFor(client -> client.gui.screen() == null && ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal() && !ClientTrialState.hud().team().isEmpty(), TIMEOUT_TICKS);
		int orderlies = server.computeOnServer(SliceClientChecks::orderlies);

		if (orderlies != 4) {
			throw new AssertionError("a room of one plays against four orderlies, there are " + orderlies);
		}

		// The rest is about the place and the script: the orderlies go.
		server.runOnServer(EnemyClientChecks::clear);
		context.waitTicks(30);
		String place = context.computeOnClient(client -> ClientTrialState.hud().team().getFirst().place());

		if (!"map.polnoch.white_block.room.reception".equals(place)) {
			throw new AssertionError("the team row must say the player is in the reception hall, says " + place);
		}

		context.takeScreenshot("polnoch-" + variant + "-slice-start");
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);

		int heard = context.computeOnClient(client -> ClientAtmosphere.played());

		// The block through the night vision device: the reception hall from its doors and from the gallery above it, the
		// main corridor up to the gate, stairwell A, the general ward, the canteen.
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "slice-hall", 7, WhiteBlock.GROUND_Y, 33, -90.0F, -8.0F);
		look(context, server, dimension, me, variant, "slice-gallery", 23, WhiteBlock.UPPER_Y, 30, 60.0F, 25.0F);
		look(context, server, dimension, me, variant, "slice-corridor", 27, WhiteBlock.GROUND_Y, 33, -90.0F, 3.0F);
		look(context, server, dimension, me, variant, "slice-stairs", 33, WhiteBlock.GROUND_Y, 54, 8.0F, -12.0F);
		look(context, server, dimension, me, variant, "slice-strongbox", 44, WhiteBlock.GROUND_Y, 39, 180.0F, 25.0F);
		look(context, server, dimension, me, variant, "slice-shortcut", 30, WhiteBlock.UPPER_Y, 50, 0.0F, 8.0F);
		look(context, server, dimension, me, variant, "slice-ward", 52, WhiteBlock.GROUND_Y, 15, -90.0F, 8.0F);
		look(context, server, dimension, me, variant, "slice-canteen", 51, WhiteBlock.GROUND_Y, 38, -70.0F, 8.0F);
		place = context.computeOnClient(client -> ClientTrialState.hud().team().getFirst().place());

		if (!"map.polnoch.white_block.room.canteen".equals(place)) {
			throw new AssertionError("the team row must follow the player into the canteen, says " + place);
		}

		// A tripwire: looked at, it offers to be cut; holding the use button cuts it without a sound.
		TrialClientChecks.Spot wire = server.computeOnServer(SliceClientChecks::wireSpot);
		teleport(server, dimension, Vec3.atBottomCenterOf(wire.feet()), 0.0F, 30.0F);
		context.waitTicks(10);
		lookAt(context, new Vec3(wire.target().getX() + 0.5, wire.target().getY() + 0.15, wire.target().getZ() + 0.5));
		server.waitFor(s -> "hud.polnoch.hint.tripwire".equals(SliceClientChecks.hint(s, me)), TIMEOUT_TICKS);
		server.runCommand("polnoch gear battery " + me + " 100");
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-slice-tripwire");
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> SliceClientChecks.round(s).traps().disarmed() == 1, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);

		// Another one, walked into: the bottles clatter.
		BlockPos second = server.computeOnServer(s -> SliceClientChecks.round(s).traps().wires().iterator().next());
		teleport(server, dimension, Vec3.atBottomCenterOf(second), 0.0F, 30.0F);
		server.waitFor(s -> SliceClientChecks.round(s).traps().triggered() == 1, TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-slice-tripwire-set-off");
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);

		// The power: the lamps of the corridor light up and the gate at its end swings open.
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 33, WhiteBlock.GROUND_Y, 33)), -90.0F, 0.0F);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-slice-dark");
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> SliceClientChecks.lit(s, "lamp_gate") && SliceClientChecks.gateOpen(s), TIMEOUT_TICKS);
		context.waitTicks(25);
		context.takeScreenshot("polnoch-" + variant + "-slice-power");
		server.runCommand("title @a clear");

		// The key card is found (the second stage), and the record is taken in the archive: the alarm.
		server.runCommand("polnoch trial complete keycard");
		server.waitFor(s -> SliceClientChecks.round(s).isStageDone("pass"), TIMEOUT_TICKS);
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 35, WhiteBlock.UPPER_Y, 27)), 180.0F, -20.0F);
		context.waitTicks(15);
		server.runCommand("polnoch trial complete record");
		server.waitFor(s -> SliceClientChecks.lit(s, "alarm_lamp_1") && SliceClientChecks.round(s).isStageDone("record"), TIMEOUT_TICKS);
		context.waitTicks(12);
		context.takeScreenshot("polnoch-" + variant + "-slice-alarm");
		server.runCommand("title @a clear");

		// Stage 10: the bell rings where the alarm is — under the ceiling of the archive, over the player — and not in
		// everybody's ear: the script plays it at its object, and it comes as a sound of the pavilion.
		Identifier bell = Polnoch.id("alarm.bell");

		for (int tick = 0; tick < TIMEOUT_TICKS && context.computeOnClient(client -> ClientAcoustics.last(bell).isEmpty()); tick++) {
			context.waitTick();
		}

		ClientAcoustics.Heard rung = context.computeOnClient(client -> ClientAcoustics.last(bell))
				.orElseThrow(() -> new AssertionError("the alarm bell of the archive was not heard as a sound of the pavilion"));

		if (rung.direct() < 0.5 || rung.direct() > 8.0 || rung.cost() > 16.0) {
			throw new AssertionError("the alarm bell rings from its place under the ceiling of the archive: " + rung);
		}

		// The building is heard: by now something has dripped or hummed near the player.
		context.waitFor(client -> ClientAtmosphere.played() > heard, TIMEOUT_TICKS);

		// The way out: the doors of the reception hall stand open, their lamp between them.
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 10, WhiteBlock.GROUND_Y, 33)), 90.0F, 0.0F);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-slice-exit");
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 2, WhiteBlock.GROUND_Y, 33)), 90.0F, 0.0F);
		context.waitFor(client -> ClientTrialState.hud().state() >= RoundState.FINALE.ordinal(), TIMEOUT_TICKS);

		// The results screen: the rating lands, the lines come one by one.
		for (int attempt = 0; attempt < 40 && context.computeOnClient(client -> ClientTrialState.hud().state() == RoundState.FINALE.ordinal()); attempt++) {
			server.runCommand("polnoch trial skip");
			context.waitTicks(5);
		}

		context.waitFor(client -> ResultsHud.results() != null, TIMEOUT_TICKS);
		context.waitTicks(50);
		ResultsPayload results = context.computeOnClient(client -> ResultsHud.results());

		if (results == null || !results.success() || !"S".equals(results.rating()) || results.players().size() != 1 || !results.players().getFirst().self()
				|| results.trapsTriggered() != 1 || results.trapsDisarmed() != 1 || results.trapsHung() != 8) {
			throw new AssertionError("the results screen must show a won round rated S with one tripwire set off and one cut: " + results);
		}

		context.takeScreenshot("polnoch-" + variant + "-slice-results");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);

		if (context.computeOnClient(client -> ResultsHud.results()) != null) {
			throw new AssertionError("the results screen must go away with the round");
		}

		Polnoch.LOGGER.info("Slice ({}): a room made, geared and started from the lobby screen, the block walked, a tripwire cut and one set off, the power, "
				+ "the alarm, the exit, results rated {} in {}", variant, results.rating(), results.time());
	}

	/** Stage 11: the sizes of window every screen of the interface is shot in: the test's own, a 4:3 one, Full HD. */
	private static final int[][] SIZES = {{854, 480}, {1024, 768}, {1920, 1080}};
	private static final String[] RESULT_TABS = {"summary", "players", "replay"};
	private static final String[] SETTINGS_TABS = {"interface", "accessibility", "effects", "sound"};

	/**
	 * Stage 11, the interface of the control room: the HUD of a round (the panels, the kit, the compass with a mark, a
	 * card under it, the line above the kit) and a tutorial hint that comes by itself; the results screen opening by itself
	 * with the round in two dimensions; then at home the lobby, the last results again (their three tabs), the desk of the
	 * settings (four tabs; every text fits next to its button), a room of the hospital and the loadout screen. Every one
	 * is shot in three sizes of window (854×480, 1024×768 — the narrowest the game's own scale gives, 1920×1080).
	 */
	private static void playInterface(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start polygon_0 @a 20261211 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 5.0F);
		context.waitTicks(20);

		// The first hint comes by itself a few seconds into the play: the objective and the key of the marks.
		String objective = context.computeOnClient(client -> Component.translatable("hud.polnoch.hint_card.objective",
				ClientPings.key().getTranslatedKeyMessage(), client.options.keyPlayerList.getTranslatedKeyMessage()).getString());
		context.runOnClient(client -> {
			UiSettings.forgetHints();
			UiSettings.setHints(true);
		});
		context.waitFor(client -> Notices.shown().stream().anyMatch(line -> line.endsWith(objective)), TIMEOUT_TICKS);
		context.runOnClient(client -> UiSettings.setHints(false));

		if (!context.computeOnClient(client -> UiSettings.seen("objective") && VanillaHud.inPlay())) {
			throw new AssertionError("the hint of the objective is remembered as seen, and the vanilla HUD gives way in play");
		}

		// A mark ahead: on the compass and in the world.
		context.getInput().pressKey(ClientPings.key());
		context.waitFor(client -> !ClientPings.marks().isEmpty(), TIMEOUT_TICKS);
		context.getInput().setCursorPos(0.0, 0.0);
		shoot(context, variant, "hud", () -> {
			// The same card and line in every frame: a hint, and the inventory key's answer above the kit.
			context.runOnClient(client -> {
				Notices.dismiss();
				Notices.hint(Component.translatable("hud.polnoch.hint_card.objective", ClientPings.key().getTranslatedKeyMessage(),
						client.options.keyPlayerList.getTranslatedKeyMessage()));
			});
			context.getInput().pressKey(options -> options.keyInventory);
		});
		// v0.6.2 (Issue #22): the overview of the round — the key of the player list held — in the three sizes too.
		context.getInput().holdKey(options -> options.keyPlayerList);
		shoot(context, variant, "overview", () -> {
		});
		context.getInput().releaseKey(options -> options.keyPlayerList);

		// The results open by themselves, the round in two dimensions comes with them.
		server.runCommand("polnoch trial finish");
		context.waitFor(client -> client.gui.screen() instanceof ResultsScreen screen && screen.view() != null, TIMEOUT_TICKS);
		String replay = context.computeOnClient(client -> {
			ReplayPayload payload = ResultsHud.replay();
			return payload == null ? "none" : payload.tracks().stream().filter(track -> track.kind() == ReplayPayload.PLAYER)
					.map(ReplayPayload.Track::name).toList() + " (own " + payload.self() + "), " + payload.frames() + " frames, " + payload.levels().size()
					+ " floor(s), " + payload.marks().size() + " mark(s)";
		});
		boolean own = context.computeOnClient(client -> {
			ReplayPayload payload = ResultsHud.replay();
			return payload != null && payload.self() == 0 && payload.frames() >= 3 && !payload.levels().isEmpty() && payload.tracks().stream()
					.filter(track -> track.kind() == ReplayPayload.PLAYER).map(ReplayPayload.Track::name).toList().equals(List.of(me));
		});

		if (!own) {
			throw new AssertionError("the replay of the round is the player's own, a few seconds long, with a plan: " + replay);
		}

		context.waitTicks(40);
		context.getInput().setCursorPos(0.0, 0.0);
		context.takeScreenshot("polnoch-" + variant + "-ui-results-live");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);

		// At home: the lobby, and the results of the last round from it.
		context.getInput().pressKey(ClientLobby.lobbyKey());
		context.waitForScreen(LobbyScreen.class);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(5);
		shoot(context, variant, "lobby", () -> { });
		context.clickScreenButton("screen.polnoch.lobby.last_results");
		context.waitForScreen(ResultsScreen.class);
		context.getInput().setCursorPos(0.0, 0.0);

		for (int tab = 0; tab < RESULT_TABS.length; tab++) {
			int index = tab;
			context.runOnClient(client -> {
				if (client.gui.screen() instanceof ResultsScreen screen) {
					screen.showTab(index);

					// The replay stands still in the middle of the round: the same picture in every frame.
					if (screen.view() != null) {
						screen.view().pause();
						screen.view().seek(screen.view().replay().frames() * 0.6F);
					}
				}
			});
			context.waitTicks(index == 0 ? 30 : 5);
			shoot(context, variant, "results-" + RESULT_TABS[index], () -> { });
		}

		context.clickScreenButton("screen.polnoch.results.close");
		context.waitForScreen(LobbyScreen.class);

		// The desk of the settings, its four tabs.
		context.clickScreenButton("screen.polnoch.lobby.settings");
		context.waitForScreen(InterfaceSettingsScreen.class);

		for (int tab = 0; tab < SETTINGS_TABS.length; tab++) {
			context.clickScreenButton(SettingsScreen.TABS.get(tab));
			int index = tab;
			context.waitFor(client -> client.gui.screen() instanceof SettingsScreen screen && screen.tabIndex() == index, TIMEOUT_TICKS);
			context.getInput().setCursorPos(0.0, 0.0);
			context.waitTicks(3);
			// The window of the test: every text of the tab fits next to its button, in Russian and in English.
			String tight = context.computeOnClient(client -> client.gui.screen() instanceof SettingsScreen screen ? SoundClientChecks.tight(screen)
					: "the screen is gone");

			if (!tight.isEmpty()) {
				throw new AssertionError("every text of the settings tab «" + SETTINGS_TABS[tab] + "» fits next to its button: " + tight);
			}

			shoot(context, variant, "settings-" + SETTINGS_TABS[tab], () -> { });
		}

		context.clickScreenButton(SettingsScreen.DONE);
		context.waitForScreen(LobbyScreen.class);

		// A room of the hospital, the gear chosen from it.
		context.runOnClient(client -> ClientLobby.request(LobbyRequestPayload.Action.CREATE, "polnoch:white_hospital"));
		context.waitFor(client -> ClientLobby.state().room().map(LobbyStatePayload.Inside::host).orElse(false), TIMEOUT_TICKS);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(5);
		shoot(context, variant, "room", () -> { });
		context.clickScreenButton("screen.polnoch.lobby.loadout");
		context.waitForScreen(LoadoutScreen.class);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(5);
		shoot(context, variant, "loadout", () -> { });
		// On the narrow screen the habits and the store share a panel: the store's tab.
		context.getInput().resizeWindow(SIZES[1][0], SIZES[1][1]);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(6);
		context.clickScreenButton("screen.polnoch.loadout.tab.store");
		context.waitTicks(4);
		context.takeScreenshot("polnoch-" + variant + "-ui-loadout-store-" + SIZES[1][0]);
		context.getInput().resizeWindow(SIZES[0][0], SIZES[0][1]);
		context.waitTicks(4);
		context.clickScreenButton("screen.polnoch.loadout.cancel");
		context.waitForScreen(LobbyScreen.class);
		context.clickScreenButton("screen.polnoch.lobby.leave");
		context.waitFor(client -> ClientLobby.state().room().isEmpty(), TIMEOUT_TICKS);
		context.clickScreenButton("screen.polnoch.lobby.close");
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);
		Polnoch.LOGGER.info("Interface ({}): the HUD, a hint, the results with the replay ({}), the lobby, the settings, a room and the loadout in {} sizes",
				variant, replay, SIZES.length);
	}

	/**
	 * Stage 11 in Russian, the language the owner and the friends play in: the game switches to it (a reload of the
	 * resources), and the main frames of the interface are taken once more in the window of the test — the HUD of a round
	 * with a teammate (a hint, the answer of the inventory key above the kit), the results, the lobby, the sound tab of the
	 * settings (the longest texts), a room and the loadout. Then the game goes back to English for the parts after it.
	 */
	private static void playRussian(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		language(context, "ru_ru");
		server.runOnServer(s -> TestPlayers.join(s, TEAMMATE));
		server.runCommand("polnoch trial start polygon_0 @a 20261211 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		teleport(server, dimension, server.computeOnServer(s -> BodyClientChecks.feet(s, 8, 15)), -90.0F, 5.0F);
		context.waitTicks(30);
		context.getInput().setCursorPos(0.0, 0.0);
		context.runOnClient(client -> {
			Notices.dismiss();
			Notices.hint(Component.translatable("hud.polnoch.hint_card.objective", ClientPings.key().getTranslatedKeyMessage(),
					client.options.keyPlayerList.getTranslatedKeyMessage()));
		});
		context.getInput().pressKey(options -> options.keyInventory);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-ui-ru-hud");
		// v0.6.2 (Issue #22): what is not on the screen in play is in the overview — the key of the player list held.
		context.getInput().holdKey(options -> options.keyPlayerList);
		context.waitTicks(4);
		boolean overview = context.computeOnClient(TrialHud::overviewOpen);
		context.takeScreenshot("polnoch-" + variant + "-ui-ru-overview");
		context.getInput().releaseKey(options -> options.keyPlayerList);
		context.waitTicks(2);

		if (!overview) {
			throw new AssertionError("the overview of the round is up while the key of the player list is held");
		}

		server.runCommand("polnoch trial finish");
		context.waitFor(client -> client.gui.screen() instanceof ResultsScreen screen && screen.view() != null, TIMEOUT_TICKS);
		context.waitTicks(40);
		context.getInput().setCursorPos(0.0, 0.0);
		context.takeScreenshot("polnoch-" + variant + "-ui-ru-results");
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);

		context.getInput().pressKey(ClientLobby.lobbyKey());
		context.waitForScreen(LobbyScreen.class);
		context.clickScreenButton("screen.polnoch.lobby.settings");
		context.waitForScreen(InterfaceSettingsScreen.class);
		context.clickScreenButton(SettingsScreen.TABS.get(3));
		context.waitFor(client -> client.gui.screen() instanceof SettingsScreen screen && screen.tabIndex() == 3, TIMEOUT_TICKS);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-ui-ru-settings-sound");
		context.clickScreenButton(SettingsScreen.DONE);
		context.waitForScreen(LobbyScreen.class);
		context.runOnClient(client -> ClientLobby.request(LobbyRequestPayload.Action.CREATE, "polnoch:white_hospital"));
		context.waitFor(client -> ClientLobby.state().room().map(LobbyStatePayload.Inside::host).orElse(false), TIMEOUT_TICKS);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-ui-ru-room");
		context.clickScreenButton("screen.polnoch.lobby.loadout");
		context.waitForScreen(LoadoutScreen.class);
		context.getInput().setCursorPos(0.0, 0.0);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-ui-ru-loadout");
		context.clickScreenButton("screen.polnoch.loadout.cancel");
		context.waitForScreen(LobbyScreen.class);
		context.clickScreenButton("screen.polnoch.lobby.leave");
		context.waitFor(client -> ClientLobby.state().room().isEmpty(), TIMEOUT_TICKS);
		context.clickScreenButton("screen.polnoch.lobby.close");
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);
		language(context, "en_us");
		Polnoch.LOGGER.info("Interface in Russian ({}): the HUD with a teammate, the results, the settings, a room and the loadout", variant);
	}

	/** Switches the language of the game, as its screen of languages does: the resources reload. */
	private static void language(ClientGameTestContext context, String code) {
		CompletableFuture<Void> reload = context.computeOnClient(client -> {
			client.options.languageCode = code;
			client.getLanguageManager().setSelected(code);
			return client.reloadResourcePacks();
		});
		context.waitFor(client -> reload.isDone(), TIMEOUT_TICKS * 4);
		// The veil of the reload fades out.
		context.waitTicks(40);

		if (!context.computeOnClient(client -> client.getLanguageManager().getSelected().equals(code))) {
			throw new AssertionError("the game speaks " + code + " after the reload");
		}
	}

	/** The screen as it is now in every size of {@link #SIZES}, then the test's own size again. */
	private static void shoot(ClientGameTestContext context, String variant, String name, Runnable prepare) {
		for (int[] size : SIZES) {
			context.getInput().resizeWindow(size[0], size[1]);
			// The pointer in the corner of the header: no key lit, no tooltip open.
			context.getInput().setCursorPos(0.0, 0.0);
			context.waitTicks(6);
			prepare.run();
			context.waitTicks(6);
			context.takeScreenshot("polnoch-" + variant + "-ui-" + name + "-" + size[0]);
		}

		context.getInput().resizeWindow(SIZES[0][0], SIZES[0][1]);
		context.waitTicks(4);
	}

	/**
	 * Stage 12: the map editor. The generated annex opens in a pavilion; the overlay draws its markup over the world (the
	 * route of the corridor, its doors, the rooms on both sides); the marker puts the points of a route of one's own with
	 * real right clicks; the validator finds a search point put into a wall and the overlay shows where; the export writes
	 * a package that reads back with both; leaving brings the player home with what they had.
	 */
	private static void playEditor(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		// Something of the player's own to get back: bedrock, which unlocks no recipe (a recipe toast would cover the frames).
		server.runCommand("clear @a");
		server.runCommand("give @a minecraft:bedrock 2");
		context.waitFor(client -> count(client, Items.BEDROCK) == 2, TIMEOUT_TICKS);
		boolean creative = context.computeOnClient(client -> client.player.isCreative());

		// The commands of the editor are the person's own: run as the player.
		server.runCommand("execute as @a run polnoch map edit white_annex");
		context.waitFor(client -> ClientMapEditor.editing() && inInstance(client), TIMEOUT_TICKS);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> client.player.isCreative() && client.player.getMainHandItem().is(PolnochItems.DEBUG_MARKER), TIMEOUT_TICKS);
		// The name of the marker, shown when it came into the hand, fades out first (it would be in some frames and not in others).
		context.waitTicks(60);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		String dimension = server.computeOnServer(EditorClientChecks::dimension);

		// The markup over the world: the corridor of the ground floor with its patrol route and the doors on both sides.
		teleport(server, dimension, server.computeOnServer(s -> EditorClientChecks.feet(s, 17, WhiteAnnex.GROUND_Y, 10)), -90.0F, 10.0F);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-editor-overlay");

		// A route of one's own, put with the marker: right clicks on the floor of the hall, two blocks away each.
		server.runCommand("execute as @a run polnoch map tool route test");
		context.waitFor(client -> "route".equals(ClientMapEditor.markup().tool()) && "test".equals(ClientMapEditor.markup().toolName()), TIMEOUT_TICKS);
		int[][] clicks = {{12, 7}, {8, 10}, {12, 13}};

		for (int i = 0; i < clicks.length; i++) {
			int x = clicks[i][0];
			int z = clicks[i][1];
			int points = i + 1;
			teleport(server, dimension, server.computeOnServer(s -> EditorClientChecks.feet(s, x + 2, WhiteAnnex.GROUND_Y, z)), 90.0F, 30.0F);
			context.waitTicks(5);
			lookAt(context, server.computeOnServer(s -> EditorClientChecks.feet(s, x, WhiteAnnex.GROUND_Y, z)));
			context.waitTicks(3);
			context.getInput().pressKey(options -> options.keyUse);
			server.waitFor(s -> EditorClientChecks.route(s, "test") == points, TIMEOUT_TICKS);
		}

		context.waitFor(client -> ClientMapEditor.markup().routes().stream().anyMatch(route -> route.name().equals("test") && route.points().size() == 3),
				TIMEOUT_TICKS);
		teleport(server, dimension, server.computeOnServer(s -> EditorClientChecks.feet(s, 16, WhiteAnnex.GROUND_Y, 10)), 90.0F, 25.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-editor-route");

		// A search point put into the wall between the hall and the switchboard: the validator shows it there.
		server.runCommand("execute as @a run polnoch map point add 15 1 4");
		server.runCommand("execute as @a run polnoch map validate");
		context.waitFor(client -> ClientMapEditor.markup().problems().stream().anyMatch(problem -> problem.key().endsWith(".search_point_unreachable")),
				TIMEOUT_TICKS);
		teleport(server, dimension, server.computeOnServer(s -> EditorClientChecks.feet(s, 12, WhiteAnnex.GROUND_Y, 4)), -90.0F, 5.0F);
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-editor-problem");

		// The export: a package in the game folder (what tools/gen_maps.py --import takes back), read back with both changes.
		server.runCommand("execute as @a run polnoch map export annex_test");
		server.waitFor(s -> EditorClientChecks.exported("annex_test"), TIMEOUT_TICKS);

		server.runCommand("execute as @a run polnoch map leave");
		context.waitFor(client -> !ClientMapEditor.editing() && client.level != null && client.level.dimension() == Level.OVERWORLD, TIMEOUT_TICKS);
		context.waitFor(client -> count(client, Items.BEDROCK) == 2 && count(client, PolnochItems.DEBUG_MARKER) == 0 && client.player.isCreative() == creative,
				TIMEOUT_TICKS);
		waitForWorld(context, connection, variant);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));

		if (server.computeOnServer(s -> MapEditor.sessions().size()) != 0) {
			throw new AssertionError("the editor must close when the player leaves it");
		}

		Polnoch.LOGGER.info("Map editor ({}): the annex opened, a route of three points marked with real clicks, a point in a wall found by the validator, "
				+ "the export read back, home again", variant);
	}

	/**
	 * Stage 15, the hospital as a player meets it: Доктор Шелест walking away down the dark main corridor of the wards,
	 * his lamp lighting it ahead of him, and the same lamp turned on the player; then, with the power on, the general ward
	 * with its beds and IV stands, a gurney in the corridor, a stand knocked over, the laboratory and its analyzer, the
	 * cabin of the lift and its winch, and the morgue below. Screenshots for review.
	 */
	private static void playHospital(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start white_hospital @a 1501 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		String place = context.computeOnClient(client -> ClientTrialState.hud().team().getFirst().place());

		if (!"map.polnoch.white_hospital.room.reception".equals(place)) {
			throw new AssertionError("the hospital starts in the reception hall, the team row says " + place);
		}

		// In the dark, in the gallery of the wards past its fire door: the host walks away east, his lamp ahead.
		server.runOnServer(s -> HospitalClientChecks.host(s, 77, 19, -90.0F, true));
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 74, WhiteHospital.GROUND_Y, 19)), -90.0F, 4.0F);
		context.waitFor(client -> HospitalClientChecks.hostSeen(client), TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-hospital-shelest-away");

		// He stands at his post, the lamp turned on the player fourteen blocks away in the dark: beyond its reach, unseen.
		server.runOnServer(EnemyClientChecks::clear);
		server.runOnServer(s -> HospitalClientChecks.host(s, 75, 19, -90.0F, false));
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 89, WhiteHospital.GROUND_Y, 19)), 90.0F, 2.0F);
		context.waitFor(client -> HospitalClientChecks.hostSeen(client), TIMEOUT_TICKS);
		context.waitTicks(25);
		context.takeScreenshot("polnoch-" + variant + "-hospital-shelest-lamp");
		server.runOnServer(EnemyClientChecks::clear);

		// The power: three fuses, every floor lit, the gate open.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "lab") && SliceClientChecks.gateOpen(s), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		look(context, server, dimension, me, variant, "hospital-gurney", 76, WhiteHospital.GROUND_Y, 19, -72.0F, 18.0F);

		// An IV stand of ward № 1 walked into: it lies on the floor (v0.6.5: between the curtains of the beds, seen from
		// behind one of them — the curtain on the right, the beds on the left).
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 61, WhiteHospital.GROUND_Y, 10)), 0.0F, 0.0F);
		server.waitFor(s -> StealthClientChecks.round(s).props().knocked() == 1, TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "hospital-iv-stand", 61, WhiteHospital.GROUND_Y, 8, 0.0F, 30.0F);

		// v0.6.1: the machine room of the lift — the winch with its hand wheel on, turning, the brake let off, the dial over
		// the drum, the instruction on the wall.
		server.runOnServer(HospitalClientChecks::machineTurning);
		look(context, server, dimension, me, variant, "hospital-lift", 129, WhiteHospital.TOP_Y, 19, 75.0F, 24.0F);

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Hospital ({}): Доктор Шелест and his lamp in the dark, a gurney, a stand knocked over, the lift's machine room", variant);
	}

	/**
	 * Stage 16, «Скриншоты ключевых мест и сцен в CI»: «Цех «Ржавчина»» — the coal store in the dark, the boiler hall with
	 * its first boiler fired, the casting hall from its west bay, the cupola fired by the pit, the bay from the crane's cab,
	 * the running belts of the gallery, a cloud of steam in the north aisle, the Stoker in the lit hall, the way to the
	 * airlock.
	 */
	private static void playFoundry(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start rust_foundry @a 1601 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		String place = context.computeOnClient(client -> ClientTrialState.hud().team().getFirst().place());

		if (!"map.polnoch.rust_foundry.room.checkpoint".equals(place)) {
			throw new AssertionError("the foundry starts at the checkpoint, the team row says " + place);
		}

		look(context, server, dimension, me, variant, "foundry-coal", 9, RustFoundry.GROUND_Y, 9, 135.0F, 8.0F);
		// «Растопка» done: the boiler fired, the lights and the belts on, the gates open.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "plant") && StealthClientChecks.round(s).foundry().running(), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		look(context, server, dimension, me, variant, "foundry-boiler", 25, RustFoundry.GROUND_Y, 9, 180.0F, 6.0F);
		look(context, server, dimension, me, variant, "foundry-hall", 33, RustFoundry.GROUND_Y, 37, -90.0F, -6.0F);
		look(context, server, dimension, me, variant, "foundry-gallery", 50, RustFoundry.GROUND_Y, 15, -78.0F, 12.0F);
		look(context, server, dimension, me, variant, "foundry-crane", 58, RustFoundry.TOP_Y, 23, -50.0F, 30.0F);
		// A cloud of steam out of the valve over the north aisle.
		server.runOnServer(s -> FoundryClientChecks.valve(s, "steam_1"));
		server.waitFor(s -> StealthClientChecks.round(s).foundry().steam() >= 40, TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "foundry-steam", 46, RustFoundry.GROUND_Y, 25, 114.0F, -4.0F);
		// The Stoker in the lit hall, eight blocks away, coming.
		server.runOnServer(s -> FoundryClientChecks.stoker(s, 60, 31, 90.0F));
		context.waitFor(client -> FoundryClientChecks.stokerSeen(client), TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "foundry-stoker", 52, RustFoundry.GROUND_Y, 31, -90.0F, 2.0F);
		server.runOnServer(EnemyClientChecks::clear);
		// «Форма» done: the flasks in the pit, the cupola fired.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> StealthClientChecks.round(s).isStageDone("mould"), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		look(context, server, dimension, me, variant, "foundry-cupola", 78, RustFoundry.GROUND_Y, 30, -55.0F, 4.0F);
		look(context, server, dimension, me, variant, "foundry-airlock", 48, RustFoundry.GROUND_Y, 46, 0.0F, 4.0F);
		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Foundry ({}): the coal store, the boiler fired, the casting hall, the belts, the crane, steam, the Stoker, the cupola, the airlock", variant);
	}

	/**
	 * Stage 17, «Скриншоты ключевых мест и сцен в CI»: «Архив «Тишина»» — the reading hall in the dark with its islands of
	 * lamplight, the cabinets of the catalogue and the hint of a drawer, the Librarian in the dark of the stacks, only her
	 * lenses glowing; the vault opened — the reading hall lit from its gallery, the creaky boards and a rattle book under the
	 * scale of silence, the Librarian with a finger to her lips, the labyrinth, a rack come down, the mobile stacks with the
	 * hint of a wheel; the hall of the post; the service passage as the lights go out.
	 */
	private static void playArchive(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start silence_archive @a 1701 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		String place = context.computeOnClient(client -> ClientTrialState.hud().team().getFirst().place());

		if (!"map.polnoch.silence_archive.room.vestibule".equals(place)) {
			throw new AssertionError("the archive starts in the vestibule, the team row says " + place);
		}

		context.waitFor(client -> ClientSilence.state().shown(), TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "archive-reading", 16, SilenceArchive.MIDDLE_Y, 24, -90.0F, 3.0F);
		look(context, server, dimension, me, variant, "archive-catalogue", 58, SilenceArchive.MIDDLE_Y, 29, 180.0F, 6.0F);
		// A slip read: the drawer says what is wanted.
		server.runOnServer(ArchiveClientChecks::readSlip);
		look(context, server, dimension, me, variant, "archive-drawer", 58, SilenceArchive.MIDDLE_Y, 26, 180.0F, 4.0F);
		// By the one lamp that burns in the clearing of the stacks: what there is to see of her before the vault has light.
		server.runOnServer(s -> ArchiveClientChecks.librarian(s, 31, SilenceArchive.LOWER_Y, 20, -90.0F, "idle@1.0"));
		context.waitFor(client -> ArchiveClientChecks.librarianSeen(client), TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "archive-librarian-dark", 35, SilenceArchive.LOWER_Y, 20, 90.0F, -2.0F);
		server.runOnServer(EnemyClientChecks::clear);
		// «Каталог» done: the seals are off, three departments have light.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "vault"), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		look(context, server, dimension, me, variant, "archive-gallery", 17, SilenceArchive.UPPER_Y, 24, -90.0F, 26.0F);
		// The risen boards by the south tables, a rattle book open among them, the scale of silence two thirds full.
		server.runOnServer(s -> ArchiveClientChecks.book(s, 39, SilenceArchive.MIDDLE_Y, 32));
		server.runOnServer(s -> StealthClientChecks.round(s).archive().setFloor(0.7));
		look(context, server, dimension, me, variant, "archive-silence", 39, SilenceArchive.MIDDLE_Y, 30, 0.0F, 42.0F);
		int scale = context.computeOnClient(client -> ClientSilence.state().percent());

		if (scale < 65 || context.computeOnClient(client -> ClientSilence.shown()) < 0.6F) {
			throw new AssertionError("the client shows the scale of silence as the server has it (70 %): " + scale);
		}

		server.runOnServer(s -> StealthClientChecks.round(s).archive().setFloor(0.0));
		// Two steps from the reading lamp of the table at x 33..38, z 20.
		server.runOnServer(s -> ArchiveClientChecks.librarian(s, 35, SilenceArchive.MIDDLE_Y, 22, 90.0F, "hush@0.8"));
		context.waitFor(client -> ArchiveClientChecks.librarianSeen(client), TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "archive-librarian", 32, SilenceArchive.MIDDLE_Y, 22, -90.0F, -2.0F);
		server.runOnServer(EnemyClientChecks::clear);
		look(context, server, dimension, me, variant, "archive-stacks", 45, SilenceArchive.LOWER_Y, 20, 90.0F, 2.0F);
		server.runOnServer(s -> StealthClientChecks.round(s).archive().collapse("collapse_3"));
		server.waitFor(s -> StealthClientChecks.round(s).archive().collapsed() == 1, TIMEOUT_TICKS);
		look(context, server, dimension, me, variant, "archive-collapse", 28, SilenceArchive.LOWER_Y, 20, 90.0F, 10.0F);
		look(context, server, dimension, me, variant, "archive-mobile", 59, SilenceArchive.LOWER_Y, 29, 180.0F, 2.0F);
		// «Дела» done: the dispatch.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "dispatch"), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		look(context, server, dimension, me, variant, "archive-post", 107, SilenceArchive.LOWER_Y, 47, 160.0F, -4.0F);
		// «Пневмопочта» done: hall after hall goes dark, the way out is by the red line.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> StealthClientChecks.round(s).isStageDone("post"), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		look(context, server, dimension, me, variant, "archive-service", 98, SilenceArchive.MIDDLE_Y, 6, 0.0F, 6.0F);
		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);

		if (context.computeOnClient(client -> ClientSilence.state().shown())) {
			throw new AssertionError("the scale of silence is put away with the round");
		}

		Polnoch.LOGGER.info("Archive ({}): the reading hall, the catalogue, the Librarian, the scale of silence, the stacks, the post, the service passage", variant);
	}

	/** A room the look of the Institute is judged by (stage 23): where the camera stands on the map and where it looks. */
	private record SampleRoom(String name, int x, int y, int z, float yaw, float pitch) {
	}

	/**
	 * «Образцовые комнаты» of the hospital: a ward, a corridor (the gallery of the wards), the procedure room, the morgue,
	 * the laboratory, a stairwell; since stage 24 the winter garden two floors high and the courtyard under snow.
	 */
	private static final List<SampleRoom> SAMPLE_ROOMS = List.of(
			new SampleRoom("ward", 68, WhiteHospital.GROUND_Y, 15, 180.0F, 6.0F),
			new SampleRoom("corridor", 74, WhiteHospital.GROUND_Y, 20, -95.0F, 4.0F),
			new SampleRoom("procedure", 89, WhiteHospital.GROUND_Y, 27, 145.0F, 12.0F),
			new SampleRoom("garden", 52, WhiteHospital.GROUND_Y, 39, 165.0F, -12.0F),
			new SampleRoom("courtyard", 59, WhiteHospital.GROUND_Y, 23, -45.0F, 0.0F),
			new SampleRoom("morgue", 111, WhiteHospital.BASEMENT_Y, 28, 150.0F, 8.0F),
			new SampleRoom("lab", 113, WhiteHospital.TOP_Y, 19, 90.0F, 8.0F),
			new SampleRoom("stairs", 103, WhiteHospital.GROUND_Y, 39, 180.0F, -18.0F));

	/**
	 * Stage 23, «Свой облик локаций: жуткая картинка целиком»: the sample rooms of the hospital, built of the Institute's
	 * own blocks, each in the dark before the power, through the night vision device, in a beam like the lamp of Доктор
	 * Шелест (level 15, ten blocks, 50°; from the player's eyes, so no enemy turns on the camera) and lit. The look of the
	 * Institute is judged by these frames (ART.md, «Окружение»): Full HD without the HUD, but for the night vision ones
	 * (the device's filter is a panel of the HUD, laid out for the window). The frames of v0.4.4 (hospital-ward, -lab,
	 * -morgue, atmo-lit) are the "before".
	 */
	private static void playSampleRooms(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start white_hospital @a 2301 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		int roundId = server.computeOnServer(s -> StealthClientChecks.round(s).id());
		context.getInput().pressKey(options -> options.keyToggleGui);

		for (SampleRoom room : SAMPLE_ROOMS) {
			film(context, server, dimension, me, variant, room, "dark");
		}

		// v0.5.1, «полоски света из-под дверей»: a ward lit behind its shut door — a strip of light on the floor of the dark
		// corridor, made by the round and lit by the client.
		HospitalClientChecks.DoorStrip strip = server.computeOnServer(s -> HospitalClientChecks.lightBehindDoor(s, 58, WhiteHospital.GROUND_Y, 20));
		server.waitFor(s -> HospitalClientChecks.stripUnder(s, strip.door()), TIMEOUT_TICKS);
		teleport(server, dimension, strip.feet(), strip.yaw(), 32.0F);
		context.waitTicks(30);
		TurntableClientChecks.film(context, "polnoch-" + variant + "-rooms-door-strip");
		server.runOnServer(s -> HospitalClientChecks.unlight(s, strip.light()));

		context.getInput().pressKey(options -> options.keyToggleGui);
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision() && ScreenEffects.applied()
				&& ScreenEffects.active().contains(ScreenEffects.NIGHT_VISION), TIMEOUT_TICKS);

		for (SampleRoom room : SAMPLE_ROOMS) {
			look(context, server, dimension, me, variant, "rooms-" + room.name() + "-nv", room.x(), room.y(), room.z(), room.yaw(), room.pitch());
		}

		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		context.getInput().pressKey(options -> options.keyToggleGui);

		for (SampleRoom room : SAMPLE_ROOMS) {
			teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, room.x(), room.y(), room.z())), room.yaw(), room.pitch());
			context.waitTicks(5);
			int computes = context.computeOnClient(client -> ClientLights.computes());
			server.runCommand("execute as " + me + " run polnoch light spot 15 10 50 " + roundId);
			context.waitFor(client -> ClientLights.computes() > computes, TIMEOUT_TICKS);
			context.waitTicks(20);
			TurntableClientChecks.film(context, "polnoch-" + variant + "-rooms-" + room.name() + "-lamp");
			server.runCommand("polnoch light clear " + roundId);
			context.waitFor(client -> ClientLights.litBlocks() == 0, TIMEOUT_TICKS);
		}

		// v0.5.1, «двери отличаются с первого взгляда»: in the same beam, a sealed door's red stencil cross and the yellow
		// band of a door with a card reader.
		for (DoorLock lock : List.of(DoorLock.SEALED, DoorLock.KEYCARD)) {
			HospitalClientChecks.DoorSpot door = server.computeOnServer(s -> HospitalClientChecks.lockedDoor(s, lock));
			teleport(server, dimension, door.feet(), door.yaw(), 0.0F);
			context.waitTicks(5);
			int computes = context.computeOnClient(client -> ClientLights.computes());
			server.runCommand("execute as " + me + " run polnoch light spot 15 10 50 " + roundId);
			context.waitFor(client -> ClientLights.computes() > computes, TIMEOUT_TICKS);
			context.waitTicks(20);
			TurntableClientChecks.film(context, "polnoch-" + variant + "-rooms-door-" + lock.id());
			server.runCommand("polnoch light clear " + roundId);
			context.waitFor(client -> ClientLights.litBlocks() == 0, TIMEOUT_TICKS);
		}

		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "lab") && SliceClientChecks.gateOpen(s), TIMEOUT_TICKS);
		server.runCommand("title @a clear");

		for (SampleRoom room : SAMPLE_ROOMS) {
			film(context, server, dimension, me, variant, room, "light");
		}

		context.getInput().pressKey(options -> options.keyToggleGui);
		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Sample rooms ({}): {} rooms of the hospital in the dark, through the night vision device, in a lamp's beam and lit",
				variant, SAMPLE_ROOMS.size());
	}

	/** Stage 24, part 3: a camera of the gallery — a type of place of the catalogue, the room filmed, where it stands and looks. */
	private record GallerySpot(String type, String room, int x, int y, int z, float yaw, float pitch) {
	}

	/** The cameras of the gallery of a map, as tools/gen_maps.py wrote them (maplib.gallery). */
	private static List<GallerySpot> gallery(String map) {
		try (InputStream stream = PolnochClientGameTest.class.getResourceAsStream("/polnoch-test/gallery/" + map + ".json")) {
			if (stream == null) {
				throw new AssertionError("no gallery of " + map + ": python tools/gen_maps.py writes it");
			}

			List<GallerySpot> spots = new ArrayList<>();

			for (JsonElement element : JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("spots")) {
				JsonObject spot = element.getAsJsonObject();
				JsonArray feet = spot.getAsJsonArray("feet");
				spots.add(new GallerySpot(spot.get("type").getAsString(), spot.get("room").getAsString(), feet.get(0).getAsInt(), feet.get(1).getAsInt(),
						feet.get(2).getAsInt(), spot.get("yaw").getAsFloat(), spot.get("pitch").getAsFloat()));
			}

			return spots;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Stage 24, part 3, «галерея CI: кадр каждого типа места на свету, в темноте и в ПНВ»: every type of place of the
	 * hospital's catalogue (53: the ward, the corridor of the wards, the padded room, the morgue…), its largest room from
	 * the spot of it that sees the most (maplib.gallery), in the dark before the power, through the night vision device
	 * and with the power on, without the HUD, in the window of the test. Not compared with references: CI lays the frames
	 * out in sheets, one a light, and names the pairs of places that look alike (tools/ci/gallery.py) — «кадры галереи не
	 * похожи друг на друга» of the roadmap. Stage 16: the places of «Цех «Ржавчина»» too, their types marked rust_ — in the
	 * same sheets, so a place of the foundry that looks like one of the hospital is named as well («свой облик зоны»);
	 * stage 17: and those of «Архив «Тишина»», marked silence_.
	 */
	private static void playGallery(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		playGallery(context, server, connection, variant, "white_hospital", 2403, "", "lab", false);
		playGallery(context, server, connection, variant, "rust_foundry", 1602, "rust_", "plant", false);
		// The script gives the dispatch its light a stage later: here it burns with the rest.
		playGallery(context, server, connection, variant, "silence_archive", 1702, "silence_", "vault", true);
	}

	/**
	 * The gallery of one map: its types of places named with {@code prefix}, lit when the power section {@code lit} is;
	 * {@code everything} — with every other section switched on by hand.
	 */
	private static void playGallery(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant, String map,
			long seed, String prefix, String lit, boolean everything) {
		List<GallerySpot> spots = gallery(map);
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runCommand("polnoch trial start " + map + " @a " + seed + " no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		context.getInput().pressKey(options -> options.keyToggleGui);

		for (GallerySpot spot : spots) {
			look(context, server, dimension, me, variant, "gallery-" + prefix + spot.type() + "-dark", spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch());
		}

		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision() && ScreenEffects.applied()
				&& ScreenEffects.active().contains(ScreenEffects.NIGHT_VISION), TIMEOUT_TICKS);

		for (GallerySpot spot : spots) {
			look(context, server, dimension, me, variant, "gallery-" + prefix + spot.type() + "-nv", spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch());
		}

		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, lit), TIMEOUT_TICKS);

		if (everything) {
			server.runOnServer(s -> StealthClientChecks.round(s).power().set("*", true));
		}

		server.runCommand("title @a clear");

		for (GallerySpot spot : spots) {
			look(context, server, dimension, me, variant, "gallery-" + prefix + spot.type() + "-lit", spot.x(), spot.y(), spot.z(), spot.yaw(), spot.pitch());
		}

		context.getInput().pressKey(options -> options.keyToggleGui);
		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Gallery ({}): {} types of places of {} in the dark, through the night vision device and lit", variant, spots.size(), map);
	}

	/** A frame of a sample room in Full HD (the HUD is hidden by the caller). */
	private static void film(ClientGameTestContext context, TestServerContext server, String dimension, String me, String variant, SampleRoom room,
			String condition) {
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, room.x(), room.y(), room.z())), room.yaw(), room.pitch());
		server.runCommand("polnoch gear battery " + me + " 100");
		context.waitTicks(15);
		TurntableClientChecks.film(context, "polnoch-" + variant + "-rooms-" + room.name() + "-" + condition);
	}

	/**
	 * Stage 9, «Атмосфера: тьма, шейдеры, помутнение», in the hospital (the zone with a look of its own): a frame before
	 * and after every effect —
	 * the darkness of the zone with the brightness slider at its brightest (the slider does not help), the spotlight and
	 * the lamp of Доктор Шелест lighting the corridor (dynamic light from the light field), the lit corridor with the
	 * zone's grade, faulty lamps that flicker (and do not with «без мерцания»), the emergency lamps of a floor whose breaker
	 * went down, the night vision device as a post effect (the old HUD filter as "before", a low battery, the same without
	 * flicker), wounds draining the colour, a blow, a chase, a grab (the camera shakes, and does not with «без тряски»),
	 * the gas (a teammate as a shadow, a phantom, false sounds, the antidote), the settings of the effects with real clicks
	 * and the strength at half. The hiding spots (the locker's louvres, the crate, under the cot) are in the stealth part.
	 */
	private static void playAtmosphere(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		// The test teammate plays too: to a clouded player it is a shadow.
		server.runOnServer(s -> TestPlayers.join(s, TEAMMATE));
		server.runCommand("polnoch trial start white_hospital @a 1509 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		int roundId = server.computeOnServer(s -> StealthClientChecks.round(s).id());
		context.waitFor(client -> ClientZone.received() && ClientZone.inside(client), TIMEOUT_TICKS);
		int g = WhiteHospital.GROUND_Y;

		// The darkness, the slider of brightness at its brightest: before (the game's picture) and after.
		context.runOnClient(client -> {
			client.options.gamma().set(1.0);
			ClientZone.release(true);
			ScreenEffects.disable(true);
		});
		look(context, server, dimension, me, variant, "atmo-dark-before", 81, g, 19, -90.0F, 4.0F);
		context.runOnClient(client -> {
			ClientZone.release(false);
			ScreenEffects.disable(false);
		});
		context.waitFor(client -> ScreenEffects.applied(), TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-atmo-dark");
		float brightness = context.computeOnClient(client -> client.gameRenderer.gameRenderState().lightmapRenderState.brightness);

		if (brightness != 0.0F || !context.computeOnClient(client -> ScreenEffects.active().contains(ScreenEffects.WORLD))) {
			throw new AssertionError("inside the zone the brightness must be held at the darkest (" + brightness + ") and polnoch:world must run: "
					+ context.computeOnClient(client -> ScreenEffects.active()));
		}

		context.runOnClient(client -> client.options.gamma().set(0.5));

		// The spotlight of /polnoch light: the corridor is lit by it, as the visibility is counted.
		int computes = context.computeOnClient(client -> ClientLights.computes());
		server.runCommand("execute as " + me + " run polnoch light spot 15 16 40 " + roundId);
		context.waitFor(client -> ClientLights.computes() > computes && ClientLights.litBlocks() > 40, TIMEOUT_TICKS);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-atmo-spot");
		int spotLit = context.computeOnClient(client -> ClientLights.litBlocks());
		server.runCommand("polnoch light clear " + roundId);
		context.waitFor(client -> ClientLights.litBlocks() == 0, TIMEOUT_TICKS);

		// The lamp of Доктор Шелест, turned on the player eight blocks down the gallery of the wards (its lit stretch
		// between two lamps: the orderlies of the frames below have to see the player).
		server.runOnServer(s -> HospitalClientChecks.host(s, 89, 19, 90.0F, false));
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 81, g, 19)), -90.0F, 6.0F);
		context.waitFor(client -> HospitalClientChecks.hostSeen(client) && ClientLights.litBlocks() > 20, TIMEOUT_TICKS);
		// The lit sections are built again with the lamp's light (as for the host's frames of the hospital part).
		context.waitTicks(25);
		context.takeScreenshot("polnoch-" + variant + "-atmo-lamp");
		server.runOnServer(EnemyClientChecks::clear);
		context.waitFor(client -> ClientLights.litBlocks() == 0, TIMEOUT_TICKS);

		// The power: the corridor lit, the zone's cold grade — before and after.
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "lab") && SliceClientChecks.gateOpen(s), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		context.runOnClient(client -> {
			ClientZone.release(true);
			ScreenEffects.disable(true);
		});
		look(context, server, dimension, me, variant, "atmo-lit-before", 81, g, 19, -90.0F, 4.0F);
		context.runOnClient(client -> {
			ClientZone.release(false);
			ScreenEffects.disable(false);
		});
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-atmo-lit");

		// Faulty lamps flicker (one lamp in two, for the test); with «без мерцания» they burn.
		context.runOnClient(client -> LampFlicker.forceShare(0.5F));
		int flickers = context.computeOnClient(client -> LampFlicker.flickers());
		context.waitFor(client -> LampFlicker.flickers() > flickers, TIMEOUT_TICKS);
		context.runOnClient(client -> FxSettings.setNoFlicker(true));
		context.waitTicks(2);
		int calm = context.computeOnClient(client -> LampFlicker.flickers());
		context.waitTicks(100);

		if (context.computeOnClient(client -> LampFlicker.flickers()) != calm || context.computeOnClient(client -> LampFlicker.out()) != 0) {
			throw new AssertionError("«без мерцания»: no lamp may go out, " + (context.computeOnClient(client -> LampFlicker.flickers()) - calm)
					+ " did, " + context.computeOnClient(client -> LampFlicker.out()) + " are out");
		}

		context.runOnClient(client -> {
			FxSettings.setNoFlicker(false);
			LampFlicker.forceShare(0.0F);
		});

		// The breaker of the ground floor goes down: its emergency lamps (dim, red, of the light field).
		Vec3 emergency = server.computeOnServer(AtmosphereClientChecks::emergencyOnGround);
		Vec3 stand = server.computeOnServer(s -> AtmosphereClientChecks.standNear(s, emergency));
		teleport(server, dimension, stand, 0.0F, 0.0F);
		context.waitTicks(10);
		lookAt(context, emergency.add(0.0, -1.2, 0.0));
		context.waitFor(client -> ClientLights.sources().stream().anyMatch(light -> light.color() == 0xFF2614) && ClientLights.litBlocks() > 0,
				TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-atmo-emergency");

		// The night vision device: the old HUD filter ("simple effects") as before, the post effect after, a low battery
		// with and without flicker.
		context.runOnClient(client -> FxSettings.setSimple(true));
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> ClientGear.state(client.player).nightVision() && ScreenEffects.fallback(), TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-atmo-nv-before");
		context.runOnClient(client -> FxSettings.setSimple(false));
		context.waitFor(client -> ScreenEffects.applied() && ScreenEffects.active().contains(ScreenEffects.NIGHT_VISION), TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-atmo-nv");
		server.runCommand("polnoch gear battery " + me + " 4");
		context.waitFor(client -> ClientGear.state(client.player).flicker(), TIMEOUT_TICKS);
		context.waitFor(client -> FxParams.get(FxParams.NIGHT, 1) > 0.5F && FxParams.get(FxParams.NIGHT, 2) < 0.5F, TIMEOUT_TICKS);
		context.takeScreenshot("polnoch-" + variant + "-atmo-nv-low");
		context.runOnClient(client -> FxSettings.setNoFlicker(true));
		context.waitTicks(4);

		if (context.computeOnClient(client -> FxParams.get(FxParams.NIGHT, 1) + FxParams.get(FxParams.NIGHT, 2) + FxParams.get(FxParams.NIGHT_2, 1)) > 0.0F) {
			throw new AssertionError("«без мерцания»: the device on a low battery neither tears nor drops out");
		}

		context.takeScreenshot("polnoch-" + variant + "-atmo-nv-low-calm");
		context.runOnClient(client -> FxSettings.setNoFlicker(false));
		server.runCommand("polnoch gear battery " + me + " 100");
		context.getInput().pressKey(ClientGear.nightVisionKey());
		context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
		server.runOnServer(s -> StealthClientChecks.round(s).power().set("ground", true));

		// Wounds drain the colour: intact, wounded, badly wounded.
		look(context, server, dimension, me, variant, "atmo-intact", 81, g, 19, -90.0F, 4.0F);
		server.runCommand("polnoch trial role " + me + " wounded");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::stage).orElse(HealthStage.INTACT) == HealthStage.WOUNDED, TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-atmo-wounded");
		server.runCommand("polnoch trial role " + me + " badly_wounded");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::stage).orElse(HealthStage.INTACT) == HealthStage.BADLY_WOUNDED,
				TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-atmo-badly-wounded");

		// A blow: a red flash.
		server.runCommand("polnoch trial role " + me + " intact");
		context.waitTicks(60);
		int blows = context.computeOnClient(client -> ScreenEffects.blows());
		float before = context.computeOnClient(client -> client.player.getHealth());
		server.runCommand("damage " + me + " 3");

		for (int tick = 0; tick < 100 && context.computeOnClient(client -> ScreenEffects.blows()) == blows; tick++) {
			context.waitTick();
		}

		if (context.computeOnClient(client -> ScreenEffects.blows()) == blows) {
			throw new AssertionError("a blow flashes: health " + before + " -> " + context.computeOnClient(client -> client.player.getHealth())
					+ ", hurt time " + context.computeOnClient(client -> client.player.hurtTime));
		}

		context.takeScreenshot("polnoch-" + variant + "-atmo-hit");
		server.runCommand("polnoch trial role " + me + " intact");

		// A chase and a grab: the picture closes in, a flash, the camera shakes.
		server.runOnServer(s -> AtmosphereClientChecks.orderly(s, 88, 19, 90.0F));
		context.waitFor(client -> ClientStealth.state(client.player).hunted() == StealthState.HUNT_CHASE, TIMEOUT_TICKS);
		context.waitTicks(6);
		context.takeScreenshot("polnoch-" + variant + "-atmo-chase");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::grabbed).orElse(false), TIMEOUT_TICKS);
		context.takeScreenshot("polnoch-" + variant + "-atmo-grab");
		float shaking = context.computeOnClient(client -> Shake.now(client.player.tickCount, 0.0F));
		server.runOnServer(EnemyClientChecks::clear);
		server.runCommand("polnoch trial role " + me + " intact");
		context.waitFor(client -> !ClientBody.state(client.player).map(BodyState::grabbed).orElse(false), TIMEOUT_TICKS);

		if (shaking <= 0.0F) {
			throw new AssertionError("a grab shakes the camera");
		}

		// «Без тряски»: the same grab, the camera still.
		context.runOnClient(client -> FxSettings.setNoShake(true));
		context.waitTicks(200);
		server.runOnServer(s -> AtmosphereClientChecks.orderly(s, 85, 19, 90.0F));
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::grabbed).orElse(false), TIMEOUT_TICKS);
		float still = context.computeOnClient(client -> Shake.now(client.player.tickCount, 0.0F));
		server.runOnServer(EnemyClientChecks::clear);
		server.runCommand("polnoch trial role " + me + " intact");
		context.runOnClient(client -> FxSettings.setNoShake(false));

		if (still != 0.0F) {
			throw new AssertionError("«без тряски»: a grab does not shake the camera, it shook " + still);
		}

		// The gas: a teammate in front, then the same clouded — a shadow; a phantom; false sounds; the antidote.
		server.runOnServer(s -> AtmosphereClientChecks.teammateAhead(s, 85, 19));
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 81, g, 19)), -90.0F, 4.0F);
		context.waitFor(client -> client.level.players().stream().anyMatch(player -> player.getName().getString().equals(TEAMMATE)), TIMEOUT_TICKS);
		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-atmo-teammate");
		int seen = context.computeOnClient(client -> Clouding.seen());
		int heard = context.computeOnClient(client -> Clouding.heard());
		server.runCommand("polnoch gear cloud " + me + " 40");
		context.waitFor(client -> Clouding.level() > 0.95F && ScreenEffects.active().contains(ScreenEffects.CLOUDING), TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-atmo-clouded");

		if (!context.computeOnClient(client -> Clouding.shadows())) {
			throw new AssertionError("clouded, a teammate is a shadow");
		}

		context.waitFor(client -> Clouding.phantoms() > 0, 20 * 25);
		context.waitTicks(3);
		context.takeScreenshot("polnoch-" + variant + "-atmo-phantom");
		context.waitFor(client -> Clouding.heard() > heard, 20 * 25);
		server.runOnServer(s -> AtmosphereClientChecks.cure(s, me));
		context.waitFor(client -> Clouding.level() == 0.0F && Clouding.phantoms() == 0 && !ScreenEffects.active().contains(ScreenEffects.CLOUDING),
				TIMEOUT_TICKS);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-atmo-antidote");
		int phantoms = context.computeOnClient(client -> Clouding.seen()) - seen;

		// The settings of the effects: their key, real clicks — strength down to half, no flicker, no shake, simple and
		// back; wounded at half strength.
		context.getInput().pressKey(ScreenEffects.settingsKey());

		for (int tick = 0; tick < 40 && !context.computeOnClient(client -> client.gui.screen() instanceof FxSettingsScreen); tick++) {
			context.waitTick();
		}

		String opened = context.computeOnClient(client -> client.gui.screen() == null ? "nothing" : client.gui.screen().getClass().getName());

		if (!opened.equals(FxSettingsScreen.class.getName())) {
			throw new AssertionError("the key of the effects opens their settings, it opened " + opened + " (another key on it?)");
		}

		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-atmo-settings");
		context.clickScreenButton(FxSettingsScreen.STRENGTH);
		context.clickScreenButton(FxSettingsScreen.STRENGTH);
		context.clickScreenButton(FxSettingsScreen.FLICKER);
		context.clickScreenButton(FxSettingsScreen.SHAKE);
		context.clickScreenButton(FxSettingsScreen.SIMPLE);
		boolean clicked = context.computeOnClient(client -> FxSettings.strength() == 0.5F && FxSettings.noFlicker() && FxSettings.noShake()
				&& FxSettings.simple() && ScreenEffects.fallback());
		context.clickScreenButton(FxSettingsScreen.FLICKER);
		context.clickScreenButton(FxSettingsScreen.SHAKE);
		context.clickScreenButton(FxSettingsScreen.SIMPLE);
		context.clickScreenButton(FxSettingsScreen.DONE);
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);

		if (!clicked || context.computeOnClient(client -> FxSettings.noFlicker() || FxSettings.noShake() || FxSettings.simple())) {
			throw new AssertionError("the buttons of the settings switch the settings");
		}

		server.runCommand("polnoch trial role " + me + " wounded");
		context.waitFor(client -> ClientBody.state(client.player).map(BodyState::stage).orElse(HealthStage.INTACT) == HealthStage.WOUNDED, TIMEOUT_TICKS);
		context.waitTicks(30);
		context.takeScreenshot("polnoch-" + variant + "-atmo-strength-half");
		float half = context.computeOnClient(client -> FxParams.get(FxParams.SENSES, 0));
		context.runOnClient(client -> FxSettings.reset());

		if (half < 0.12F || half > 0.18F) {
			throw new AssertionError("wounded at half strength the colour drains half as much (0.15), got " + half);
		}

		Polnoch.LOGGER.info("Atmosphere ({}): the zone's darkness, a spotlight ({} blocks lit), the host's lamp, the lit corridor, faulty lamps, "
				+ "emergency lamps, night vision, wounds, a blow, a chase and a grab, the gas ({} phantoms), the settings", variant, spotLit, phantoms);
		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
	}

	/**
	 * Stage 10, «Звук и музыка», in the hospital (its rooms have reverberations of their own). What the round says the
	 * player's situation is, the client's music follows, with a frame of the overlay of the sound for each. First what
	 * needs no enemy, while the script of the trial has its say: the announcer's own words of the intro (the subtitle, the
	 * music a step back under the voice); calm in the dark; the power on (the accents of the stage and of the power, the
	 * mains instead of the wind); the acoustics (a slam behind the closed door of the ward comes in through the doorway,
	 * muffled; through the open door, clear; into a locker, dull); the round's own footsteps instead of the game's; the
	 * breath in a locker; everything far away when unconscious; the microphone as a noise (fed by the test: CI has no
	 * device). Then an orderly: tension with it near; «услышали» when it turns to the player's voice and says so (the
	 * subtitles); a chase with its accent and the orderly's shout; a search when the player is gone, and «отбой» when the
	 * orderly is. Last, the settings of the sound with real clicks, and the end of the round.
	 */
	private static void playSound(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		// The test teammate plays too: the round goes on while the player lies unconscious.
		server.runOnServer(s -> TestPlayers.join(s, TEAMMATE));
		server.runCommand("polnoch trial start white_hospital @a 1510 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> {
			client.options.chatVisibility().set(ChatVisiblity.HIDDEN);
			SoundHud.setOverlay(true);
			SoundSettings.setSubtitles(true);
		});
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		int g = WhiteHospital.GROUND_Y;
		Vec3 corridor = server.computeOnServer(s -> SliceClientChecks.feet(s, 81, g, 19));
		MusicDirector.Layer calm = MusicDirector.Layer.CALM;
		MusicDirector.Layer tense = MusicDirector.Layer.TENSION;
		MusicDirector.Layer search = MusicDirector.Layer.SEARCH;
		MusicDirector.Layer chase = MusicDirector.Layer.CHASE;
		MusicDirector.Layer hiding = MusicDirector.Layer.HIDING;
		MusicDirector.Layer downed = MusicDirector.Layer.DOWNED;
		teleport(server, dimension, corridor, -90.0F, 4.0F);

		// The announcer opens the trial (the script's own `say`): the line on the air as text under the plate of the
		// broadcast, the music a step back as it comes (for two seconds: nobody speaks since 0.4.4, so the music has no
		// voice to make room for — the dip only draws the eye). The listener is in the corridor by then (the ears follow
		// the camera a frame or two after a teleport): the frame names its echo. The frame is of the first line, which
		// stays as long as it takes to read. Nothing else is on the screen: what was said as the round before ended (the
		// part before this one finished seconds ago) went with that round.
		String intro = "announcer.white_hospital.scene_intro_speaker";
		awaitSound(context, "the announcer opens the trial, alone on the screen, and the music stepped back", client -> MusicDirector.deepestDuck() < 0.65F
				&& ClientAcoustics.room().equals("room_ward_gallery")
				&& ClientVoice.subtitles().stream().anyMatch(subtitle -> subtitle.line().equals(intro + "1") && subtitle.entity() < 0)
				&& ClientVoice.subtitles().stream().allMatch(subtitle -> subtitle.line().startsWith(intro)));
		server.runCommand("title @a clear");
		context.waitTicks(2);
		context.takeScreenshot("polnoch-" + variant + "-sound-announcer");
		context.runOnClient(client -> SoundSettings.setSubtitles(false));

		// Calm, in the dark of the gallery of the wards: the low pad, the wind in the ducts.
		awaitSound(context, "calm in the dark corridor", client -> MusicDirector.on() && MusicDirector.mood() == Mood.CALM
				&& MusicDirector.gain(calm) > 0.95F && MusicDirector.sounding(calm) && MusicDirector.leading() == calm && MusicDirector.gain(chase) == 0.0F
				&& ClientAcoustics.active(client) && ClientAcoustics.room().equals("room_ward_gallery") && ClientAcoustics.reverb().equals("corridor")
				&& StateSounds.dark() > 0.6F && StateSounds.lit() < 0.4F);
		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-sound-calm");

		// The power: the stage is done and the lamps come on (their accents), the mains hum instead of the wind.
		int stages = context.computeOnClient(client -> MusicDirector.cues(SoundCue.STAGE));
		int tasks = context.computeOnClient(client -> MusicDirector.cues(SoundCue.TASK));
		int powers = context.computeOnClient(client -> MusicDirector.cues(SoundCue.POWER_ON));
		server.runCommand("polnoch trial next_stage");
		server.waitFor(s -> HospitalClientChecks.lit(s, "lab") && SliceClientChecks.gateOpen(s), TIMEOUT_TICKS);
		server.runCommand("title @a clear");
		awaitSound(context, "the power is on: the accents of the stage and of the power, the hum of the lit building", client ->
				MusicDirector.cues(SoundCue.STAGE) == stages + 1 && MusicDirector.cues(SoundCue.POWER_ON) > powers && StateSounds.lit() > 0.6F
						&& StateSounds.dark() < 0.4F);

		if (context.computeOnClient(client -> MusicDirector.cues(SoundCue.TASK)) != tasks) {
			throw new AssertionError("a stage done is one accent, not one more for each of its tasks");
		}

		// A slam in the ward, heard in the corridor: through the doorway of the ward, muffled by its closed door.
		ClientAcoustics.Heard shut = slam(context, server);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-sound-acoustics");
		// The door open: the same way, nothing in it.
		server.runOnServer(s -> SoundClientChecks.wardDoor(s, DoorOpening.OPEN));
		context.waitTicks(10);
		ClientAcoustics.Heard open = slam(context, server);
		server.runOnServer(s -> SoundClientChecks.wardDoor(s, DoorOpening.CLOSED));
		context.waitTicks(10);
		String effects = context.computeOnClient(client -> ClientAcoustics.effects());
		int filtered = context.computeOnClient(client -> ClientAcoustics.filtered());

		if (shut.portals() != 1 || open.portals() != 1 || shut.blocked() < 3.0 || open.blocked() != 0.0 || Math.abs(shut.cost() - open.cost() - shut.blocked()) > 0.01
				|| open.cost() < open.direct() + 0.5 || open.gainHf() < 0.6F || shut.gainHf() > open.gainHf() * 0.6F) {
			throw new AssertionError("a slam in the ward comes into the corridor through its doorway — clear with the door open, muffled with it shut: "
					+ "open " + open + ", shut " + shut);
		}

		if (!effects.equals("ready") || filtered == 0) {
			throw new AssertionError("the filters and the reverberation of the acoustics must work on this device: " + effects + ", " + filtered
					+ " sounds filtered");
		}

		// The round's own footsteps: the game's are not played, the round's come over the network, by the floor and the gait.
		int silenced = context.computeOnClient(client -> ClientAcoustics.silenced());
		int steps = context.computeOnClient(client -> ClientAcoustics.lastOf("step.").map(ClientAcoustics.Heard::serial).orElse(0));
		context.getInput().holdKey(options -> options.keyUp);
		awaitSound(context, "the round's footsteps instead of the game's", client -> ClientAcoustics.silenced() > silenced
				&& ClientAcoustics.lastOf("step.").map(ClientAcoustics.Heard::serial).orElse(0) > steps);
		context.getInput().releaseKey(options -> options.keyUp);
		String step = context.computeOnClient(client -> ClientAcoustics.lastOf("step.").orElseThrow().sound().getPath());

		if (!step.endsWith(".walk")) {
			throw new AssertionError("a walking player's step is a walking step, heard " + step);
		}

		// In a locker of the gallery: the music all but leaves, the player's own quick breath stays, and the slam in the
		// ward is dull.
		BlockPos locker = server.computeOnServer(s -> EnemyClientChecks.cell(s, 90, g, 18));
		teleport(server, dimension, Vec3.atBottomCenterOf(locker.south()), 180.0F, 0.0F);
		context.waitTicks(10);
		hideIn(context, server, me, locker.above(), HidingKind.LOCKER);
		awaitSound(context, "hidden in a locker", client -> MusicDirector.mood() == Mood.CALM && MusicDirector.gain(hiding) > 0.7F
				&& MusicDirector.gain(calm) < 0.4F && MusicDirector.leading() == hiding && StateSounds.hidingBreath() > 0.9F);
		context.takeScreenshot("polnoch-" + variant + "-sound-hiding");
		ClientAcoustics.Heard shutIn = slam(context, server);

		if (shutIn.portals() != 1 || shutIn.gainHf() > shut.gainHf() * 0.6F) {
			throw new AssertionError("shut in a locker a player hears everything dull: " + shutIn + " against " + shut + " in the corridor");
		}

		leaveHiding(context, server, me);
		awaitSound(context, "out of the locker", client -> MusicDirector.gain(hiding) < 0.05F && StateSounds.hidingBreath() < 0.05F
				&& MusicDirector.gain(calm) > 0.9F);

		// Unconscious: everything far away, the accent of going down.
		teleport(server, dimension, corridor, -90.0F, 4.0F);
		context.waitTicks(10);
		int down = context.computeOnClient(client -> MusicDirector.cues(SoundCue.DOWN));
		server.runCommand("polnoch trial role " + me + " downed");
		awaitSound(context, "unconscious", client -> MusicDirector.mood() == Mood.DOWNED && MusicDirector.cues(SoundCue.DOWN) == down + 1
				&& MusicDirector.gain(downed) > 0.9F && MusicDirector.leading() == downed && MusicDirector.gain(calm) < 0.2F);
		ClientAcoustics.Heard faint = slam(context, server);
		context.takeScreenshot("polnoch-" + variant + "-sound-downed");

		if (faint.gainHf() > shut.gainHf() * 0.5F) {
			throw new AssertionError("an unconscious player hears everything dulled: " + faint + " against " + shut);
		}

		server.runCommand("polnoch trial role " + me + " intact");
		awaitSound(context, "on the feet again", client -> MusicDirector.mood() == Mood.CALM && MusicDirector.gain(downed) < 0.05F
				&& MusicDirector.gain(calm) > 0.9F);

		// The microphone as a noise: the test feeds the meter (CI has no device), the loudness goes to the server, the
		// round makes a voice of it.
		long noises = server.computeOnServer(StealthClientChecks::noiseCount);
		int payloads = context.computeOnClient(client -> MicInput.payloads());
		context.runOnClient(client -> {
			SoundSettings.setMicrophone(true);
			MicInput.feed(0.9F, 400);
		});
		awaitSound(context, "the microphone is heard", client -> MicInput.payloads() > payloads + 1 && MicInput.heard() && MicInput.status().equals("test")
				&& MicInput.level() > 0.85F);
		server.waitFor(s -> StealthClientChecks.made(s, noises, NoiseKind.VOICE), TIMEOUT_TICKS);
		context.takeScreenshot("polnoch-" + variant + "-sound-mic");
		float loudness = context.computeOnClient(client -> MicInput.sent());
		double radius = server.computeOnServer(s -> StealthClientChecks.round(s).noisesSince(noises).stream().filter(noise -> noise.kind() == NoiseKind.VOICE)
				.mapToDouble(Noise::radius).max().orElse(0.0));

		if (loudness < 0.85F || radius < 20.0) {
			throw new AssertionError("a shout at the top of the meter carries as far as a voice does: loudness " + loudness + ", radius " + radius);
		}

		// Quieter than the threshold nothing is sent.
		context.runOnClient(client -> MicInput.feed(0.2F, 400));
		context.waitTicks(30);
		int quiet = context.computeOnClient(client -> MicInput.payloads());
		context.waitTicks(30);

		if (context.computeOnClient(client -> MicInput.payloads()) != quiet || context.computeOnClient(client -> MicInput.heard())) {
			throw new AssertionError("a murmur under the threshold is not sent to the server");
		}

		context.runOnClient(client -> {
			SoundSettings.setMicrophone(false);
			MicInput.feed(0.0F, 0);
		});

		// Tension: an orderly eight blocks away, its back turned. Nobody knows about the player, and the music already does.
		server.runOnServer(s -> AtmosphereClientChecks.orderly(s, 89, 19, -90.0F));
		awaitSound(context, "tension with an orderly near", client -> MusicDirector.mood() == Mood.TENSION && MusicDirector.gain(tense) > 0.55F
				&& MusicDirector.leading() == tense && EnemyClientChecks.orderlySeen(client));
		float near = context.computeOnClient(client -> MusicDirector.tension());

		if (near < 0.3F || near > 0.55F || context.computeOnClient(client -> ClientStealth.state(client.player).hunted()) != StealthState.HUNT_NONE) {
			throw new AssertionError("an orderly eight blocks away that knows nothing is a tension of 0.4, not a hunt: " + soundPicture(context));
		}

		context.waitTicks(10);
		context.takeScreenshot("polnoch-" + variant + "-sound-tension");

		// The player speaks: the orderly hears, says so and turns — the accent «услышали», its line in the subtitles. The
		// script of the trial keeps off the air meanwhile: the frames are of the orderly's words alone.
		server.runOnServer(s -> StealthClientChecks.round(s).sound().muteAir(true));
		server.waitFor(SoundClientChecks::airFree, TIMEOUT_TICKS);
		awaitSound(context, "the air is silent and the music is back", client -> !ClientVoice.onAir() && ClientVoice.subtitles().isEmpty()
				&& MusicDirector.duck() > 0.95F);
		context.runOnClient(client -> SoundSettings.setSubtitles(true));
		int heard = context.computeOnClient(client -> MusicDirector.cues(SoundCue.HEARD));
		int spotted = context.computeOnClient(client -> MusicDirector.cues(SoundCue.SPOTTED));
		int lines = context.computeOnClient(client -> ClientVoice.lines());
		server.runCommand("polnoch trial voice " + me + " 0.6");
		awaitSound(context, "the orderly heard the voice and said so", client -> MusicDirector.cues(SoundCue.HEARD) == heard + 1
				&& ClientVoice.lines() > lines && ClientVoice.subtitles().stream().anyMatch(subtitle -> subtitle.line().startsWith("orderly.")));
		context.takeScreenshot("polnoch-" + variant + "-sound-heard");
		String said = context.computeOnClient(client -> ClientVoice.heard().getLast());

		if (!said.equals("orderly.alert") && !said.equals("orderly.investigate")) {
			throw new AssertionError("an orderly that hears a voice says it heard something, it said " + said);
		}

		// An orderly that looks their way from seven blocks (as in the atmosphere part): the chase at once, its accent, the
		// orderly's shout.
		server.runOnServer(EnemyClientChecks::clear);
		awaitSound(context, "the first orderly's words are off the screen", client -> ClientVoice.subtitles().isEmpty());
		server.runOnServer(s -> AtmosphereClientChecks.orderly(s, 88, 19, 90.0F));
		awaitSound(context, "a chase", client -> MusicDirector.mood() == Mood.CHASE && MusicDirector.cues(SoundCue.SPOTTED) == spotted + 1
				&& ClientVoice.subtitles().stream().anyMatch(subtitle -> subtitle.line().equals("orderly.spotted") && subtitle.entity() >= 0));
		// Its layer comes in a quarter of a second, long before the orderly covers seven blocks: the frame is of the chase,
		// not of the tension it broke.
		awaitSound(context, "the layer of the chase leads", client -> MusicDirector.gain(chase) > 0.9F && MusicDirector.leading() == chase
				&& MusicDirector.sounding(chase));
		context.takeScreenshot("polnoch-" + variant + "-sound-chase");
		// Gone before it gets there: to the floor above.
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 74, WhiteHospital.UPPER_Y, 19)), -90.0F, 4.0F);
		int lost = context.computeOnClient(client -> MusicDirector.cues(SoundCue.LOST));
		awaitSound(context, "a search: the orderly lost the player", client -> MusicDirector.mood() == Mood.SEARCH
				&& MusicDirector.cues(SoundCue.LOST) == lost + 1 && MusicDirector.gain(search) > 0.9F && MusicDirector.leading() == search
				&& MusicDirector.gain(chase) < 0.3F);
		context.runOnClient(client -> SoundSettings.setSubtitles(false));
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-sound-search");

		// The orderly is gone: the search holds a moment, then «отбой», and calm again.
		int clear = context.computeOnClient(client -> MusicDirector.cues(SoundCue.CLEAR));
		server.runOnServer(EnemyClientChecks::clear);
		awaitSound(context, "all clear", client -> MusicDirector.mood() == Mood.CALM && MusicDirector.cues(SoundCue.CLEAR) == clear + 1
				&& MusicDirector.gain(search) < 0.05F && MusicDirector.gain(calm) > 0.9F);
		server.runOnServer(s -> StealthClientChecks.round(s).sound().muteAir(false));
		teleport(server, dimension, corridor, -90.0F, 4.0F);
		context.waitTicks(10);

		// The settings of the sound: their key, real clicks.
		context.getInput().pressKey(ClientSound.settingsKey());

		for (int tick = 0; tick < 40 && !context.computeOnClient(client -> client.gui.screen() instanceof SoundSettingsScreen); tick++) {
			context.waitTick();
		}

		String opened = context.computeOnClient(client -> client.gui.screen() == null ? "nothing" : client.gui.screen().getClass().getName());

		if (!opened.equals(SoundSettingsScreen.class.getName())) {
			throw new AssertionError("the key of the sound opens its settings, it opened " + opened + " (another key on it?)");
		}

		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-sound-settings");
		// The window of the test is the narrowest a player has: every text of the screen fits next to its button at full
		// size, in Russian as well as in the English the test plays in (the font measures both).
		String tight = context.computeOnClient(client -> client.gui.screen() instanceof SoundSettingsScreen screen ? SoundClientChecks.tight(screen)
				: "the screen is gone");

		if (!tight.isEmpty()) {
			throw new AssertionError("every text of the sound settings fits next to its button in every language: " + tight);
		}

		context.clickScreenButton(SoundSettingsScreen.MUSIC);
		context.clickScreenButton(SoundSettingsScreen.SUBTITLES);
		context.clickScreenButton(SoundSettingsScreen.ACOUSTICS);
		context.clickScreenButton(SoundSettingsScreen.THRESHOLD);
		context.clickScreenButton(SoundSettingsScreen.OVERLAY);
		context.waitTicks(3);
		boolean clicked = context.computeOnClient(client -> SoundSettings.music() == 0.5F && SoundSettings.subtitles() && !SoundSettings.acoustics()
				&& SoundSettings.threshold() == 0.5F && !SoundHud.overlay() && ClientAcoustics.effects().equals("off") && !ClientAcoustics.active(client)
				&& Files.exists(SoundSettings.path()));
		// The microphone on, the meter fed: the row of the threshold shows what the enemies would hear.
		context.runOnClient(client -> MicInput.feed(0.62F, 200));
		context.clickScreenButton(SoundSettingsScreen.MICROPHONE);
		context.clickScreenButton(SoundSettingsScreen.ACOUSTICS);
		context.clickScreenButton(SoundSettingsScreen.OVERLAY);
		context.waitTicks(5);
		context.takeScreenshot("polnoch-" + variant + "-sound-settings-mic");
		boolean microphone = context.computeOnClient(client -> SoundSettings.microphone() && SoundSettings.acoustics() && SoundHud.overlay());
		context.clickScreenButton(SoundSettingsScreen.MICROPHONE);
		context.clickScreenButton(SoundSettingsScreen.DONE);
		context.waitFor(client -> client.gui.screen() == null, TIMEOUT_TICKS);

		if (!clicked || !microphone || context.computeOnClient(client -> SoundSettings.microphone())) {
			throw new AssertionError("the buttons of the sound settings switch the settings: " + clicked + ", " + microphone);
		}

		// The end of the round: its accent, and the music of the round falls silent.
		int ends = context.computeOnClient(client -> MusicDirector.cues(SoundCue.WIN) + MusicDirector.cues(SoundCue.LOSE));
		int started = context.computeOnClient(client -> ClientAcoustics.started());
		int bent = context.computeOnClient(client -> ClientAcoustics.bent());
		int muffled = context.computeOnClient(client -> ClientAcoustics.muffled());
		int voices = context.computeOnClient(client -> ClientVoice.lines());
		int changes = context.computeOnClient(client -> MusicDirector.moodChanges());
		context.runOnClient(client -> {
			MicInput.feed(0.0F, 0);
			SoundSettings.reset();
			SoundSettings.setSubtitles(false);
			SoundHud.setOverlay(false);
		});
		server.runCommand("polnoch trial finish");
		awaitSound(context, "the round is over: its accent, no music", client -> MusicDirector.cues(SoundCue.WIN) + MusicDirector.cues(SoundCue.LOSE) == ends + 1
				&& !MusicDirector.on() && MusicDirector.target(calm) == 0.0F);
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Sound ({}): calm, the power, tension, heard, a chase, a search, all clear, a locker, unconscious ({} changes of mood); the "
				+ "announcer and {} lines of the voices; acoustics {} — {} sounds, {} through a doorway, {} muffled (a slam in the ward: {} % of the highs "
				+ "through the open door, {} % through the shut one, {} % in a locker); the round's own footsteps; the microphone; the settings", variant,
				changes, voices, effects, started, bent, muffled, Math.round(open.gainHf() * 100.0F), Math.round(shut.gainHf() * 100.0F),
				Math.round(shutIn.gainHf() * 100.0F));
	}

	/** Waits for a state of the sound; a timeout names it and says what the sound is like instead. */
	private static void awaitSound(ClientGameTestContext context, String what, Predicate<Minecraft> state) {
		for (int tick = 0; tick < TIMEOUT_TICKS; tick++) {
			if (context.computeOnClient(state::test)) {
				return;
			}

			context.waitTick();
		}

		throw new AssertionError("the sound never got to: " + what + " — " + soundPicture(context));
	}

	private static String soundPicture(ClientGameTestContext context) {
		return context.computeOnClient(SoundClientChecks::picture);
	}

	/** A door slams in the ward; how the client heard it. */
	private static ClientAcoustics.Heard slam(ClientGameTestContext context, TestServerContext server) {
		Identifier sound = Polnoch.id("door.slam");
		int before = context.computeOnClient(client -> ClientAcoustics.started());
		server.runOnServer(SoundClientChecks::slamInWard);

		for (int tick = 0; tick < 100; tick++) {
			Optional<ClientAcoustics.Heard> heard = context.computeOnClient(client -> ClientAcoustics.last(sound).filter(last -> last.serial() > before));

			if (heard.isPresent()) {
				return heard.get();
			}

			context.waitTick();
		}

		throw new AssertionError("the slam in the ward was not heard: " + soundPicture(context));
	}

	/**
	 * Stage 7 on «Зверинец»: the new enemies at posts in their pens — the brute, the listener, the crawler on the ceiling
	 * of its pen, the whisperer (seen through night vision only) — the orderly of every zone in a row, the trap gallery and
	 * the «ЭФИР» plate of the threat director; then, dropped out, the view of a camera through its operator's eyes. The
	 * player watches out of play (the enemies leave them alone); the test teammate keeps the round going from the closet of
	 * the gallery.
	 */
	private static void playMenagerie(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runOnServer(s -> TestPlayers.join(s, TEAMMATE));
		server.runCommand("polnoch trial start menagerie @a 701 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		server.runOnServer(MenagerieClientChecks::closet);
		server.runCommand("polnoch trial role " + me + " out");
		context.waitFor(client -> client.player != null && client.player.isSpectator(), TIMEOUT_TICKS);
		// The round puts a player who dropped out behind a teammate's eyes (it looks every 10 ticks); the first teleport
		// below takes them out of it to a free camera for good. Teleported before that, they were put back behind the
		// teammate, and the parade was shot from the closet (run 48139975681). The words «watching through the eyes of…»
		// fade before the first frame.
		context.waitFor(client -> client.getCameraEntity() != null && client.getCameraEntity() != client.player, TIMEOUT_TICKS);
		server.runOnServer(MenagerieClientChecks::enemies);
		server.runOnServer(s -> MenagerieClientChecks.nightVision(s, me));
		context.waitFor(client -> ClientBroadcast.broadcast().active(), TIMEOUT_TICKS);
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 57, 1, 19)), 0.0F, 8.0F);
		context.waitTicks(80);
		context.waitFor(client -> client.getCameraEntity() == client.player, TIMEOUT_TICKS);

		watch(context, server, dimension, variant, "menagerie-parade", 57, 19, 0.0F, 8.0F, PolnochEntities.ORDERLY);
		watch(context, server, dimension, variant, "menagerie-brute", 8, 3, 0.0F, 8.0F, PolnochEntities.BRUTE);
		watch(context, server, dimension, variant, "menagerie-listener", 28, 10, 180.0F, 8.0F, PolnochEntities.LISTENER);
		watch(context, server, dimension, variant, "menagerie-crawler", 43, 10, 180.0F, -40.0F, PolnochEntities.CRAWLER);
		watch(context, server, dimension, variant, "menagerie-whisperer", 57, 10, 180.0F, 8.0F, PolnochEntities.WHISPERER);
		watch(context, server, dimension, variant, "menagerie-traps", 30, 23, -90.0F, 25.0F, null);
		// v0.6.4 (stage 24): the hospital's own traps in the room south of the gallery — a tray on a gurney, the phones on the
		// far wall, the sensors high on the right, the lockers with a doll's leg out from under one on the left.
		watch(context, server, dimension, variant, "menagerie-hospital-traps", 42, 36, 90.0F, 12.0F, null);

		// Out of play, the module key: the first camera of the map, framed like a monitor. The camera sweeps from side to
		// side, so the frame is taken at one end of its turn, where it hardly moves (taken at any moment, it showed
		// another part of the hall in every run).
		server.runOnServer(s -> MenagerieClientChecks.operate(s, me));
		context.waitFor(client -> ClientBroadcast.operator().active(), TIMEOUT_TICKS);
		context.waitTicks(20);

		for (int tick = 0; tick < 400 && !server.computeOnServer(s -> MenagerieClientChecks.cameraTurned(s, me)); tick++) {
			context.waitTick();
		}

		if (!server.computeOnServer(s -> MenagerieClientChecks.cameraTurned(s, me))) {
			throw new AssertionError("the operator's camera never came to the end of its turn");
		}

		context.waitTicks(4);
		context.takeScreenshot("polnoch-" + variant + "-menagerie-camera");

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Menagerie ({}): the brute, the listener, the crawler, the whisperer, the orderly of every zone, the traps, a camera", variant);
	}

	/**
	 * Stage 8, «вертушка»: every model of the enemies in a studio built beside «Зверинец» — a grey room lit all through —
	 * five at a time ({@link TurntableClientChecks#GROUPS}): from the front, its right side, the back and its left side;
	 * in the dark, where only what glows on them shows; through the night vision device; then in key poses of their
	 * animations. The models are dummies without a mind, each holding a pose ({@code show}); the player stays in play (the
	 * night vision device is theirs; «Шептун» shows in the light frames because they also have the game's night vision).
	 * Then, out of play, the player watches from the side as an orderly grabs the test teammate in a pen of the menagerie
	 * and throws them: the teammate's body moves with its animation (held, then flung). The frames are Full HD with the HUD
	 * hidden, all but the night vision one: its filter is a panel of the HUD, which is laid out for the test window.
	 */
	private static void playTurntable(ClientGameTestContext context, TestServerContext server, TestServerConnection connection, String variant) {
		String me = context.computeOnClient(client -> client.player.getName().getString());
		server.runOnServer(s -> TestPlayers.join(s, TEAMMATE));
		server.runCommand("polnoch trial start menagerie @a 702 no_enemies");
		context.waitFor(client -> ClientTrialState.inRound(), TIMEOUT_TICKS);
		enterInstance(context, server);
		waitForWorld(context, connection, variant);
		server.runOnServer(BodyClientChecks::teammateArrived);
		context.waitFor(client -> ClientTrialState.hud().state() == RoundState.PLAYING.ordinal(), TIMEOUT_TICKS);
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.HIDDEN));
		server.runCommand("title @a clear");
		String dimension = server.computeOnServer(StealthClientChecks::dimension);
		server.runOnServer(MenagerieClientChecks::closet);
		context.waitFor(client -> ClientGear.inPlay(client.player), TIMEOUT_TICKS);
		server.runOnServer(TurntableClientChecks::build);
		teleport(server, dimension, server.computeOnServer(TurntableClientChecks::camera), 180.0F, TurntableClientChecks.PITCH);
		server.runCommand("polnoch gear battery " + me + " 100");
		int fov = context.computeOnClient(client -> client.options.fov().get());
		context.runOnClient(client -> client.options.fov().set(TurntableClientChecks.FOV));
		// The models alone: no panels, no hand — the key of F1 (the night vision frame shows the device's filter, a part of
		// the HUD, so the HUD comes back for it). Stage 9: the gallery of the art guide shows the models as they are, without
		// the zone's look and the post effects (its frames are the references of the models; how the enemies look in the
		// dark of a zone the atmosphere part shows) — no grade, no grain, no red edges of a heart near the dummies.
		context.runOnClient(client -> {
			ClientZone.release(true);
			ScreenEffects.disable(true);
		});
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.waitTicks(40);

		for (int group = 0; group < TurntableClientChecks.GROUPS.size(); group++) {
			int index = group;
			String name = TurntableClientChecks.GROUP_NAMES.get(group);
			server.runCommand("effect give " + me + " minecraft:night_vision infinite 0 true");
			server.runOnServer(s -> TurntableClientChecks.lineup(s, index));
			int count = TurntableClientChecks.GROUPS.get(group).size();
			context.waitFor(client -> TurntableClientChecks.seen(client) == count, TIMEOUT_TICKS);

			for (int view = 0; view < TurntableClientChecks.VIEWS.size(); view++) {
				float yaw = TurntableClientChecks.YAWS[view];
				server.runOnServer(s -> TurntableClientChecks.face(s, yaw));
				context.waitTicks(12);
				TurntableClientChecks.film(context, "polnoch-" + variant + "-turntable-" + name + "-" + TurntableClientChecks.VIEWS.get(view));
			}

			// The dark: only what glows on them shows (and «Шептун» not at all).
			server.runOnServer(s -> TurntableClientChecks.face(s, 0.0F));
			server.runCommand("effect clear " + me + " minecraft:night_vision");
			server.runOnServer(s -> TurntableClientChecks.lights(s, false));
			// The light of a few thousand blocks reaches the client in light updates: give them time.
			context.waitTicks(30);
			TurntableClientChecks.film(context, "polnoch-" + variant + "-turntable-" + name + "-dark");
			context.getInput().pressKey(ClientGear.nightVisionKey());
			context.waitFor(client -> ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
			context.getInput().pressKey(options -> options.keyToggleGui);
			context.waitTicks(15);
			// The window's own size: the filter is a panel of the HUD, laid out for the window, not for a larger frame.
			context.takeScreenshot("polnoch-" + variant + "-turntable-" + name + "-nv");
			context.getInput().pressKey(options -> options.keyToggleGui);
			context.getInput().pressKey(ClientGear.nightVisionKey());
			context.waitFor(client -> !ClientGear.state(client.player).nightVision(), TIMEOUT_TICKS);
			server.runOnServer(s -> TurntableClientChecks.lights(s, true));
			server.runCommand("effect give " + me + " minecraft:night_vision infinite 0 true");
			context.waitTicks(30);

			// Key poses of their animations, from three-quarters.
			for (int set = 0; set < 2; set++) {
				int poses = set;
				server.runOnServer(s -> TurntableClientChecks.pose(s, index, poses));
				context.waitTicks(12);
				TurntableClientChecks.film(context, "polnoch-" + variant + "-turntable-" + name + "-pose" + (set + 1));
			}

			Polnoch.LOGGER.info("Turntable ({}), {}:\n{}", variant, name, context.computeOnClient(client -> EnemyAnimations.describe()));
			server.runOnServer(TurntableClientChecks::clear);
			context.waitFor(client -> TurntableClientChecks.seen(client) == 0, TIMEOUT_TICKS);
		}

		server.runCommand("effect clear " + me + " minecraft:night_vision");

		// Out of play: an orderly grabs the teammate in the whisperer's pen (lit) and throws them (the HUD still hidden,
		// the field of view still narrow).
		server.runCommand("polnoch trial role " + me + " out");
		context.waitFor(client -> client.player != null && client.player.isSpectator(), TIMEOUT_TICKS);
		context.waitFor(client -> client.getCameraEntity() != null && client.getCameraEntity() != client.player, TIMEOUT_TICKS);
		server.runOnServer(TurntableClientChecks::demolish);
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, 61, 1, 5)), 90.0F, 8.0F);
		context.waitTicks(40);
		context.waitFor(client -> client.getCameraEntity() == client.player, TIMEOUT_TICKS);
		int holder = server.computeOnServer(TurntableClientChecks::grabScene);
		server.waitFor(s -> TurntableClientChecks.teammateGrabbed(s), TIMEOUT_TICKS);
		context.waitFor(client -> TurntableClientChecks.teammateHeld(client), TIMEOUT_TICKS);
		context.waitTicks(12);
		TurntableClientChecks.film(context, "polnoch-" + variant + "-turntable-grabbed");
		context.waitFor(client -> EnemyAnimations.gestureSeconds(holder, EnemyGesture.THROW) >= 0.3F, TIMEOUT_TICKS);
		TurntableClientChecks.film(context, "polnoch-" + variant + "-turntable-thrown");
		context.getInput().pressKey(options -> options.keyToggleGui);
		context.runOnClient(client -> {
			client.options.fov().set(fov);
			ClientZone.release(false);
			ScreenEffects.disable(false);
		});

		server.runCommand("polnoch trial finish");
		returnHome(context, server);
		server.runOnServer(s -> {
			ServerPlayer mate = s.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate != null) {
				TestPlayers.leave(s, mate);
			}
		});
		context.runOnClient(client -> client.options.chatVisibility().set(ChatVisiblity.FULL));
		waitForWorld(context, connection, variant);
		Polnoch.LOGGER.info("Turntable ({}): {} models from four sides, in the dark and through night vision, in key poses; a grab and a throw",
				variant, TurntableClientChecks.GROUPS.stream().mapToInt(List::size).sum());
	}

	/** Puts the player who watches at a cell of the menagerie's floor, waits for an enemy's entity if one is named, takes a screenshot. */
	private static void watch(ClientGameTestContext context, TestServerContext server, String dimension, String variant, String name, int x, int z,
			float yaw, float pitch, net.minecraft.world.entity.EntityType<?> enemy) {
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, x, 1, z)), yaw, pitch);

		if (enemy != null) {
			context.waitFor(client -> MenagerieClientChecks.seen(client, enemy), TIMEOUT_TICKS);
		}

		context.waitTicks(20);
		context.takeScreenshot("polnoch-" + variant + "-" + name);
	}

	/** Puts the player at a cell of the map, looking along yaw and pitch, and takes a screenshot of what they see. */
	private static void look(ClientGameTestContext context, TestServerContext server, String dimension, String me, String variant, String name, int x, int y,
			int z, float yaw, float pitch) {
		teleport(server, dimension, server.computeOnServer(s -> SliceClientChecks.feet(s, x, y, z)), yaw, pitch);
		server.runCommand("polnoch gear battery " + me + " 100");
		context.waitTicks(15);
		context.takeScreenshot("polnoch-" + variant + "-" + name);
	}

	/**
	 * Blocks a tick the local player covers over {@code ticks} ticks of carrying a load. Every tick they must stay on the
	 * ground and not sprint, whatever keys are held.
	 */
	private static double carrySpeed(ClientGameTestContext context, int ticks) {
		Vec3 from = context.computeOnClient(client -> client.player.position());

		for (int tick = 0; tick < ticks; tick++) {
			context.waitTick();
			String wrong = context.computeOnClient(client -> {
				LocalPlayer player = client.player;

				if (!player.onGround() || player.getY() > from.y + 0.01) {
					return "left the ground: y " + player.getY() + " from " + from.y;
				}

				return player.isSprinting() ? "sprints" : null;
			});

			if (wrong != null) {
				throw new AssertionError("a player carrying the crate " + wrong);
			}
		}

		Vec3 to = context.computeOnClient(client -> client.player.position());
		return Math.hypot(to.x - from.x, to.z - from.z) / ticks;
	}

	/** Stage 9: aims at a hiding spot and holds the use button until the player is inside, then lets the view settle. */
	private static void hideIn(ClientGameTestContext context, TestServerContext server, String me, BlockPos spot, HidingKind kind) {
		lookAt(context, Vec3.atCenterOf(spot));
		context.waitTicks(5);
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.hiding(s, me) == kind, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitFor(client -> ClientStealth.hiding(client.player) == kind, TIMEOUT_TICKS);
		context.waitTicks(15);
	}

	/** Holds the use button until the player is out of the hiding spot (a locker, a crate). */
	private static void leaveHiding(ClientGameTestContext context, TestServerContext server, String me) {
		context.getInput().holdKey(options -> options.keyUse);
		server.waitFor(s -> StealthClientChecks.hiding(s, me) == HidingKind.NONE, TIMEOUT_TICKS);
		context.getInput().releaseKey(options -> options.keyUse);
		context.waitTicks(10);
	}

	/**
	 * Out from under a bed: crawling out ends the hiding (the use button does not). The back key for three seconds; if
	 * the player is still under it, they are moved out to {@code out}, as the server test does.
	 */
	private static void crawlOut(ClientGameTestContext context, TestServerContext server, String me, String dimension, Vec3 out) {
		context.getInput().holdKey(options -> options.keyDown);

		for (int tick = 0; tick < 60 && server.computeOnServer(s -> StealthClientChecks.hiding(s, me)) != HidingKind.NONE; tick++) {
			context.waitTick();
		}

		context.getInput().releaseKey(options -> options.keyDown);

		if (server.computeOnServer(s -> StealthClientChecks.hiding(s, me)) != HidingKind.NONE) {
			Polnoch.LOGGER.info("Still under the cot after crawling back for 3 s: moved out");
			teleport(server, dimension, out, 0.0F, 30.0F);
		}

		server.waitFor(s -> StealthClientChecks.hiding(s, me) == HidingKind.NONE, TIMEOUT_TICKS);
		context.waitTicks(10);
	}

	/** Turns the camera to a point of the world. */
	private static void lookAt(ClientGameTestContext context, Vec3 point) {
		float[] angles = context.computeOnClient(client -> angles(client.player.getEyePosition(), point));
		context.getInput().lookAt(angles[0], angles[1]);
	}

	/** Yaw and pitch from {@code eye} to {@code target}. */
	private static float[] angles(Vec3 eye, Vec3 target) {
		Vec3 to = target.subtract(eye);
		float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
		float pitch = (float) Math.toDegrees(-Math.atan2(to.y, Math.hypot(to.x, to.z)));
		return new float[] {yaw, pitch};
	}

	/** Moves the player of the client (not the test teammate) and turns them. */
	private static void teleport(TestServerContext server, String dimension, Vec3 pos, float yaw, float pitch) {
		server.runCommand(String.format(Locale.ROOT, "execute in %s run tp @a[name=!%s] %.3f %.3f %.3f %.1f %.1f", dimension, TEAMMATE, pos.x, pos.y,
				pos.z, yaw, pitch));
	}

	/** The test teammate is in sight (its entity has arrived on the client, lying low). */
	private static boolean teammateSeen(Minecraft client) {
		return client.level != null && client.level.players().stream().anyMatch(player -> player.getName().getString().equals(TEAMMATE)
				&& ClientBody.state(player).map(BodyState::downed).orElse(false) && player.getPose() == Pose.SWIMMING);
	}

	/** Turns the camera to the middle of the lying teammate. */
	private static void lookAtTeammate(ClientGameTestContext context) {
		Vec3 target = context.computeOnClient(client -> client.level.players().stream().filter(player -> player.getName().getString().equals(TEAMMATE))
				.findFirst().orElseThrow(() -> new AssertionError("the teammate is not in sight")).getBoundingBox().getCenter());
		lookAt(context, target);
	}

	/** Shortens waiting and briefing until the player is in the instance. */
	private static void enterInstance(ClientGameTestContext context, TestServerContext server) {
		for (int attempt = 0; attempt < 40 && !context.computeOnClient(PolnochClientGameTest::inInstance); attempt++) {
			server.runCommand("polnoch trial skip");
			context.waitTicks(5);
		}

		context.waitFor(PolnochClientGameTest::inInstance, TIMEOUT_TICKS);
	}

	/** Shortens the finale and the results until the player is back home. */
	private static void returnHome(ClientGameTestContext context, TestServerContext server) {
		for (int attempt = 0; attempt < 40 && context.computeOnClient(client -> ClientTrialState.inRound() || inInstance(client)); attempt++) {
			server.runCommand("polnoch trial skip");
			context.waitTicks(5);
		}

		context.waitFor(client -> !ClientTrialState.inRound() && client.level != null && client.level.dimension() == Level.OVERWORLD, TIMEOUT_TICKS);
	}

	private static boolean inInstance(Minecraft client) {
		return client.level != null && client.player != null && InstancePool.isInstance(client.level.dimension());
	}

	/** The hotbar slot the local player carries {@code item} in, or −1. */
	private static int slot(Minecraft client, Item item) {
		if (client.player == null) {
			return -1;
		}

		for (int slot = 0; slot < 9; slot++) {
			if (client.player.getInventory().getItem(slot).is(item)) {
				return slot;
			}
		}

		return -1;
	}

	private static int count(Minecraft client, Item item) {
		if (client.player == null) {
			return -1;
		}

		int total = 0;

		for (int slot = 0; slot < client.player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = client.player.getInventory().getItem(slot);

			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}

	/**
	 * The dedicated server reads eula.txt from the working directory. The build accepts the EULA for test runs
	 * with -Dpolnoch.test.acceptEula=true (see build.gradle); the file is written here, right before the server
	 * starts, because Gradle may clean the run directory before the task runs.
	 */
	private static void acceptEulaIfAllowed() {
		if (!Boolean.getBoolean("polnoch.test.acceptEula")) {
			return;
		}

		try {
			Files.writeString(Path.of("eula.txt"), "# Accepted by the polnoch build for automated tests (https://aka.ms/MinecraftEULA)\neula=true\n");
		} catch (IOException e) {
			throw new UncheckedIOException("cannot write eula.txt", e);
		}
	}

	private static void waitForWorld(ClientGameTestContext context, TestServerConnection connection, String variant) {
		if ("pack".equals(variant)) {
			// Renderer mods of the pack (Sodium) track chunk rendering themselves: wait for the chunks to
			// arrive and give the renderer a few seconds instead of asking the vanilla renderer.
			connection.waitForChunksDownload();
			context.waitTicks(100);
		} else {
			connection.waitForChunksRender();
		}
	}

	/** Server-side checks of the stage 2 client test (run on the server thread). */
	static final class BodyClientChecks {
		private BodyClientChecks() {
		}

		/** The test teammate confirms its move into the instance (a client would). */
		static void teammateArrived(MinecraftServer server) {
			ServerPlayer teammate = server.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (teammate == null) {
				throw new AssertionError("the test teammate is not on the server");
			}

			TestPlayers.acceptTeleport(teammate);
		}

		/** Where to stand in the corridor in front of a door of Полигон-0, and the door's upper half to look at. */
		static TrialClientChecks.Spot doorSpot(MinecraftServer server, String door) {
			Round round = TrialClientChecks.round(server).orElseThrow(() -> new AssertionError("no round is running"));
			BlockPos lower = round.object(door).orElseThrow(() -> new AssertionError("no " + door + " on the map")).pos();
			return new TrialClientChecks.Spot(round.level().dimension().identifier().toString(), lower.south(), lower.above());
		}

		static DoorOpening opening(MinecraftServer server, String door) {
			return TrialClientChecks.round(server).flatMap(round -> round.object(door).flatMap(object -> Doors.opening(round.level(), object.pos())))
					.orElse(DoorOpening.CLOSED);
		}

		/** The middle of the floor of Полигон-0 at map column (x, z). */
		static Vec3 feet(MinecraftServer server, int x, int z) {
			Round round = TrialClientChecks.round(server).orElseThrow(() -> new AssertionError("no round is running"));
			return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
		}

		/** Where a player is on the server. */
		static Vec3 position(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);

			if (player == null) {
				throw new AssertionError("no player " + name);
			}

			return player.position();
		}

		static PlayerRole role(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player == null ? PlayerRole.SPECTATOR : TrialClientChecks.round(server).flatMap(round -> round.role(player.getUUID())).orElse(PlayerRole.SPECTATOR);
		}

		/** Where to stand to lift the crate (on the way to the dock, clear of the log stacks), and the crate itself. */
		static TrialClientChecks.Spot crateSpot(MinecraftServer server) {
			Round round = TrialClientChecks.round(server).orElseThrow(() -> new AssertionError("no round is running"));
			BlockPos crate = round.object("crate").orElseThrow(() -> new AssertionError("no crate on the map")).pos();
			return new TrialClientChecks.Spot(round.level().dimension().identifier().toString(), round.toWorld(new BlockPos(15, 1, 23)), crate);
		}

		/** The teammate takes hold of the crate (a client would click it), standing beside the way to the dock. */
		static void teammateGrabsCrate(MinecraftServer server) {
			Round round = TrialClientChecks.round(server).orElseThrow(() -> new AssertionError("no round is running"));
			ServerPlayer teammate = server.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (teammate == null) {
				throw new AssertionError("the test teammate is not on the server");
			}

			TestPlayers.teleport(teammate, round.level(), Vec3.atBottomCenterOf(round.toWorld(new BlockPos(18, 1, 25))));
			round.onUseBlock(teammate, round.object("crate").orElseThrow(() -> new AssertionError("no crate on the map")).pos());
		}

		/** Whether a player carries a load on the server. */
		static boolean carrying(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player != null && TrialClientChecks.round(server).map(round -> round.objectives().carrying(player.getUUID())).orElse(false);
		}

		/** How far the teammate is helped up, 0–1000. */
		static int reviveProgress(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			BodyState state = player == null ? null : player.getAttached(PolnochAttachments.BODY);
			return state == null ? 0 : state.revive();
		}
	}

	/** Server-side checks of the stage 5 client test (run on the server thread). */
	static final class GearClientChecks {
		/** What the client test chooses on the loadout screen. */
		static final Loadout CHOSEN = new Loadout(Optional.of(Polnoch.id("spark")), 1, List.of(Habit.HOARDER, Habit.NIMBLE_FINGERS),
				List.of(Polnoch.id("bandage"), Polnoch.id("battery"), Polnoch.id("lockpick"), Polnoch.id("shocker")));
		/** The hotbar it brings into the round: the empty hand, four consumables, no key items yet. */
		static final String KIT = "- polnoch:bandage polnoch:battery polnoch:lockpick polnoch:shocker - - - -";

		private GearClientChecks() {
		}

		static Loadout loadout(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player == null ? null : TrialClientChecks.round(server).flatMap(round -> round.participant(player.getUUID())).map(Participant::loadout)
					.orElse(null);
		}

		/** The hotbar of the local player, item ids or "-" (run on the client thread). */
		static String hotbar(LocalPlayer player) {
			StringBuilder line = new StringBuilder();

			for (int slot = 0; slot < 9; slot++) {
				ItemStack stack = player.getInventory().getItem(slot);
				line.append(slot == 0 ? "" : " ").append(stack.isEmpty() ? "-" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
			}

			return line.toString();
		}

		static BlockPos sideDoor(MinecraftServer server) {
			return StealthClientChecks.round(server).object("door_side").orElseThrow(() -> new AssertionError("no side door on the map")).pos();
		}

		static boolean unlocked(MinecraftServer server, BlockPos door) {
			return Doors.lock(StealthClientChecks.round(server).level(), door).map(lock -> lock == DoorLock.NONE).orElse(false);
		}

		static boolean searched(MinecraftServer server, BlockPos pos) {
			Loot.Container container = StealthClientChecks.round(server).gear().loot().containers().get(pos);
			return container != null && container.searched();
		}

		/** Whether the strongbox at {@code pos} still has its padlock on. */
		static boolean padlocked(MinecraftServer server, BlockPos pos) {
			return StrongboxBlock.locked(StealthClientChecks.round(server).level(), pos);
		}

		/** What is left in the container at {@code pos} («syringe×1, bandage×2»), or "" when nothing is. */
		static String left(MinecraftServer server, BlockPos pos) {
			Loot.Container container = StealthClientChecks.round(server).gear().loot().containers().get(pos);
			return container == null ? "" : container.items().stream()
					.map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath() + "×" + stack.getCount()).collect(Collectors.joining(", "));
		}

		/**
		 * Stuffs the player's pockets: bricks into every free slot (a stack in each), the batteries topped up. After it
		 * nothing a strongbox holds fits.
		 */
		static void stuff(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);

			if (player == null) {
				throw new AssertionError("no player " + name);
			}

			Round round = StealthClientChecks.round(server);
			round.gear().give(player, new ItemStack(PolnochItems.BRICK, 8));
			round.gear().give(player, new ItemStack(PolnochItems.BATTERY, 2));
		}

		static int decoys(MinecraftServer server) {
			return StealthClientChecks.round(server).gear().modules().decoys();
		}

		static int snares(MinecraftServer server) {
			return StealthClientChecks.round(server).gear().modules().snares().size();
		}

		static int clouds(MinecraftServer server) {
			return StealthClientChecks.round(server).gear().modules().clouds().size();
		}

		/** The middle of the radio room's floor (its gas zone). */
		static Vec3 radio(MinecraftServer server) {
			AABB zone = StealthClientChecks.round(server).zoneBox("radio");
			return new Vec3(zone.getCenter().x, zone.minY, zone.getCenter().z);
		}
	}

	/** Server-side checks of the stage 4 client test (run on the server thread). */
	static final class EnemyClientChecks {
		private EnemyClientChecks() {
		}

		static BlockPos cell(MinecraftServer server, int x, int y, int z) {
			return StealthClientChecks.round(server).toWorld(new BlockPos(x, y, z));
		}

		/** An orderly at a post (no route) at map column (x, z), looking along {@code yaw}. */
		static void spawn(MinecraftServer server, int x, int z, float yaw) {
			Round round = StealthClientChecks.round(server);
			round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z))), yaw)
					.orElseThrow(() -> new AssertionError("the orderly did not appear"));
		}

		static Optional<EnemyBrain> brain(MinecraftServer server) {
			return StealthClientChecks.round(server).enemies().brains().stream().findFirst();
		}

		static EnemyState state(MinecraftServer server) {
			return brain(server).map(EnemyBrain::state).orElse(EnemyState.IDLE);
		}

		static EnemyActivity activity(MinecraftServer server) {
			return brain(server).map(EnemyBrain::activity).orElse(EnemyActivity.NONE);
		}

		static boolean stunned(MinecraftServer server) {
			return brain(server).map(EnemyBrain::stunned).orElse(false);
		}

		static double awareness(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player == null ? 0.0 : brain(server).map(brain -> brain.awareness(player.getUUID())).orElse(0.0);
		}

		static boolean grabbed(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player != null && StealthClientChecks.round(server).enemies().grabbed(player.getUUID());
		}

		static double struggle(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player == null ? 0.0 : StealthClientChecks.round(server).enemies().struggleProgress(player.getUUID());
		}

		static boolean open(MinecraftServer server, BlockPos lower) {
			return StealthClientChecks.round(server).level().getBlockState(lower).getValue(DoorBlock.OPEN);
		}

		static boolean checked(MinecraftServer server, BlockPos spot) {
			return brain(server).map(brain -> brain.checkedSpots().contains(spot)).orElse(false);
		}

		static void forceRolls(MinecraftServer server, Double value) {
			StealthClientChecks.round(server).enemies().forceRolls(value);
		}

		static void clear(MinecraftServer server) {
			StealthClientChecks.round(server).enemies().removeAll();
		}

		/** The client has the orderly's entity. */
		static boolean orderlySeen(Minecraft client) {
			return client.level != null && client.player != null
					&& !client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(32.0)).isEmpty();
		}
	}

	/** Server-side checks of the stage 3 client test (run on the server thread). */
	static final class StealthClientChecks {
		private StealthClientChecks() {
		}

		static Round round(MinecraftServer server) {
			return TrialClientChecks.round(server).orElseThrow(() -> new AssertionError("no round is running"));
		}

		static String dimension(MinecraftServer server) {
			return round(server).level().dimension().identifier().toString();
		}

		/** Where to stand in front of the first locker of the spawn room, and its upper half to aim at. */
		static TrialClientChecks.Spot lockerSpot(MinecraftServer server) {
			Round round = round(server);
			BlockPos lower = round.toWorld(new BlockPos(PolygonZero.LOCKER_X, 1, PolygonZero.LOCKER_Z));
			return new TrialClientChecks.Spot(dimension(server), lower.south(), lower.above());
		}

		static HidingKind hiding(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player == null ? HidingKind.NONE : round(server).participant(player.getUUID()).map(p -> p.concealment().hiding()).orElse(HidingKind.NONE);
		}

		/** A creature that does not move, four blocks in front of the locker. */
		static void creatureNearLocker(MinecraftServer server) {
			Round round = round(server);
			Zombie zombie = new Zombie(round.level());
			Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(PolygonZero.LOCKER_X, 1, PolygonZero.LOCKER_Z + 4)));
			zombie.snapTo(at.x, at.y, at.z, 180.0F, 0.0F);
			zombie.setNoAi(true);
			zombie.setSilent(true);
			round.level().addFreshEntity(zombie);
		}

		static void removeCreatures(MinecraftServer server) {
			Round round = round(server);
			round.level().getEntitiesOfClass(Zombie.class, new AABB(round.toWorld(BlockPos.ZERO)).inflate(64)).forEach(Zombie::discard);
		}

		/** The teammate stands in the corridor, in view of a player looking east along it. */
		static void teammateInCorridor(MinecraftServer server) {
			Round round = round(server);
			ServerPlayer teammate = server.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (teammate == null) {
				throw new AssertionError("the test teammate is not on the server");
			}

			TestPlayers.teleport(teammate, round.level(), Vec3.atBottomCenterOf(round.toWorld(new BlockPos(19, 1, 15))));
		}

		static long noiseCount(MinecraftServer server) {
			return round(server).noiseCount();
		}

		static boolean made(MinecraftServer server, long since, NoiseKind kind) {
			return round(server).noisesSince(since).stream().anyMatch(noise -> noise.kind() == kind);
		}

		/** The broken glass a thrown bottle left: at the noise of its hit or a few blocks below. */
		static BlockPos brokenGlass(MinecraftServer server, long since) {
			Round round = round(server);
			Noise hit = round.noisesSince(since).stream().filter(noise -> noise.kind() == NoiseKind.THROWN).findFirst()
					.orElseThrow(() -> new AssertionError("no thrown noise"));
			BlockPos pos = BlockPos.containing(hit.pos());

			for (int dy = 0; dy <= 4; dy++) {
				if (round.level().getBlockState(pos.below(dy)).is(PolnochBlocks.BROKEN_GLASS)) {
					return pos.below(dy);
				}
			}

			throw new AssertionError("no broken glass under the bottle's hit at " + hit.pos());
		}
	}

	/** Server-side checks of the stage 6 client test (run on the server thread). */
	static final class SliceClientChecks {
		private SliceClientChecks() {
		}

		static Round round(MinecraftServer server) {
			return StealthClientChecks.round(server);
		}

		static int orderlies(MinecraftServer server) {
			return round(server).enemies().brains().size();
		}

		/** The middle of the floor of the map's cell (x, y, z). */
		static Vec3 feet(MinecraftServer server, int x, int y, int z) {
			return Vec3.atBottomCenterOf(round(server).toWorld(new BlockPos(x, y, z)));
		}

		/** Whether the gate between the admission department and the wards stands open. */
		static boolean gateOpen(MinecraftServer server) {
			Round round = round(server);
			return round.object("gate_north").map(gate -> Doors.opening(round.level(), gate.pos()).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN)
					.orElse(false);
		}

		static boolean lit(MinecraftServer server, String object) {
			Round round = round(server);
			return round.object(object).map(lamp -> round.level().getBlockState(lamp.pos()))
					.map(state -> state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT)).orElse(false);
		}

		/** The lang key of the hint the server shows the player under the crosshair, or "". */
		static String hint(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player == null ? "" : InteractionManager.get(server).flatMap(manager -> manager.shown(player))
					.map(shown -> shown.hint().getContents() instanceof TranslatableContents contents ? contents.getKey() : "").orElse("");
		}

		/** A hung tripwire and a place two blocks from it, in the open, to look at it from. */
		static TrialClientChecks.Spot wireSpot(MinecraftServer server) {
			Round round = round(server);
			ServerLevel level = round.level();

			for (BlockPos wire : round.traps().wires()) {
				for (Direction direction : Direction.Plane.HORIZONTAL) {
					BlockPos near = wire.relative(direction);
					BlockPos feet = wire.relative(direction, 2);

					if (!round.traps().isWire(near) && !round.traps().isWire(feet) && free(level, near) && free(level, feet)) {
						return new TrialClientChecks.Spot(level.dimension().identifier().toString(), feet, wire);
					}
				}
			}

			throw new AssertionError("no tripwire with two free blocks beside it: " + round.traps().wires());
		}

		private static boolean free(ServerLevel level, BlockPos feet) {
			return level.getBlockState(feet).isAir() && level.getBlockState(feet.above()).isAir() && !level.getBlockState(feet.below()).isAir();
		}
	}

	/** Checks of the sound part (stage 10). */
	static final class SoundClientChecks {
		private SoundClientChecks() {
		}

		/** No voice of the broadcast speaks and none waits: a line said now is said at once. */
		static boolean airFree(MinecraftServer server) {
			RoundSound sound = StealthClientChecks.round(server).sound();
			return sound.waiting() == 0 && !sound.onAir();
		}

		/** A door slams in ward № 3 of the ground floor, four blocks behind its door to the gallery. */
		static void slamInWard(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(78, WhiteHospital.GROUND_Y, 13))).add(0.0, 1.0, 0.0);
			Sfx.play(round.level(), at, Sfx.DOOR_SLAM, SoundSource.BLOCKS);
		}

		/** The door between that ward and the gallery. */
		static void wardDoor(MinecraftServer server, DoorOpening opening) {
			Round round = StealthClientChecks.round(server);
			BlockPos door = round.toWorld(new BlockPos(78, WhiteHospital.GROUND_Y, 17));

			if (Doors.opening(round.level(), door).isEmpty()) {
				throw new AssertionError("no door of the ward at " + door);
			}

			Doors.set(round.level(), door, opening);
		}

		/**
		 * The texts of the sound settings that do not fit at full size on this screen, in each language of the mod (the
		 * language files are read as they are, whatever language the game is in); empty when all fit.
		 */
		static String tight(SettingsScreen screen) {
			StringBuilder tight = new StringBuilder();

			for (String language : List.of("ru_ru", "en_us")) {
				JsonObject texts = language(language);

				for (String text : screen.tight(key -> texts.has(key) ? texts.get(key).getAsString() : null)) {
					tight.append(language).append(' ').append(text).append("; ");
				}
			}

			return tight.toString();
		}

		/** A language file of the mod. */
		private static JsonObject language(String name) {
			try (InputStream stream = Polnoch.class.getResourceAsStream("/assets/polnoch/lang/" + name + ".json")) {
				if (stream == null) {
					throw new AssertionError("the mod has no language file " + name);
				}

				return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}

		/** What the sound is like on the client now, in a line (for the message of a failed wait). */
		static String picture(Minecraft client) {
			StringBuilder text = new StringBuilder("mood " + MusicDirector.mood() + " tension " + MusicDirector.tension() + (MusicDirector.on() ? "" : " (music off)")
					+ " duck " + MusicDirector.duck() + " layers");

			for (MusicDirector.Layer layer : MusicDirector.Layer.values()) {
				text.append(' ').append(layer.id()).append(' ').append(MusicDirector.gain(layer)).append("→").append(MusicDirector.target(layer))
						.append(MusicDirector.sounding(layer) ? "*" : "");
			}

			text.append(" | last cue ").append(MusicDirector.lastCue()).append(" of ").append(MusicDirector.cues()).append(" | light ")
					.append(StateSounds.light()).append(" beds lit ").append(StateSounds.lit()).append(" dark ").append(StateSounds.dark())
					.append(" breath ").append(StateSounds.hidingBreath())
					.append(" | room '").append(ClientAcoustics.room()).append("' reverb ").append(ClientAcoustics.reverb()).append(" effects ")
					.append(ClientAcoustics.effects()).append(ClientAcoustics.active(client) ? "" : " (inactive)").append(" sounds ")
					.append(ClientAcoustics.started()).append(" silenced ").append(ClientAcoustics.silenced()).append(" last ")
					.append(ClientAcoustics.last().map(Object::toString).orElse("none")).append(" | voices ").append(ClientVoice.heard())
					.append(ClientVoice.onAir() ? " (on air)" : "").append(" subtitles ").append(ClientVoice.subtitles().size()).append(" | mic ")
					.append(MicInput.status()).append(' ').append(MicInput.level()).append(" sent ").append(MicInput.payloads());
			return text.toString();
		}
	}

	/** Server-side checks of the foundry part (stage 16). */
	static final class FoundryClientChecks {
		private FoundryClientChecks() {
		}

		/** Opens a steam valve of the round by its object. */
		static void valve(MinecraftServer server, String object) {
			Round round = StealthClientChecks.round(server);
			round.foundry().setValve(round.object(object).orElseThrow(() -> new AssertionError("no valve " + object)).pos(), true, Optional.empty());
		}

		/** The Stoker standing at map column (x, z) of the ground floor, looking along {@code yaw}. */
		static void stoker(MinecraftServer server, int x, int z, float yaw) {
			Round round = StealthClientChecks.round(server);
			BlockPos at = round.toWorld(new BlockPos(x, RustFoundry.GROUND_Y, z));
			round.enemies().spawn(EnemyDefinition.STOKER, List.of(), Vec3.atBottomCenterOf(at), yaw).orElseThrow(() -> new AssertionError("the Stoker did not appear"));
		}

		/** The client has the Stoker's entity. */
		static boolean stokerSeen(Minecraft client) {
			return client.level != null && client.player != null && client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(48.0))
					.stream().anyMatch(entity -> entity.getType() == PolnochEntities.STOKER);
		}
	}

	/** Server-side checks of the archive part (stage 17). */
	static final class ArchiveClientChecks {
		private ArchiveClientChecks() {
		}

		/** The first request slip of the round is read by the first player. */
		static void readSlip(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			round.onUseBlock(round.playersInPlay().getFirst(), round.objectives().pickupPositions("cards").getFirst());
		}

		/** A rattle book of the Librarian on the floor of a cell of the map. */
		static void book(MinecraftServer server, int x, int y, int z) {
			Round round = StealthClientChecks.round(server);

			if (!round.traps().drop(TrapKind.NOISE_BOOK, round.toWorld(new BlockPos(x, y, z)), Direction.NORTH)) {
				throw new AssertionError("no book at " + x + " " + y + " " + z);
			}
		}

		/** The Librarian standing in a cell of the map, looking along {@code yaw}, held in a pose of hers. */
		static void librarian(MinecraftServer server, int x, int y, int z, float yaw, String pose) {
			Round round = StealthClientChecks.round(server);
			BlockPos at = round.toWorld(new BlockPos(x, y, z));
			round.enemies().spawn(EnemyDefinition.LIBRARIAN, List.of(), Vec3.atBottomCenterOf(at), yaw)
					.orElseThrow(() -> new AssertionError("the Librarian did not appear")).mob().setShow(pose);
		}

		/** The client has the Librarian's entity. */
		static boolean librarianSeen(Minecraft client) {
			return client.level != null && client.player != null && client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(64.0))
					.stream().anyMatch(entity -> entity.getType() == PolnochEntities.LIBRARIAN);
		}
	}

	/** Server-side checks of the hospital part (stage 15). */
	static final class HospitalClientChecks {
		private HospitalClientChecks() {
		}

		/**
		 * Доктор Шелест at map column (x, z) of the ground floor, looking along {@code yaw}: walking a short route that way
		 * ({@code walks}), or standing at a post.
		 */
		static void host(MinecraftServer server, int x, int z, float yaw, boolean walks) {
			Round round = StealthClientChecks.round(server);
			BlockPos at = round.toWorld(new BlockPos(x, WhiteHospital.GROUND_Y, z));
			List<BlockPos> route = walks ? List.of(at.east(6), at.east(13)) : List.of();
			round.enemies().spawn(EnemyDefinition.SHELEST, route, Vec3.atBottomCenterOf(at), yaw)
					.orElseThrow(() -> new AssertionError("Доктор Шелест did not appear"));
		}

		/** The client has Доктор Шелест's entity, his lamp in his hands. */
		static boolean hostSeen(Minecraft client) {
			return client.level != null && client.player != null && client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(48.0))
					.stream().anyMatch(entity -> entity.getType() == PolnochEntities.SHELEST && entity.getMainHandItem().is(PolnochItems.SURGICAL_LAMP));
		}

		static boolean lit(MinecraftServer server, String section) {
			return StealthClientChecks.round(server).power().lit(section);
		}

		/**
		 * v0.6.1: the machine room of the lift as it looks while the cabin goes down: the hand wheel on the winch, the
		 * winch turning, the brake let off (the blocks only: no task is done, the cabin stays).
		 */
		static void machineTurning(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			ServerLevel level = round.level();
			BlockPos drive = round.object("winch").orElseThrow(() -> new AssertionError("no winch")).pos();

			for (BlockPos pos : List.of(drive, drive.west())) {
				BlockState state = level.getBlockState(pos);

				if (state.getBlock() instanceof dev.polnoch.prop.WinchBlock) {
					level.setBlock(pos, state.setValue(dev.polnoch.prop.WinchBlock.HANDLE, true).setValue(dev.polnoch.prop.WinchBlock.TURNING, true),
							net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
				}
			}

			BlockPos brake = round.object("lift_brake").orElseThrow(() -> new AssertionError("no brake")).pos();
			level.setBlock(brake, level.getBlockState(brake).setValue(dev.polnoch.prop.LiftBrakeBlock.RELEASED, true),
					net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
		}

		/** v0.5.1: a door with a lit room behind it (a light block there), and where to stand in front of it, facing it. */
		record DoorStrip(BlockPos door, BlockPos light, Vec3 feet, float yaw) {
		}

		/**
		 * v0.5.1: the shut door of the Institute nearest to map cell (x, y, z) that has an empty cell behind it gets a light
		 * block (level 15) there: the room behind the door is lit, the side of (x, y, z) stays dark.
		 */
		static DoorStrip lightBehindDoor(MinecraftServer server, int x, int y, int z) {
			Round round = StealthClientChecks.round(server);
			ServerLevel level = round.level();
			BlockPos from = round.toWorld(new BlockPos(x, y, z));
			List<BlockPos> doors = new ArrayList<>();

			for (BlockPos pos : BlockPos.betweenClosed(from.offset(-16, -1, -16), from.offset(16, 1, 16))) {
				BlockState state = level.getBlockState(pos);

				if (state.getBlock() instanceof InstituteDoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER && InstituteDoorBlock.shut(state)) {
					doors.add(pos.immutable());
				}
			}

			doors.sort(Comparator.comparingDouble(pos -> pos.distSqr(from)));

			for (BlockPos door : doors) {
				Direction facing = level.getBlockState(door).getValue(DoorBlock.FACING);
				boolean frontNear = door.relative(facing).distSqr(from) <= door.relative(facing.getOpposite()).distSqr(from);
				// From the door towards the side of (x, y, z): the dark side, where the strip lies.
				Direction out = frontNear ? facing : facing.getOpposite();
				BlockPos room = door.relative(out.getOpposite());

				if (!level.getBlockState(room).isAir() || !standable(level, door.relative(out))) {
					continue;
				}

				for (int back = 3; back >= 2; back--) {
					BlockPos feet = door.relative(out, back);

					if (standable(level, feet)) {
						level.setBlockAndUpdate(room, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, 15));
						return new DoorStrip(door, room, Vec3.atBottomCenterOf(feet), out.getOpposite().toYRot());
					}
				}
			}

			throw new AssertionError("no shut door with an empty cell behind it near " + from + " (doors " + doors + ")");
		}

		/** v0.5.1: a door and where to stand in front of it, facing it. */
		record DoorSpot(BlockPos door, Vec3 feet, float yaw) {
		}

		/**
		 * v0.5.1: the door of the Institute with this lock nearest to the corridor of the wards, and a place two or three
		 * blocks in front of it (on the side it faces, else the other), looking at it.
		 */
		static DoorSpot lockedDoor(MinecraftServer server, DoorLock lock) {
			Round round = StealthClientChecks.round(server);
			ServerLevel level = round.level();
			MapTemplate map = round.definition().mapTemplate();
			BlockPos from = round.toWorld(new BlockPos(74, WhiteHospital.GROUND_Y, 19));
			List<BlockPos> doors = new ArrayList<>();

			for (BlockPos pos : BlockPos.betweenClosed(round.toWorld(BlockPos.ZERO), round.toWorld(new BlockPos(map.sizeX() - 1, map.sizeY() - 1, map.sizeZ() - 1)))) {
				BlockState state = level.getBlockState(pos);

				if (state.getBlock() instanceof InstituteDoorBlock && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.LOWER
						&& Doors.lock(level, pos).orElse(DoorLock.NONE) == lock) {
					doors.add(pos.immutable());
				}
			}

			doors.sort(Comparator.comparingDouble(pos -> pos.distSqr(from)));

			for (BlockPos door : doors) {
				Direction facing = level.getBlockState(door).getValue(DoorBlock.FACING);

				for (Direction out : List.of(facing, facing.getOpposite())) {
					for (int back = 3; back >= 2; back--) {
						BlockPos feet = door.relative(out, back);

						if (standable(level, feet) && standable(level, door.relative(out))) {
							return new DoorSpot(door, Vec3.atBottomCenterOf(feet), out.getOpposite().toYRot());
						}
					}
				}
			}

			throw new AssertionError("no door locked " + lock + " with room to stand in front of it: " + doors);
		}

		/** The round has a strip of light under the door (the clients get it with the light field). */
		static boolean stripUnder(MinecraftServer server, BlockPos door) {
			return StealthClientChecks.round(server).atmosphere().doorStrips().containsKey(door);
		}

		static void unlight(MinecraftServer server, BlockPos light) {
			StealthClientChecks.round(server).level().setBlockAndUpdate(light, Blocks.AIR.defaultBlockState());
		}

		private static boolean standable(ServerLevel level, BlockPos feet) {
			return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
					&& level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
					&& !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty();
		}
	}

	/** Server-side setup of the atmosphere part (stage 9). */
	static final class AtmosphereClientChecks {
		private AtmosphereClientChecks() {
		}

		/**
		 * The breaker of the ground floor goes down (the floor had light): its emergency lamps come on. Where the first of
		 * them shines from.
		 */
		static Vec3 emergencyOnGround(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			round.power().set("ground", false);
			List<Integer> ids = round.atmosphere().emergency("ground");

			if (ids.isEmpty()) {
				throw new AssertionError("the ground floor lost its light and has no emergency lamps");
			}

			return round.light().sources().stream().filter(source -> source.id() == ids.getFirst()).findFirst()
					.orElseThrow(() -> new AssertionError("the emergency lamp is not in the light field")).pos();
		}

		/** Feet two or three blocks from a light, on a floor, where it shines. */
		static Vec3 standNear(MinecraftServer server, Vec3 light) {
			Round round = StealthClientChecks.round(server);
			ServerLevel level = round.level();
			BlockPos base = BlockPos.containing(light);

			for (int down = 1; down <= 5; down++) {
				for (int[] side : new int[][] {{3, 0}, {-3, 0}, {0, 3}, {0, -3}, {2, 2}, {-2, -2}, {2, -2}, {-2, 2}}) {
					BlockPos feet = base.offset(side[0], -down, side[1]);

					if (level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
							&& level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()
							&& !level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty()) {
						return Vec3.atBottomCenterOf(feet);
					}
				}
			}

			throw new AssertionError("no floor near the emergency lamp at " + light);
		}

		/** An orderly at a post on the ground floor of the hospital, looking along {@code yaw}. */
		static void orderly(MinecraftServer server, int x, int z, float yaw) {
			Round round = StealthClientChecks.round(server);
			BlockPos at = round.toWorld(new BlockPos(x, WhiteHospital.GROUND_Y, z));
			round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), Vec3.atBottomCenterOf(at), yaw)
					.orElseThrow(() -> new AssertionError("the orderly did not appear"));
		}

		/** The test teammate stands in the corridor of the wards, facing the player. */
		static void teammateAhead(MinecraftServer server, int x, int z) {
			Round round = StealthClientChecks.round(server);
			ServerPlayer mate = server.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate == null) {
				throw new AssertionError("the test teammate is not on the server");
			}

			Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, WhiteHospital.GROUND_Y, z)));
			TestPlayers.teleport(mate, round.level(), at);
			mate.snapTo(at.x, at.y, at.z, 90.0F, 0.0F);
		}

		/** The clouding ends, as an antidote ends it. */
		static void cure(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			Round round = StealthClientChecks.round(server);

			if (player == null || !round.participant(player.getUUID()).map(participant -> participant.gear().cure(player)).orElse(false)) {
				throw new AssertionError("the player was not clouded");
			}
		}
	}

	/** Server-side setup of the menagerie part (stage 7). */
	static final class MenagerieClientChecks {
		private MenagerieClientChecks() {
		}

		/** The teammate waits in the closet of the trap gallery, behind its door, out of every enemy's way. */
		static void closet(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			ServerPlayer mate = server.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate == null) {
				throw new AssertionError("the test teammate is not on the server");
			}

			Vec3 closet = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(47, 1, 28)));
			mate.snapTo(closet.x, closet.y, closet.z, 0.0F, 0.0F);
		}

		/** The enemies of stage 7 at posts in their pens, the orderly of every zone in a row; the threat director on. */
		static void enemies(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			post(round, EnemyDefinition.BRUTE, 8, 1, 8, 0.0F, Optional.empty());
			post(round, EnemyDefinition.LISTENER, 28, 1, 5, 0.0F, Optional.empty());
			post(round, EnemyDefinition.CRAWLER, 43, 4, 6, 0.0F, Optional.empty());
			post(round, EnemyDefinition.WHISPERER, 57, 1, 6, 0.0F, Optional.empty());

			for (int i = 0; i < EnemyDefinition.LOOKS.size(); i++) {
				post(round, EnemyDefinition.ORDERLY, 53 + i * 2, 1, 24, 180.0F, Optional.of(EnemyDefinition.LOOKS.get(i)));
			}

			round.threat().force();
		}

		private static void post(Round round, Identifier type, int x, int y, int z, float yaw, Optional<String> look) {
			BlockPos at = round.toWorld(new BlockPos(x, y, z));
			round.enemies().spawn(type, List.of(at), Vec3.atBottomCenterOf(at), yaw, look).orElseThrow(() -> new AssertionError(type + " did not appear"));
		}

		/** The night vision a player sees the whisperer through (and the dark pens). */
		static void nightVision(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);

			if (player != null) {
				player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 20 * 300, 0, false, false));
			}
		}

		/** The module key of a player out of play: the next camera. */
		static void operate(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);

			if (player == null) {
				throw new AssertionError(name + " is not on the server");
			}

			StealthClientChecks.round(server).onGearKey(player, GearKeyPayload.Key.CAMERA_NEXT);

			if (!StealthClientChecks.round(server).cameras().operating(player.getUUID())) {
				throw new AssertionError(name + " does not watch a camera");
			}
		}

		/** The camera the player watches is at one end of its sweep (the same end in every run). */
		static boolean cameraTurned(MinecraftServer server, String name) {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			return player != null && StealthClientChecks.round(server).cameras().watched(player.getUUID())
					.map(camera -> camera.sweepPosition() > 0.995).orElse(false);
		}

		/** The client has an enemy's entity of this type near. */
		static boolean seen(Minecraft client, net.minecraft.world.entity.EntityType<?> type) {
			return client.level != null && client.player != null && client.level.getEntitiesOfClass(EnemyEntity.class, client.player.getBoundingBox().inflate(24.0))
					.stream().anyMatch(entity -> entity.getType() == type);
		}
	}

	/**
	 * Server-side setup of the turntable (stage 8): a studio built in the instance beside the menagerie's plan (map x 72–104,
	 * z 0–20; the plan ends at x 63) — light grey walls, a stone floor, the air of the room all light blocks; and dummies of
	 * every model in a row along x, five at a time, frozen in a pose.
	 */
	static final class TurntableClientChecks {
		static final int FOV = 50;
		static final float PITCH = 4.0F;
		/** The frames are looked at against the art guide pixel by pixel: Full HD, not the test window's 854x480. */
		static final int FILM_WIDTH = 1920;
		static final int FILM_HEIGHT = 1080;
		/** The models: a body, or a body and its look ("orderly:rust"). */
		static final List<List<String>> GROUPS = List.of(
				List.of("orderly", "orderly:rust", "orderly:silence", "orderly:depth", "orderly:pines"),
				List.of("brute", "listener", "crawler", "whisperer", "hound"),
				List.of("shelest", "stoker", "librarian", "machinist", "huntsman"));
		static final List<String> GROUP_NAMES = List.of("orderly", "roster", "hosts");
		/** The four sides: the front, its right side, the back, its left side (the camera is to the south). */
		static final List<String> VIEWS = List.of("front", "right", "back", "left");
		static final float[] YAWS = {0.0F, -90.0F, 180.0F, 90.0F};
		/**
		 * Two frames of key poses for every group, one pose a model: "clip@seconds" (a walk or a run: blocks walked, just
		 * past a foot coming down — a stride at its widest, not the legs passing each other).
		 */
		static final List<List<List<String>>> POSES = List.of(
				List.of(List.of("walk@0.1", "attack@0.34", "scream@0.3", "search@0.55", "grab@0.35"),
						List.of("run@0.12", "open@1.3", "listen@0.7", "stun@0.5", "throw@0.34")),
				List.of(List.of("smash@0.46", "listen@0.7", "attack@0.24", "steal@0.8", "attack@0.24"),
						List.of("run@0.12", "scream@0.3", "ambush@0.6", "walk@0.45", "run@0.08")),
				List.of(List.of("walk@0.1", "attack@0.39", "listen@0.7", "scream@0.3", "search@0.55"),
						List.of("search@0.6", "run@0.12", "scream@0.3", "attack@0.34", "throw@0.4")));
		private static final int X0 = 72;
		private static final int X1 = 104;
		private static final int Z0 = 0;
		private static final int Z1 = 20;
		private static final int TOP = 8;
		/** The row of models and where the camera stands. */
		private static final double ROW_Z = 6.5;
		private static final double CAMERA_Z = 14.0;
		private static final double SPACING = 2.3;
		private static final List<EnemyEntity> SHOWN = new java.util.ArrayList<>();

		/** A frame of the turntable at Full HD (the HUD hidden: its panels are laid out for the window). */
		static void film(ClientGameTestContext context, String name) {
			context.takeScreenshot(TestScreenshotOptions.of(name).withSize(FILM_WIDTH, FILM_HEIGHT));
		}

		private TurntableClientChecks() {
		}

		static void build(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			ServerLevel level = round.level();
			BlockState wall = block("minecraft:light_gray_concrete");
			BlockState floor = block("minecraft:polished_andesite");

			for (int x = X0; x <= X1; x++) {
				for (int z = Z0; z <= Z1; z++) {
					for (int y = 0; y <= TOP; y++) {
						boolean shell = x == X0 || x == X1 || z == Z0 || z == Z1 || y == TOP;
						BlockState state = y == 0 ? floor : shell ? wall : light(true);
						level.setBlock(round.toWorld(new BlockPos(x, y, z)), state, 2);
					}
				}
			}
		}

		private static BlockState block(String text) {
			try {
				return net.minecraft.commands.arguments.blocks.BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, text, false).blockState();
			} catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
				throw new AssertionError(text + ": " + e.getMessage(), e);
			}
		}

		private static BlockState light(boolean on) {
			return on ? net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState().setValue(net.minecraft.world.level.block.LightBlock.LEVEL, 15)
					: net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
		}

		/** The air of the room: all light, or dark. */
		static void lights(MinecraftServer server, boolean on) {
			Round round = StealthClientChecks.round(server);

			for (int x = X0 + 1; x < X1; x++) {
				for (int z = Z0 + 1; z < Z1; z++) {
					for (int y = 1; y < TOP; y++) {
						round.level().setBlock(round.toWorld(new BlockPos(x, y, z)), light(on), 2);
					}
				}
			}
		}

		/** Takes the studio down again (the instance keeps nothing of it for later rounds). */
		static void demolish(MinecraftServer server) {
			clear(server);
			Round round = StealthClientChecks.round(server);

			for (int x = X0; x <= X1; x++) {
				for (int z = Z0; z <= Z1; z++) {
					for (int y = 0; y <= TOP; y++) {
						round.level().setBlock(round.toWorld(new BlockPos(x, y, z)), light(false), 2);
					}
				}
			}
		}

		/** Where the camera stands: in front of the middle of the row. */
		static Vec3 camera(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			Vec3 origin = Vec3.atLowerCornerOf(round.toWorld(new BlockPos(0, 1, 0)));
			return origin.add((X0 + X1 + 1) / 2.0, 0.0, CAMERA_Z);
		}

		/** The models of a group in a row, facing the camera, standing still. */
		static void lineup(MinecraftServer server, int group) {
			clear(server);
			Round round = StealthClientChecks.round(server);
			List<String> models = GROUPS.get(group);
			Vec3 origin = Vec3.atLowerCornerOf(round.toWorld(new BlockPos(0, 1, 0)));
			double first = (X0 + X1 + 1) / 2.0 - SPACING * (models.size() - 1) / 2.0;

			for (int i = 0; i < models.size(); i++) {
				String[] model = models.get(i).split(":");
				EnemyEntity enemy = PolnochEntities.enemyBody(Polnoch.id(model[0])).create(round.level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);

				if (enemy == null) {
					throw new AssertionError("no entity for " + models.get(i));
				}

				Vec3 at = origin.add(first + SPACING * i, 0.0, ROW_Z);
				enemy.snapTo(at.x, at.y, at.z, 0.0F, 0.0F);
				enemy.face(towardCamera(enemy, camera(server)));
				enemy.setLook(model.length > 1 ? model[1] : EnemyDefinition.DEFAULT_LOOK);
				enemy.setShow("idle@0");
				round.level().addFreshEntity(enemy);
				SHOWN.add(enemy);
			}
		}

		static void face(MinecraftServer server, float yaw) {
			Vec3 camera = camera(server);

			for (EnemyEntity enemy : SHOWN) {
				enemy.face(towardCamera(enemy, camera) + yaw);
				enemy.setShow("idle@0");
			}
		}

		/**
		 * The yaw at which a dummy faces the camera: every model of the row is seen from the same side (turned only by
		 * the yaw of the frame), not from the side the row puts it at.
		 */
		private static float towardCamera(EnemyEntity enemy, Vec3 camera) {
			return (float) Math.toDegrees(Math.atan2(enemy.getX() - camera.x, camera.z - enemy.getZ()));
		}

		/** A pose for every model of the group (the second list of poses, or the first), from three-quarters. */
		static void pose(MinecraftServer server, int group, int set) {
			List<String> poses = POSES.get(group).get(set);
			Vec3 camera = camera(server);

			for (int i = 0; i < SHOWN.size(); i++) {
				SHOWN.get(i).face(towardCamera(SHOWN.get(i), camera) - 30.0F);
				SHOWN.get(i).setShow(poses.get(i));
			}
		}

		static void clear(MinecraftServer server) {
			SHOWN.forEach(EnemyEntity::discard);
			SHOWN.clear();
		}

		/** How many dummies of the studio the client has. */
		static int seen(Minecraft client) {
			return client.level == null || client.player == null ? -1 : client.level.getEntitiesOfClass(EnemyEntity.class,
					client.player.getBoundingBox().inflate(24.0), enemy -> !enemy.show().isEmpty()).size();
		}

		/**
		 * The teammate in the lit pen of the whisperer, an orderly two blocks north of them looking their way: it sees
		 * them, comes and grabs them. Returns the orderly's entity id.
		 */
		static int grabScene(MinecraftServer server) {
			Round round = StealthClientChecks.round(server);
			ServerPlayer mate = server.getPlayerList().getPlayer(TestPlayers.uuid(TEAMMATE));

			if (mate == null) {
				throw new AssertionError("the test teammate is not on the server");
			}

			Vec3 spot = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(57, 1, 6)));
			mate.snapTo(spot.x, spot.y, spot.z, 180.0F, 0.0F);
			// Full light on them: seen at once.
			round.level().setBlockAndUpdate(round.toWorld(new BlockPos(57, 3, 6)), net.minecraft.world.level.block.Blocks.LIGHT.defaultBlockState());
			BlockPos post = round.toWorld(new BlockPos(57, 1, 3));
			return round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(post), Vec3.atBottomCenterOf(post), 0.0F)
					.orElseThrow(() -> new AssertionError("the orderly did not appear")).mob().getId();
		}

		static boolean teammateGrabbed(MinecraftServer server) {
			return StealthClientChecks.round(server).enemies().grabbed(TestPlayers.uuid(TEAMMATE));
		}

		/** The client sees the teammate held. */
		static boolean teammateHeld(Minecraft client) {
			return client.level != null && client.level.players().stream().anyMatch(player -> player.getName().getString().equals(TEAMMATE)
					&& ClientBody.state(player).map(BodyState::grabbed).orElse(false));
		}
	}

	/** Server-side checks of the map editor part (stage 12). */
	static final class EditorClientChecks {
		private EditorClientChecks() {
		}

		static EditSession session() {
			return MapEditor.sessions().stream().filter(EditSession::ready).findFirst().orElseThrow(() -> new AssertionError("nobody edits a map"));
		}

		static String dimension(MinecraftServer server) {
			return session().level().dimension().identifier().toString();
		}

		/** The middle of the floor of the map's cell (x, y, z). */
		static Vec3 feet(MinecraftServer server, int x, int y, int z) {
			return Vec3.atBottomCenterOf(session().origin().offset(x, y, z));
		}

		static int route(MinecraftServer server, String name) {
			return session().markup().routes().getOrDefault(name, List.of()).size();
		}

		/** The package exported as {@code name} reads back with the route «test» and the search point in the wall. */
		static boolean exported(String name) {
			Path folder = MapEditor.exportFolder(name);

			if (!Files.exists(folder.resolve(MapPackage.META)) || !Files.exists(folder.resolve(MapPackage.BLOCKS))) {
				return false;
			}

			try {
				MapTemplate read = MapPackage.load(folder);
				return read.routes().getOrDefault("test", List.of()).size() == 3 && read.searchPoints().contains(new BlockPos(15, 1, 4));
			} catch (IOException e) {
				throw new AssertionError("the exported package does not read back: " + e.getMessage(), e);
			}
		}
	}

	/** Server-side checks of the client test (run on the server thread through computeOnServer). */
	static final class TrialClientChecks {
		private TrialClientChecks() {
		}

		record Spot(String dimension, BlockPos feet, BlockPos target) {
		}

		static Optional<Round> round(MinecraftServer server) {
			return TrialManager.get(server).flatMap(manager -> manager.rounds().stream().findFirst());
		}

		/** Where to stand to reach the first fuse of the round, and the fuse itself. */
		static Spot fuseSpot(MinecraftServer server) {
			Round round = round(server).orElseThrow(() -> new AssertionError("no round is running"));
			BlockPos target = round.objectives().pickupPositions("fuses").getFirst();
			ServerLevel level = round.level();
			int[][] offsets = {{0, 2}, {0, -2}, {2, 0}, {-2, 0}, {1, 2}, {-1, 2}, {1, -2}, {-1, -2}};

			for (int[] offset : offsets) {
				BlockPos feet = target.offset(offset[0], -1, offset[1]);

				if (level.getBlockState(feet).isAir() && level.getBlockState(feet.above()).isAir() && !level.getBlockState(feet.below()).isAir()) {
					return new Spot(level.dimension().identifier().toString(), feet, target);
				}
			}

			throw new AssertionError("no place to stand next to the fuse at " + target);
		}

		static int progress(MinecraftServer server, String task) {
			return round(server).flatMap(round -> round.objectives().task(task)).map(TaskRuntime::progress).orElse(0);
		}

		static boolean roundMissesAPlayer(MinecraftServer server) {
			return round(server).map(round -> round.state() == RoundState.PLAYING
					&& round.participants().stream().anyMatch(participant -> !participant.connected())).orElse(false);
		}
	}
}
