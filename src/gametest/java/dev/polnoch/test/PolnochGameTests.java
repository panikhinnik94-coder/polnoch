package dev.polnoch.test;

import java.util.List;

import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.serialization.JsonOps;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.modprotocol.v1.ModProtocolRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.config.ConfigManager;
import dev.polnoch.config.PolnochConfig;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.ContentReport;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.registry.PolnochItems;

/** Server GameTests of the stage 0 skeleton. They run with {@code ./gradlew build} (task runGameTest). */
public class PolnochGameTests {
	@GameTest
	public void modInitialized(GameTestHelper helper) {
		helper.assertTrue(Polnoch.isInitialized(), "Polnoch.onInitialize() did not finish");
		helper.assertTrue(BuiltInRegistries.ITEM.containsKey(Polnoch.id("debug_marker")), "item polnoch:debug_marker is not registered");
		helper.assertTrue(PolnochItems.all().contains(PolnochItems.DEBUG_MARKER), "PolnochItems.all() misses the debug marker");
		helper.succeed();
	}

	/** The shipped balance file loads without errors and holds the numbers of docs/BIBLE.md. */
	@GameTest
	public void balanceMatchesBible(GameTestHelper helper) {
		ContentReport report = ContentManager.lastReport();
		helper.assertTrue(report.problems().isEmpty(), "content errors: " + report.problems());

		BalanceDefinition balance = defaultBalance(helper);
		helper.assertValueEqual(balance.players().min(), 1, "players.min");
		helper.assertValueEqual(balance.players().max(), 4, "players.max");
		helper.assertValueEqual(balance.enemiesFor(1), 3, "enemies for 1 player");
		helper.assertValueEqual(balance.enemiesFor(4), 6, "enemies for 4 players");
		helper.assertValueEqual(balance.enemies().hostAppearsAtStage(), 2, "enemies.host_appears_at_stage");
		helper.assertValueEqual(balance.trialMinutes().targetMin(), 15.0, "trial_minutes.target_min");
		helper.assertValueEqual(balance.trialMinutes().targetMax(), 25.0, "trial_minutes.target_max");
		helper.assertValueEqual(balance.trialMinutes().limit(), 30.0, "trial_minutes.limit");
		helper.assertValueEqual(balance.stamina().sprintSeconds(), 6.0, "stamina.sprint_seconds");
		helper.assertValueEqual(balance.stamina().fullRecoverySeconds(), 4.0, "stamina.full_recovery_seconds");
		helper.assertValueEqual(balance.noiseRadius().crouchStep(), 2.0, "noise_radius.crouch_step");
		helper.assertValueEqual(balance.noiseRadius().walk(), 6.0, "noise_radius.walk");
		helper.assertValueEqual(balance.noiseRadius().run(), 14.0, "noise_radius.run");
		helper.assertValueEqual(balance.noiseRadius().landing(), 10.0, "noise_radius.landing");
		helper.assertValueEqual(balance.noiseRadius().door(), 6.0, "noise_radius.door");
		helper.assertValueEqual(balance.noiseRadius().doorSlam(), 16.0, "noise_radius.door_slam");
		helper.assertValueEqual(balance.noiseRadius().glassUnderfoot(), 12.0, "noise_radius.glass_underfoot");
		helper.assertValueEqual(balance.noiseRadius().thrownItem(), 20.0, "noise_radius.thrown_item");
		helper.assertValueEqual(balance.noiseRadius().voiceMin(), 4.0, "noise_radius.voice_min");
		helper.assertValueEqual(balance.noiseRadius().voiceMax(), 24.0, "noise_radius.voice_max");
		// Stage 15: the hospital's things (BIBLE, «Числа корпуса» of stage 15).
		helper.assertValueEqual(balance.noiseRadius().ivStand(), 16.0, "noise_radius.iv_stand");
		helper.assertValueEqual(balance.noiseRadius().gurney(), 8.0, "noise_radius.gurney");
		helper.assertValueEqual(balance.noiseRadius().winch(), 14.0, "noise_radius.winch");
		helper.assertValueEqual(balance.noiseRadius().breaker(), 8.0, "noise_radius.breaker");
		helper.assertValueEqual(balance.visibility().rangeFullLight(), 24.0, "visibility.range_full_light");
		helper.assertValueEqual(balance.visibility().fullLightLevel(), 15, "visibility.full_light_level");
		helper.assertValueEqual(balance.visibility().darkMultiplier(), 0.35, "visibility.dark_multiplier");
		helper.assertValueEqual(balance.visibility().darkLightThreshold(), 4, "visibility.dark_light_threshold");
		helper.assertValueEqual(balance.visibility().crouchMultiplier(), 0.5, "visibility.crouch_multiplier");
		helper.assertValueEqual(balance.visibility().coverMultiplier(), 0.2, "visibility.cover_multiplier");
		helper.assertValueEqual(balance.visibility().fullDetectionSeconds(), 1.2, "visibility.full_detection_seconds");
		helper.assertValueEqual(balance.nightVision().fullChargeSeconds(), 450.0, "night_vision.full_charge_seconds");
		helper.assertValueEqual(balance.nightVision().batteryRestorePercent(), 100, "night_vision.battery_restore_percent");
		helper.assertValueEqual(balance.nightVision().flickerBelowPercent(), 5, "night_vision.flicker_below_percent");
		helper.assertValueEqual(balance.downed().reviveWindowSeconds(), 60.0, "downed.revive_window_seconds");
		helper.assertValueEqual(balance.downed().reviveDurationSeconds(), 4.0, "downed.revive_duration_seconds");
		helper.assertValueEqual(balance.downed().healthAfterRevivePercent(), 30, "downed.health_after_revive_percent");
		helper.assertValueEqual(balance.hidingSearch().baseFindChance(), 0.25, "hiding_search.base_find_chance");
		helper.assertValueEqual(balance.hidingSearch().seenEnteringBonus(), 0.5, "hiding_search.seen_entering_bonus");
		helper.assertValueEqual(balance.hidingSearch().holdBreathFindChance(), 0.1, "hiding_search.hold_breath_find_chance");
		helper.assertValueEqual(balance.ratingS().maxMinutes(), 12.0, "rating_s.max_minutes");
		helper.assertValueEqual(balance.ratingS().maxDetections(), 2, "rating_s.max_detections");

		// Stage 2: «Числа этапа 2» in docs/BIBLE.md.
		helper.assertValueEqual(balance.stamina().recoveryDelaySeconds(), 0.5, "stamina.recovery_delay_seconds");
		helper.assertValueEqual(balance.stamina().sprintAgainPercent(), 25, "stamina.sprint_again_percent");
		helper.assertValueEqual(balance.stamina().vaultCostPercent(), 15, "stamina.vault_cost_percent");
		helper.assertValueEqual(balance.stamina().slideCostPercent(), 25, "stamina.slide_cost_percent");
		// v0.6.1 (Issue #20): jumps cost stamina, a running one's landing breaks the pace.
		helper.assertValueEqual(balance.stamina().jumpCostPercent(), 5, "stamina.jump_cost_percent");
		helper.assertValueEqual(balance.stamina().runJumpCostPercent(), 25, "stamina.run_jump_cost_percent");
		helper.assertValueEqual(balance.stamina().stumbleSeconds(), 0.5, "stamina.stumble_seconds");
		helper.assertValueEqual(balance.stamina().stumblePercent(), 40, "stamina.stumble_percent");
		helper.assertValueEqual(balance.downed().reviveRange(), 2.5, "downed.revive_range");
		helper.assertValueEqual(balance.health().woundedBelowPercent(), 70, "health.wounded_below_percent");
		helper.assertValueEqual(balance.health().badlyWoundedBelowPercent(), 35, "health.badly_wounded_below_percent");
		helper.assertValueEqual(balance.health().woundedSlowdownPercent(), 10, "health.wounded_slowdown_percent");
		helper.assertValueEqual(balance.health().badlyWoundedSlowdownPercent(), 25, "health.badly_wounded_slowdown_percent");
		helper.assertValueEqual(balance.health().bloodWoundedSeconds(), 2.0, "health.blood_wounded_seconds");
		helper.assertValueEqual(balance.health().bloodBadlyWoundedSeconds(), 1.0, "health.blood_badly_wounded_seconds");
		helper.assertValueEqual(balance.moves().vaultSeconds(), 0.6, "moves.vault_seconds");
		helper.assertValueEqual(balance.moves().vaultMaxHeight(), 1.6, "moves.vault_max_height");
		helper.assertValueEqual(balance.moves().slideSeconds(), 0.8, "moves.slide_seconds");
		helper.assertValueEqual(balance.moves().slideSpeed(), 9.0, "moves.slide_speed");
		helper.assertValueEqual(balance.doors().openSeconds(), 1.5, "doors.open_seconds");
		helper.assertValueEqual(balance.doors().closeSeconds(), 1.0, "doors.close_seconds");
		helper.assertValueEqual(balance.doors().ajarPercent(), 35, "doors.ajar_percent");
		helper.assertValueEqual(balance.doors().unlockSeconds(), 1.0, "doors.unlock_seconds");
		helper.assertValueEqual(balance.doors().unboardSeconds(), 4.0, "doors.unboard_seconds");

		// Stage 3: «Числа скрытности» in docs/BIBLE.md.
		BalanceDefinition.Stealth stealth = balance.stealth();
		helper.assertValueEqual(stealth.stillMultiplier(), 0.8, "stealth.still_multiplier");
		helper.assertValueEqual(stealth.sprintMultiplier(), 1.25, "stealth.sprint_multiplier");
		helper.assertValueEqual(stealth.stepBlocks(), 1.6, "stealth.step_blocks");
		helper.assertValueEqual(stealth.carpetMultiplier(), 0.5, "stealth.floors.carpet");
		// Stage 23: the floors of the Institute — linoleum is quiet, floor tile rings.
		helper.assertValueEqual(stealth.linoleumMultiplier(), 0.75, "stealth.floors.linoleum");
		helper.assertValueEqual(stealth.tileMultiplier(), 1.25, "stealth.floors.tile");
		helper.assertValueEqual(stealth.metalMultiplier(), 1.5, "stealth.floors.metal");
		helper.assertValueEqual(stealth.glassMultiplier(), 1.3, "stealth.floors.glass");
		helper.assertValueEqual(stealth.waterMultiplier(), 1.5, "stealth.floors.water");
		helper.assertValueEqual(stealth.wallCost(), 8.0, "stealth.wall_cost");
		helper.assertValueEqual(stealth.doorCost(), 4.0, "stealth.door_cost");
		helper.assertValueEqual(stealth.hideSeconds(), 1.0, "stealth.hide_seconds");
		helper.assertValueEqual(stealth.holdBreathSeconds(), 8.0, "stealth.hold_breath_seconds");
		helper.assertValueEqual(stealth.breathRecoverySeconds(), 6.0, "stealth.breath_recovery_seconds");
		helper.assertValueEqual(stealth.heartbeatRange(), 12.0, "stealth.heartbeat_range");
		helper.assertValueEqual(stealth.throwSpeed(), 1.2, "stealth.throw_speed");
		helper.assertValueEqual(balance.pings().lifetimeSeconds(), 8.0, "pings.lifetime_seconds");
		helper.assertValueEqual(balance.pings().range(), 64.0, "pings.range");
		helper.succeed();
	}

	/** Broken content is rejected with a message that names the file's field. */
	@GameTest
	public void invalidContentNamesTheField(GameTestHelper helper) {
		JsonObject valid = BalanceDefinition.CODEC.encodeStart(JsonOps.INSTANCE, defaultBalance(helper)).getOrThrow().getAsJsonObject();
		helper.assertTrue(ContentManager.BALANCE.decode(valid).problems().isEmpty(), "re-encoded default balance must be valid");

		JsonObject missing = valid.deepCopy();
		missing.getAsJsonObject("stamina").remove("sprint_seconds");
		String text = problems(ContentManager.BALANCE.decode(missing).problems());
		helper.assertTrue(text.contains("stamina") && text.contains("missing field 'sprint_seconds'"), "missing field must be named: " + text);

		JsonObject typo = valid.deepCopy();
		typo.getAsJsonObject("noise_radius").addProperty("rnu", 5);
		text = problems(ContentManager.BALANCE.decode(typo).problems());
		helper.assertTrue(text.contains("unknown field 'rnu'") && text.contains("did you mean 'run'"), "unknown field must be named: " + text);

		JsonObject outOfRange = valid.deepCopy();
		outOfRange.getAsJsonObject("noise_radius").addProperty("run", -3);
		text = problems(ContentManager.BALANCE.decode(outOfRange).problems());
		helper.assertTrue(text.contains("noise_radius.run") && text.contains("-3"), "range error must name noise_radius.run: " + text);

		JsonObject wrongType = valid.deepCopy();
		wrongType.getAsJsonObject("visibility").addProperty("dark_multiplier", "dark");
		text = problems(ContentManager.BALANCE.decode(wrongType).problems());
		helper.assertTrue(text.contains("visibility") && text.contains("dark_multiplier"), "type error must name visibility.dark_multiplier: " + text);

		text = problems(ContentManager.decodeText(ContentManager.BALANCE, "{\"players\": {\"min\": 1,}").problems());
		helper.assertTrue(text.startsWith("invalid JSON"), "broken JSON must be reported as such: " + text);
		helper.succeed();
	}

	@GameTest
	public void configParsing(GameTestHelper helper) {
		ConfigManager.LoadResult complete = ConfigManager.parse("{\"schema_version\": 1, \"debug_on_start\": true}");
		helper.assertTrue(complete.errors().isEmpty() && complete.config().debugOnStart(), "valid config: " + complete);
		helper.assertTrue(!complete.needsRewrite(), "a complete config must not be rewritten: " + complete);

		ConfigManager.LoadResult empty = ConfigManager.parse("{}");
		helper.assertTrue(empty.errors().isEmpty() && empty.config().equals(PolnochConfig.DEFAULTS), "empty config must give defaults: " + empty);
		helper.assertTrue(empty.needsRewrite(), "missing options must be written back: " + empty);

		ConfigManager.LoadResult broken = ConfigManager.parse("{\"debug_on_start\": tru");
		helper.assertTrue(!broken.errors().isEmpty() && broken.config().equals(PolnochConfig.DEFAULTS), "broken JSON must fall back to defaults: " + broken);

		ConfigManager.LoadResult wrongType = ConfigManager.parse("{\"debug_on_start\": \"yes\"}");
		helper.assertTrue(!wrongType.errors().isEmpty() && wrongType.errors().getFirst().contains("debug_on_start"), "wrong type must name the option: " + wrongType);

		ConfigManager.LoadResult unknown = ConfigManager.parse("{\"debug_on_strat\": true}");
		helper.assertTrue(unknown.errors().isEmpty() && !unknown.warnings().isEmpty(), "unknown option must be a warning: " + unknown);
		helper.succeed();
	}

	@GameTest
	public void networkProtocol(GameTestHelper helper) {
		helper.assertTrue(ModProtocolRegistry.get(PolnochNetwork.PROTOCOL_ID) != null, "mod protocol is not registered");
		helper.assertTrue(PolnochNetwork.isCompatible(PolnochNetwork.versionString()), "own protocol version must be compatible");
		helper.assertTrue(!PolnochNetwork.isCompatible(Integer.toString(PolnochNetwork.PROTOCOL_VERSION + 1)), "a newer protocol must be rejected");
		helper.assertTrue(!PolnochNetwork.isCompatible(Integer.toString(PolnochNetwork.PROTOCOL_VERSION - 1)), "an older protocol must be rejected");
		helper.succeed();
	}

	@GameTest
	public void polnochCommand(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
		CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("polnoch");
		helper.assertTrue(root != null, "/polnoch is not registered");

		for (String child : List.of("version", "reload", "debug")) {
			helper.assertTrue(root.getChild(child) != null, "/polnoch " + child + " is not registered");
		}

		CommandSourceStack source = server.createCommandSourceStack();
		boolean debugBefore = DebugMode.isEnabled();

		try {
			helper.assertValueEqual(dispatcher.execute("polnoch version", source), 1, "/polnoch version result");
			dispatcher.execute("polnoch debug on", source);
			helper.assertTrue(DebugMode.isEnabled(), "/polnoch debug on did not enable debug mode");
			dispatcher.execute("polnoch debug off", source);
			helper.assertTrue(!DebugMode.isEnabled(), "/polnoch debug off did not disable debug mode");
		} catch (CommandSyntaxException e) {
			throw helper.assertionException("command failed: " + e.getMessage());
		} finally {
			DebugMode.set(server, debugBefore);
		}

		helper.succeed();
	}

	private static BalanceDefinition defaultBalance(GameTestHelper helper) {
		return ContentManager.BALANCE.get(BalanceDefinition.DEFAULT_ID)
				.orElseThrow(() -> helper.assertionException("balance " + BalanceDefinition.DEFAULT_ID + " is not loaded"));
	}

	private static String problems(List<String> problems) {
		return String.join(" | ", problems);
	}
}
