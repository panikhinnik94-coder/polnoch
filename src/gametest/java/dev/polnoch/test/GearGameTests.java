package dev.polnoch.test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.body.HealthStage;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.gear.ConsumableDefinition;
import dev.polnoch.gear.ContainerKind;
import dev.polnoch.gear.Gear;
import dev.polnoch.gear.GearState;
import dev.polnoch.gear.Kit;
import dev.polnoch.gear.Loadout;
import dev.polnoch.gear.Lockpicking;
import dev.polnoch.gear.Loot;
import dev.polnoch.gear.LootContainerBlock;
import dev.polnoch.gear.LootTable;
import dev.polnoch.gear.ModuleDefinition;
import dev.polnoch.gear.Modules;
import dev.polnoch.gear.StrongboxBlock;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.net.EchoPayload;
import dev.polnoch.net.GearKeyPayload;
import dev.polnoch.net.LoadoutScreenPayload;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.Habit;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.player.Stat;
import dev.polnoch.player.Stats;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundGear;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of stage 5, gear: the numbers of habits, consumables, modules and loot tables against the Bible; the
 * night vision device's battery draining by time (and slower with «Экономный»), flickering when low, off when empty,
 * a battery putting the whole charge back; consumables applied by holding and stopped by damage; every module with its
 * cooldown, charges and effect; the lock pick's game on the side door; the round inventory (slots, empty hands,
 * overflow to the floor, picking up when there is room, «Запасливый»); searching containers by holding, with noise;
 * loot that a seed decides; the loadout chosen before the start; the radio room's gas. Rounds of Полигон-0 run with
 * {@link RoundOptions#instant}; enemies are brought in by the tests.
 */
public class GearGameTests {
	private static final double EPS = 1e-6;
	private static final float SOUTH = 0.0F;
	private static final float WEST = 90.0F;
	private static final float EAST = -90.0F;
	/** A player hurt again before this many ticks takes no damage. */
	private static final int INVULNERABLE_TICKS = 11;

	private static final Identifier SPARK = Polnoch.id("spark");
	private static final Identifier VIGOR = Polnoch.id("vigor");
	private static final Identifier ECHO = Polnoch.id("echo");
	private static final Identifier BANDAGE = Polnoch.id("bandage");
	private static final Identifier SYRINGE = Polnoch.id("syringe");
	private static final Identifier ANTIDOTE = Polnoch.id("antidote");
	private static final Identifier BATTERY = Polnoch.id("battery");
	private static final Identifier LOCKPICK = Polnoch.id("lockpick");
	private static final Identifier SHOCKER = Polnoch.id("shocker");
	private static final Identifier BOTTLE = Polnoch.id("bottle");
	private static final Identifier BRICK = Polnoch.id("brick");
	private static final Identifier CRACKED_BRICK = Polnoch.id("cracked_brick");

	/**
	 * The numbers of gear match the Bible: the night vision device (450 s, a battery gives the whole charge back,
	 * flicker at 5 %), 3 consumable slots, the 12 habits with their modifiers, the 8 consumables, the 6 modules with
	 * the base and three upgrades each, the loot tables of Полигон-0. Habits stack; a loadout is cut down to what is
	 * allowed.
	 */
	@GameTest
	public void gearMatchesBible(GameTestHelper helper) {
		BalanceDefinition balance = balance(helper);
		assertClose(helper, balance.nightVision().fullChargeSeconds(), 450.0, "100 % of the battery lasts 450 s");
		helper.assertValueEqual(balance.nightVision().batteryRestorePercent(), 100, "a battery gives the whole charge back");
		helper.assertValueEqual(balance.nightVision().flickerBelowPercent(), 5, "the image flickers at 5 %");
		helper.assertValueEqual(balance.gear().consumableSlots(), 3, "up to 3 consumables");

		// Habits: the Bible's twelve.
		helper.assertValueEqual(Set.copyOf(ContentManager.HABIT.entries().keySet()), Set.copyOf(Habit.BIBLE), "habits");
		assertStat(helper, Habit.LIGHT_STEP, Stat.STEP_NOISE, 0.7);
		assertStat(helper, Habit.STEADY_NERVES, Stat.BREATH_TIME, 1.5);
		assertStat(helper, Habit.MEDIC_TRAINING, Stat.REVIVE_TIME, 1.0 / 1.4);
		assertStat(helper, Habit.THRIFTY, Stat.NIGHT_VISION_DRAIN, 0.75);
		assertStat(helper, Habit.NIMBLE_FINGERS, Stat.LOCKPICK_ZONE, 1.5);
		assertStat(helper, Habit.DARK_HORSE, Stat.DARK_VISIBILITY, 0.7);
		assertStat(helper, Habit.SECOND_WIND, Stat.SPRINT_TIME, 1.25);
		assertStat(helper, Habit.NO_PANIC, Stat.CLOUDING_TIME, 0.5);
		assertStat(helper, Habit.ESCAPE_ARTIST, Stat.VAULT_TIME, 0.75);
		assertStat(helper, Habit.SCAVENGER, Stat.SEARCH_TIME, 0.6);
		assertStat(helper, Habit.SCAVENGER, Stat.SEARCH_NOISE, 0.5);
		helper.assertValueEqual(Stats.of(List.of(Habit.HOARDER)).count(Stat.CONSUMABLE_SLOTS), 1, "«Запасливый»: +1 consumable slot");
		helper.assertValueEqual(Stats.of(List.of(Habit.STEEL_SPINE)).count(Stat.SELF_REVIVES), 1, "«Стальной хребет»: gets up alone once");
		assertClose(helper, Stats.NONE.get(Stat.STEP_NOISE), 1.0, "without habits nothing changes");
		Stats two = Stats.of(List.of(Habit.LIGHT_STEP, Habit.SCAVENGER));
		assertClose(helper, two.get(Stat.STEP_NOISE) * two.get(Stat.SEARCH_TIME), 0.7 * 0.6, "habits work together");

		// Consumables: the Bible's list, with the times of stage 5.
		helper.assertValueEqual(ContentManager.CONSUMABLE.entries().size(), 9, "consumables (the cracked brick is the ninth)");
		assertConsumable(helper, BANDAGE, ConsumableDefinition.Effect.HEAL, 3.0, 1);
		assertConsumable(helper, SYRINGE, ConsumableDefinition.Effect.HEAL, 1.5, 3);
		assertConsumable(helper, ANTIDOTE, ConsumableDefinition.Effect.CURE, 1.0, 0);
		assertConsumable(helper, BATTERY, ConsumableDefinition.Effect.BATTERY, 1.0, 0);
		ConsumableDefinition bottle = assertConsumable(helper, BOTTLE, ConsumableDefinition.Effect.THROW, 0.0, 0);
		assertClose(helper, bottle.stunSeconds(), 0.0, "a bottle stuns nobody");
		// The first playtest of v0.1.0: a brick thrown at an enemy stuns it for 3 s; the cracked one is what is left of it.
		ConsumableDefinition brick = assertConsumable(helper, BRICK, ConsumableDefinition.Effect.THROW, 0.0, 0);
		assertClose(helper, brick.stunSeconds(), 3.0, "a brick stuns for 3 s");
		helper.assertTrue(brick.loadout(), "a brick can be brought along");
		ConsumableDefinition cracked = assertConsumable(helper, CRACKED_BRICK, ConsumableDefinition.Effect.THROW, 0.0, 0);
		assertClose(helper, cracked.stunSeconds(), 3.0, "a cracked brick stuns as well");
		helper.assertTrue(!cracked.loadout(), "a cracked brick is not in the loadout");
		assertConsumable(helper, LOCKPICK, ConsumableDefinition.Effect.LOCKPICK, 0.0, 0);
		ConsumableDefinition shocker = assertConsumable(helper, SHOCKER, ConsumableDefinition.Effect.STUN, 0.0, 0);
		assertClose(helper, shocker.stunSeconds(), 5.0, "the shocker stuns for 5 s");
		helper.assertValueEqual(shocker.stack(), 1, "the shocker is single-use");

		// Modules: the Bible's six, base numbers and the upgrade branches.
		helper.assertValueEqual(ContentManager.MODULE.entries().size(), 6, "modules");

		for (ModuleDefinition module : ContentManager.MODULE.entries().values()) {
			helper.assertValueEqual(module.levels().size(), 4, "levels of " + module.name());
		}

		ModuleDefinition spark = module(helper, "spark");
		assertModule(helper, spark, 45, "spark");
		assertClose(helper, spark.level(0).range(), 5.0, "spark: a cone of 5 blocks");
		assertClose(helper, spark.level(0).seconds(), 4.0, "spark: stuns for 4 s");
		helper.assertTrue(spark.level(1).range() > spark.level(0).range(), "spark: the first upgrade reaches further");
		helper.assertTrue(spark.level(2).seconds() > spark.level(1).seconds(), "spark: the second stuns longer");
		helper.assertValueEqual(spark.level(3).charges(), 2, "spark: the third gives a second charge");
		ModuleDefinition vigor = module(helper, "vigor");
		assertModule(helper, vigor, 60, "vigor");
		assertClose(helper, vigor.level(0).radius(), 6.0, "vigor: allies within 6 blocks");
		helper.assertTrue(vigor.level(0).healStages() > 0 && vigor.level(0).speedPercent() > 0, "vigor heals and speeds up");
		helper.assertTrue(vigor.level(2).has(ModuleDefinition.Perk.REVIVE), "vigor: upgraded, it gets the unconscious up");
		helper.assertTrue(vigor.level(3).has(ModuleDefinition.Perk.CURE_CLOUDING), "vigor: upgraded, it ends clouding");
		ModuleDefinition echo = module(helper, "echo");
		assertModule(helper, echo, 40, "echo");
		assertClose(helper, echo.level(0).radius(), 30.0, "echo: 30 blocks");
		assertClose(helper, echo.level(0).seconds(), 8.0, "echo: for 8 s");
		helper.assertTrue(echo.level(1).radius() > echo.level(0).radius(), "echo: a bigger radius");
		helper.assertTrue(echo.level(2).has(ModuleDefinition.Perk.SHOW_TRAPS), "echo: shows traps");
		helper.assertTrue(echo.level(3).has(ModuleDefinition.Perk.TEAM), "echo: marks for the whole team");
		ModuleDefinition fog = module(helper, "fog");
		assertModule(helper, fog, 50, "fog");
		assertClose(helper, fog.level(0).radius(), 5.0, "fog: a cloud of 5 blocks");
		helper.assertTrue(fog.level(1).radius() > fog.level(0).radius(), "fog: a bigger cloud");
		helper.assertTrue(fog.level(2).slowPercent() > 0, "fog: slows enemies");
		helper.assertTrue(fog.level(3).has(ModuleDefinition.Perk.SILENT), "fog: a silent throw");
		ModuleDefinition cricket = module(helper, "cricket");
		assertModule(helper, cricket, 35, "cricket");
		helper.assertTrue(cricket.level(1).throwSpeed() > cricket.level(0).throwSpeed(), "cricket: thrown further");
		helper.assertValueEqual(cricket.level(2).charges(), 2, "cricket: two charges");
		helper.assertTrue(cricket.level(3).has(ModuleDefinition.Perk.VOICE), "cricket: speaks with the player's voice");
		ModuleDefinition snare = module(helper, "snare");
		assertModule(helper, snare, 50, "snare");
		assertClose(helper, snare.level(0).seconds(), 6.0, "snare: holds for 6 s");
		helper.assertTrue(snare.level(1).seconds() > snare.level(0).seconds(), "snare: holds longer");
		helper.assertTrue(snare.level(2).has(ModuleDefinition.Perk.HIDDEN), "snare: unseen by enemies");
		helper.assertValueEqual(snare.level(3).charges(), 2, "snare: two of them");

		// Loot tables of Полигон-0, of the wing of Корпус «Белый» (stage 6), of «Цех «Ржавчина»» (stage 16) and of «Архив
		// «Тишина»» (stage 17).
		helper.assertValueEqual(ContentManager.LOOT.entries().size(), 16, "loot tables");

		for (ContainerKind kind : ContainerKind.values()) {
			helper.assertTrue(ContentManager.LOOT.get(Polnoch.id("polygon/" + kind.id())).isPresent(), "a loot table for " + kind.id());
			helper.assertTrue(ContentManager.LOOT.get(Polnoch.id("white/" + kind.id())).isPresent(), "a loot table of the wing for " + kind.id());
			helper.assertTrue(ContentManager.LOOT.get(Polnoch.id("rust/" + kind.id())).isPresent(), "a loot table of the foundry for " + kind.id());
			helper.assertTrue(ContentManager.LOOT.get(Polnoch.id("silence/" + kind.id())).isPresent(), "a loot table of the archive for " + kind.id());
		}

		// Problems in files are found.
		assertProblem(helper, ContentManager.MODULE, "{\"name\": \"a\", \"description\": \"b\", \"effect\": \"spark\", \"levels\": []}", "levels");
		assertProblem(helper, ContentManager.HABIT, "{\"name\": \"a\", \"description\": \"b\", \"modifiers\": [{\"stat\": \"luck\", \"multiply\": 2}]}",
				"'luck'");

		// A loadout is cut down to what is allowed.
		Loadout wild = new Loadout(Optional.of(ECHO), 7, List.of(Habit.HOARDER, Habit.HOARDER, Habit.THRIFTY, Polnoch.id("nope"), Habit.SCAVENGER,
				Habit.LIGHT_STEP), List.of(SYRINGE, BATTERY, ANTIDOTE, LOCKPICK, SHOCKER, Polnoch.id("diamond")));
		Loadout checked = wild.sanitized(balance);
		helper.assertValueEqual(checked.level(), 3, "the level is at most 3");
		helper.assertValueEqual(checked.habits(), List.of(Habit.HOARDER, Habit.THRIFTY, Habit.SCAVENGER), "known habits, no repeats, at most 3");
		helper.assertValueEqual(checked.consumables(), List.of(SYRINGE, BATTERY, ANTIDOTE, LOCKPICK), "as many consumables as slots (4 with «Запасливый»)");
		helper.assertValueEqual(new Loadout(Optional.of(Polnoch.id("nope")), 0, List.of(), List.of()).sanitized(balance).module(), Optional.empty(),
				"an unknown module is dropped");
		helper.succeed();
	}

	/**
	 * «Лут детерминирован по сиду»: a table rolls the same for the same seed and differently for others; an easy pool
	 * gives more than a hard one. In a round, containers are filled by the round's seed and their place: two rounds with
	 * the same seed have the same things in the same containers. The lock pick's zones come from the seed too.
	 */
	@GameTest(maxTicks = 600)
	public void lootIsDeterminedBySeed(GameTestHelper helper) {
		for (Map.Entry<Identifier, LootTable> entry : ContentManager.LOOT.entries().entrySet()) {
			LootTable table = entry.getValue();

			for (LootTable.Difficulty difficulty : LootTable.Difficulty.values()) {
				Set<List<String>> seen = new HashSet<>();

				for (long seed = 0; seed < 50; seed++) {
					List<String> once = describe(table.roll(difficulty, RandomSource.create(seed)));
					helper.assertValueEqual(describe(table.roll(difficulty, RandomSource.create(seed))), once,
							entry.getKey() + " " + difficulty.id() + " rolls the same for seed " + seed);
					seen.add(once);
				}

				helper.assertTrue(seen.size() > 1, entry.getKey() + " " + difficulty.id() + " rolls differently for different seeds");
			}

			int easy = 0;
			int hard = 0;

			for (long seed = 0; seed < 200; seed++) {
				easy += table.roll(LootTable.Difficulty.EASY, RandomSource.create(seed)).stream().mapToInt(ItemStack::getCount).sum();
				hard += table.roll(LootTable.Difficulty.HARD, RandomSource.create(seed)).stream().mapToInt(ItemStack::getCount).sum();
			}

			helper.assertTrue(easy > hard, entry.getKey() + ": an easy trial gives more (" + easy + ") than a hard one (" + hard + ")");
		}

		BalanceDefinition balance = balance(helper);
		Lockpicking a = new Lockpicking();
		Lockpicking b = new Lockpicking();
		a.start(new BlockPos(5, 64, 5), 77L, balance.gear().lockpick(), 1.0);
		b.start(new BlockPos(5, 64, 5), 77L, balance.gear().lockpick(), 1.0);
		helper.assertTrue(a.center() == b.center(), "the same lock and seed: the same zones");

		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_seed_a");
		Round first = start(helper, List.of(player), 5011L);
		AtomicReference<Round> second = new AtomicReference<>();
		AtomicReference<Map<BlockPos, List<String>>> rolled = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> first + " / " + second.get())
				.then("playing", () -> first.state() == RoundState.PLAYING, () -> {
					Map<BlockPos, Loot.Container> containers = first.gear().loot().containers();
					helper.assertValueEqual(containers.size(), 7, "containers of Полигон-0");
					helper.assertValueEqual(containers.values().stream().filter(c -> c.kind() == ContainerKind.STRONGBOX).count(), 1L, "strongboxes");
					helper.assertValueEqual(containers.values().stream().filter(c -> c.kind() == ContainerKind.SUPPLY_BOX).count(), 3L, "supply boxes");
					helper.assertValueEqual(containers.values().stream().filter(c -> c.kind() == ContainerKind.NIGHTSTAND).count(), 2L, "nightstands");
					helper.assertValueEqual(containers.values().stream().filter(c -> c.kind() == ContainerKind.MEDICINE_CABINET).count(), 1L,
							"medicine cabinets");
					rolled.set(contents(first));
					helper.assertTrue(rolled.get().values().stream().anyMatch(items -> !items.isEmpty()), "something lies in the containers: " + rolled.get());
					first.finish(RoundOutcome.ABORTED);
				})
				.then("first closed", () -> first.state() == RoundState.CLOSED, () -> second.set(start(helper, List.of(player), 5011L)))
				.then("second playing", () -> second.get().state() == RoundState.PLAYING, () -> {
					helper.assertValueEqual(contents(second.get()), rolled.get(), "the same seed fills the containers the same");
					second.get().finish(RoundOutcome.ABORTED);
				})
				.then("second closed", () -> second.get().state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Батарея тратится по времени»: the device drains 1/450 of the battery a second while on, ×0.75 with «Экономный»;
	 * at 5 % and below the effect is short (the image flickers); empty, it goes off and cannot go on; a battery, held for
	 * 1 s, puts the whole charge back.
	 */
	@GameTest(maxTicks = 400)
	public void nightVisionDrainsBattery(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_nv_a");
		Round round = start(helper, List.of(player), 5001L);
		AtomicInteger since = new AtomicInteger();
		AtomicReference<Double> charge = new AtomicReference<>(1.0);

		new Scenario(helper)
				.diagnostics(() -> round + " battery " + gear(round, player).battery() + " on " + gear(round, player).nightVision())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Gear gear = gear(round, player);
					assertClose(helper, gear.battery(), 1.0, "a full battery at the start");
					helper.assertTrue(!gear.nightVision(), "the device is off at the start");
					round.onGearKey(player, GearKeyPayload.Key.NIGHT_VISION);
					helper.assertTrue(gear.nightVision(), "the key switches it on");
					MobEffectInstance effect = player.getEffect(MobEffects.NIGHT_VISION);
					helper.assertTrue(effect != null && effect.isInfiniteDuration(), "night vision while the battery is fine: " + effect);
					GearState state = player.getAttached(PolnochAttachments.GEAR);
					helper.assertTrue(state != null && state.nightVision() && state.battery() == 100, "the client is told: " + state);
					since.set(round.playTicks());
					charge.set(gear.battery());
				})
				.then("on for 2 s", () -> round.playTicks() >= since.get() + 40, () -> {
					Gear gear = gear(round, player);
					int ticks = round.playTicks() - since.get();
					assertClose(helper, charge.get() - gear.battery(), ticks / 9000.0, "1/450 of the battery a second (" + ticks + " ticks)");
					command(helper, "polnoch trial habit gear_nv_a thrifty on");
					since.set(round.playTicks());
					charge.set(gear.battery());
				})
				.then("on for 2 s with «Экономный»", () -> round.playTicks() >= since.get() + 40, () -> {
					Gear gear = gear(round, player);
					int ticks = round.playTicks() - since.get();
					assertClose(helper, charge.get() - gear.battery(), ticks / 9000.0 * 0.75, "«Экономный» drains 25 % less (" + ticks + " ticks)");

					gear.setBattery(player, 0.04);
					helper.assertTrue(gear.low(), "4 % is low");
					MobEffectInstance effect = player.getEffect(MobEffects.NIGHT_VISION);
					helper.assertTrue(effect != null && !effect.isInfiniteDuration() && effect.getDuration() <= 160,
							"a low battery gives a short effect, so the image flickers: " + effect);
					helper.assertTrue(player.getAttached(PolnochAttachments.GEAR).flicker(), "the client is told to flicker");
					gear.setBattery(player, 0.0005);
				})
				.then("empty", () -> !gear(round, player).nightVision(), () -> {
					Gear gear = gear(round, player);
					assertClose(helper, gear.battery(), 0.0, "the battery is empty");
					helper.assertTrue(player.getEffect(MobEffects.NIGHT_VISION) == null, "no night vision without a battery");
					round.onGearKey(player, GearKeyPayload.Key.NIGHT_VISION);
					helper.assertTrue(!gear.nightVision(), "an empty device does not go on");

					// A battery, held for 1 s.
					ServerLevel level = round.level();
					player.getInventory().setItem(Kit.FIRST_CONSUMABLE, new ItemStack(PolnochItems.BATTERY));
					player.getInventory().setSelectedSlot(Kit.FIRST_CONSUMABLE);
					PolnochItems.BATTERY.use(level, player, InteractionHand.MAIN_HAND);
					helper.assertTrue(player.isUsingItem(), "a battery is put in by holding");
					helper.assertValueEqual(player.getUseItemRemainingTicks(), 20, "a battery takes 1 s");
					PolnochItems.BATTERY.finishUsingItem(player.getUseItem(), level, player);
					player.stopUsingItem();
					assertClose(helper, gear.battery(), 1.0, "a battery gives the whole charge back");
					helper.assertValueEqual(count(player, PolnochItems.BATTERY), 0, "the battery is used up");
					round.onGearKey(player, GearKeyPayload.Key.NIGHT_VISION);
					helper.assertTrue(gear.nightVision(), "with a battery it goes on again");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(player.getEffect(MobEffects.NIGHT_VISION) == null, "night vision stays in the round");
					helper.assertTrue(player.getAttached(PolnochAttachments.GEAR) == null, "no gear outside a round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * Consumables by holding: a bandage (3 s) heals one stage and is refused to an unhurt player; a syringe (1.5 s) heals
	 * them all; damage stops applying; an antidote ends clouding. Each makes its noise.
	 */
	@GameTest(maxTicks = 400)
	public void consumablesHealAndCure(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_med_a");
		Round round = start(helper, List.of(player), 5002L);
		round.onLoadout(player, new Loadout(Optional.of(SPARK), 0, List.of(), List.of(BANDAGE, SYRINGE, ANTIDOTE)));
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " stage " + participant(round, player).body().stage() + " using " + player.getUseItem())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					helper.assertValueEqual(items(Kit.consumables(player, 3)), List.of("polnoch:bandage", "polnoch:syringe", "polnoch:antidote"),
							"the chosen consumables in their slots");

					select(player, PolnochItems.BANDAGE);
					PolnochItems.BANDAGE.use(level, player, InteractionHand.MAIN_HAND);
					helper.assertTrue(!player.isUsingItem(), "an unhurt player does not need a bandage");

					player.hurtServer(level, player.damageSources().generic(), player.getMaxHealth() * 0.4F);
					helper.assertValueEqual(participant(round, player).body().stage(), HealthStage.WOUNDED, "wounded");
					PolnochItems.BANDAGE.use(level, player, InteractionHand.MAIN_HAND);
					helper.assertTrue(player.isUsingItem(), "a bandage is wound by holding");
					helper.assertValueEqual(player.getUseItemRemainingTicks(), 60, "a bandage takes 3 s");
					long mark = round.noiseCount();
					PolnochItems.BANDAGE.finishUsingItem(player.getUseItem(), level, player);
					player.stopUsingItem();
					helper.assertValueEqual(participant(round, player).body().stage(), HealthStage.INTACT, "a bandage heals one stage");
					helper.assertValueEqual(count(player, PolnochItems.BANDAGE), 0, "the bandage is used up");
					assertNoise(helper, round, mark, NoiseKind.GEAR, 2.0);
					since.set(round.playTicks());
				})
				.then("hit hard", () -> round.playTicks() >= since.get() + INVULNERABLE_TICKS, () -> {
					ServerLevel level = round.level();
					player.hurtServer(level, player.damageSources().generic(), player.getMaxHealth() * 0.7F);
					helper.assertValueEqual(participant(round, player).body().stage(), HealthStage.BADLY_WOUNDED, "badly wounded");
					select(player, PolnochItems.SYRINGE);
					PolnochItems.SYRINGE.use(level, player, InteractionHand.MAIN_HAND);
					helper.assertTrue(player.isUsingItem(), "the syringe is raised");
					helper.assertValueEqual(player.getUseItemRemainingTicks(), 30, "a syringe takes 1.5 s");
					since.set(round.playTicks());
				})
				.then("hit while applying", () -> round.playTicks() >= since.get() + INVULNERABLE_TICKS, () -> {
					ServerLevel level = round.level();
					player.hurtServer(level, player.damageSources().generic(), 1.0F);
					helper.assertTrue(!player.isUsingItem(), "damage stops applying");
					helper.assertValueEqual(count(player, PolnochItems.SYRINGE), 1, "the syringe is kept");
					PolnochItems.SYRINGE.use(level, player, InteractionHand.MAIN_HAND);
					PolnochItems.SYRINGE.finishUsingItem(player.getUseItem(), level, player);
					player.stopUsingItem();
					helper.assertValueEqual(participant(round, player).body().stage(), HealthStage.INTACT, "a syringe heals every stage");
					helper.assertTrue(player.getHealth() >= player.getMaxHealth() - EPS, "full health after the syringe");

					select(player, PolnochItems.ANTIDOTE);
					PolnochItems.ANTIDOTE.use(level, player, InteractionHand.MAIN_HAND);
					helper.assertTrue(!player.isUsingItem(), "an antidote is refused without clouding");
					command(helper, "polnoch gear cloud gear_med_a 12");
					Gear gear = gear(round, player);
					// Stage 9: no vanilla nausea — the client draws the clouding from the time left it is told.
					helper.assertTrue(gear.clouded() && !player.hasEffect(MobEffects.NAUSEA), "clouded by the command, without the game's nausea");
					helper.assertTrue(player.getAttached(PolnochAttachments.GEAR).clouded() > 0, "the client is told how long the clouding lasts");
					helper.assertValueEqual(gear.cloudedTicks(), 240, "12 s of clouding");
					PolnochItems.ANTIDOTE.use(level, player, InteractionHand.MAIN_HAND);
					helper.assertTrue(player.isUsingItem(), "an antidote is drunk by holding");
					PolnochItems.ANTIDOTE.finishUsingItem(player.getUseItem(), level, player);
					player.stopUsingItem();
					helper.assertTrue(!gear.clouded() && player.getAttached(PolnochAttachments.GEAR).clouded() == 0, "an antidote ends clouding, the client is told");
					helper.assertValueEqual(count(player, PolnochItems.ANTIDOTE), 0, "the antidote is used up");

					command(helper, "polnoch trial habit gear_med_a no_panic on");
					command(helper, "polnoch gear cloud gear_med_a 12");
					helper.assertValueEqual(gear.cloudedTicks(), 120, "«Без паники»: clouding is half as long");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(!player.hasEffect(MobEffects.NAUSEA), "clouding stays in the round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * «Модуль уходит в кулдаун»: «Искра» stuns an enemy in its cone (not one beyond its range), makes its noise, spends
	 * its charge and comes back after 45 s, counting down every tick; pressed on cooldown it does nothing. The stun lasts
	 * 4 s. Upgraded to the third level it has two charges.
	 */
	@GameTest(maxTicks = 600)
	public void moduleGoesOnCooldown(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_spark_a");
		Round round = start(helper, List.of(player), 5003L);
		AtomicReference<EnemyBrain> near = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();
		AtomicInteger cooldown = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " charges " + gear(round, player).charges() + " cooldown " + gear(round, player).cooldown())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Gear gear = gear(round, player);
					helper.assertValueEqual(gear.module(), Optional.of(SPARK), "the default loadout brings «Искра»");
					helper.assertValueEqual(gear.charges(), 1, "one charge ready");
					helper.assertValueEqual(gear.cooldown(), 0, "no cooldown at the start");

					place(player, at(round, 8, 15), EAST);
					near.set(spawn(round, 11, 15, WEST));
					EnemyBrain far = spawn(round, 14, 15, WEST);
					long mark = round.noiseCount();
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertTrue(near.get().stunned(), "an enemy 3 blocks ahead is stunned");
					helper.assertTrue(!far.stunned(), "an enemy 6 blocks ahead is beyond the cone of 5");
					far.mob().discard();
					assertNoise(helper, round, mark, NoiseKind.GEAR, 10.0);
					helper.assertValueEqual(gear.charges(), 0, "the charge is spent");
					helper.assertValueEqual(gear.cooldown(), 900, "it comes back in 45 s");
					helper.assertValueEqual(round.gear().modules().uses(), 1, "used once");
					GearState state = player.getAttached(PolnochAttachments.GEAR);
					helper.assertTrue(state.charges() == 0 && state.cooldownTotal() == 900 && state.cooldown() == 900, "the client is told: " + state);

					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertValueEqual(round.gear().modules().uses(), 1, "on cooldown it does nothing");
					since.set(round.playTicks());
					cooldown.set(gear.cooldown());
				})
				.then("cooling down", () -> round.playTicks() >= since.get() + 20, () -> {
					int ticks = round.playTicks() - since.get();
					helper.assertValueEqual(gear(round, player).cooldown(), cooldown.get() - ticks, "the cooldown counts down every tick");
				})
				.then("stun over", () -> !near.get().stunned(), () -> {
					int ticks = round.playTicks() - since.get();
					helper.assertTrue(ticks >= 76 && ticks <= 82, "the stun lasts 4 s, lasted " + ticks + " ticks");
					round.enemies().removeAll();

					command(helper, "polnoch gear module gear_spark_a polnoch:spark 3");
					Gear gear = gear(round, player);
					helper.assertValueEqual(gear.level(), 3, "upgraded to the third level");
					helper.assertValueEqual(gear.charges(), 2, "two charges at the third level");
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertValueEqual(round.gear().modules().uses(), 3, "two charges, then the cooldown");
					helper.assertValueEqual(gear.charges(), 0, "both charges spent");
					command(helper, "polnoch gear recharge gear_spark_a");
					helper.assertValueEqual(gear.charges(), 2, "the debug command brings every charge back");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Бодрость»: heals a wounded teammate a stage and speeds both up for 6 s; upgraded, it gets an unconscious teammate up
	 * from a distance and ends clouding.
	 */
	@GameTest(maxTicks = 500)
	public void vigorHealsAndRevives(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_vigor_a");
		ServerPlayer mate = TestPlayers.join(server, "gear_vigor_b");
		Round round = start(helper, List.of(player, mate), 5004L);
		round.onLoadout(player, new Loadout(Optional.of(VIGOR), 0, List.of(), List.of()));
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " mate " + participant(round, mate).role())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(mate);
					helper.assertValueEqual(gear(round, player).module(), Optional.of(VIGOR), "the chosen module");
					helper.assertTrue(Kit.consumables(player, 3).stream().allMatch(ItemStack::isEmpty), "no consumables were chosen");
					place(player, at(round, 8, 15), EAST);
					place(mate, at(round, 10, 15), WEST);
					mate.hurtServer(round.level(), mate.damageSources().generic(), mate.getMaxHealth() * 0.4F);
					helper.assertValueEqual(participant(round, mate).role(), PlayerRole.WOUNDED, "the teammate is wounded");

					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertValueEqual(participant(round, mate).role(), PlayerRole.INTACT, "«Бодрость» heals a stage");
					helper.assertValueEqual(gear(round, mate).boostTicks(), 120, "the teammate is sped up for 6 s");
					helper.assertValueEqual(gear(round, player).boostTicks(), 120, "so is the player");
					helper.assertValueEqual(gear(round, player).charges(), 0, "the charge is spent");

					command(helper, "polnoch gear module gear_vigor_a polnoch:vigor 2");
					place(mate, at(round, 15, 15), WEST);
					since.set(round.playTicks());
				})
				.then("teammate down", () -> round.playTicks() >= since.get() + INVULNERABLE_TICKS, () -> {
					mate.hurtServer(round.level(), mate.damageSources().generic(), 1000.0F);
					helper.assertValueEqual(participant(round, mate).role(), PlayerRole.DOWNED, "the teammate is down");
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertValueEqual(participant(round, mate).role(), PlayerRole.BADLY_WOUNDED, "upgraded, it gets them up 7 blocks away");

					command(helper, "polnoch gear module gear_vigor_a polnoch:vigor 3");
					command(helper, "polnoch gear cloud gear_vigor_a 10");
					helper.assertTrue(gear(round, player).clouded(), "clouded");
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertTrue(!gear(round, player).clouded(), "the third level ends clouding");
					since.set(round.playTicks());
				})
				.then("speed-up over", () -> round.playTicks() >= since.get() + 121, () -> {
					helper.assertValueEqual(gear(round, player).boostTicks(), 0, "the speed-up ends after 6 s");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, mate);
				})
				.start();
	}

	/**
	 * «Эхо»: marks enemies and containers with something in them within 30 blocks, through walls, for 8 s; upgraded, loud
	 * floors too, and the marks go to the whole team.
	 */
	@GameTest(maxTicks = 300)
	public void echoMarksThroughWalls(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_echo_a");
		ServerPlayer mate = TestPlayers.join(server, "gear_echo_b");
		Round round = start(helper, List.of(player, mate), 5005L);
		round.onLoadout(player, new Loadout(Optional.of(ECHO), 0, List.of(), List.of()));

		new Scenario(helper)
				.diagnostics(() -> round + " echo " + round.gear().modules().lastEcho())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(mate);
					place(player, at(round, 20, 15), WEST);
					place(mate, at(round, 3, 15), EAST);
					EnemyBrain enemy = spawn(round, 28, 7, SOUTH);
					Modules modules = round.gear().modules();

					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					EchoPayload echo = modules.lastEcho();
					helper.assertValueEqual(echo.ticks(), 160, "the marks last 8 s");
					helper.assertTrue(echo.marks().stream().anyMatch(mark -> mark.kind() == EchoPayload.ENEMY && mark.entity() == enemy.mob().getId()),
							"the enemy in the switchboard room is marked through the walls: " + echo.marks());
					long containers = round.gear().loot().containers().keySet().stream()
							.filter(pos -> Vec3.atCenterOf(pos).distanceTo(player.position()) <= 30.0).count();
					helper.assertValueEqual(echo.marks().stream().filter(mark -> mark.kind() == EchoPayload.THING && mark.entity() == -1).count(), containers,
							"every container within 30 blocks is marked");
					helper.assertTrue(echo.marks().stream().noneMatch(mark -> mark.kind() == EchoPayload.TRAP), "no traps at the base level");
					helper.assertValueEqual(modules.lastEchoShown(), 1, "only for the player at the base level");

					command(helper, "polnoch gear module gear_echo_a polnoch:echo 2");
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					BlockPos glass = round.toWorld(new BlockPos(PolygonZero.GLASS_X, 1, 15));
					helper.assertTrue(modules.lastEcho().marks().stream().anyMatch(mark -> mark.kind() == EchoPayload.TRAP && mark.pos().equals(glass)),
							"upgraded, the broken glass of the corridor is marked: " + modules.lastEcho().marks());

					command(helper, "polnoch gear module gear_echo_a polnoch:echo 3");
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertValueEqual(modules.lastEchoShown(), 2, "the third level marks for the whole team");
					round.enemies().removeAll();
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, mate);
				})
				.start();
	}

	/**
	 * Thrown modules and the snare: the canister of «Туман» lands with a noise and its cloud hides the player from an eye
	 * behind it, and an enemy in it loses everyone; upgraded, the throw is silent and the smoke slows enemies. The decoy of
	 * «Сверчок» chirps (14 blocks), upgraded with the player's voice. «Капкан» goes on the floor where the player looks,
	 * calm enemies step around it (unless upgraded to be unseen) and it holds the first enemy on it for 6 s.
	 */
	@GameTest(maxTicks = 900)
	public void fogCricketAndSnare(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_throw_a");
		Round round = start(helper, List.of(player), 5006L);
		round.onLoadout(player, new Loadout(Optional.of(Polnoch.id("fog")), 0, List.of(), List.of()));
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();
		AtomicReference<BlockPos> snare = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " clouds " + round.gear().modules().clouds().size() + " decoys " + round.gear().modules().decoys() + " snares "
						+ round.gear().modules().snares() + " enemy " + (enemy.get() == null ? "-" : enemy.get().state() + "/" + enemy.get().activity()))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Vec3 spot = at(round, 4, 15);
					player.snapTo(spot.x, spot.y, spot.z, EAST, 15.0F);
					mark.set((int) round.noiseCount());
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					helper.assertValueEqual(round.gear().modules().uses(), 1, "the canister is thrown");
				})
				.then("smoke", () -> !round.gear().modules().clouds().isEmpty(), () -> {
					Modules.Cloud cloud = round.gear().modules().clouds().getFirst();
					assertClose(helper, cloud.radius(), 5.0, "a cloud of 5 blocks");
					assertNoise(helper, round, mark.get(), NoiseKind.THROWN, 10.0);
					Vec3 behind = cloud.center().add(cloud.radius() + 2.0, 0.6, 0.0);
					helper.assertTrue(!round.senses().sight(behind, player).orElseThrow().lineOfSight(), "nobody sees the player through the smoke");
					helper.assertTrue(!round.gear().modules().blocksSight(behind.add(8.0, 0.0, 0.0), behind.add(10.0, 0.0, 0.0)),
							"the smoke hides nothing away from it");
					BlockPos floor = BlockPos.containing(cloud.center().x, player.getY() + 0.1, cloud.center().z);
					enemy.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), Vec3.atBottomCenterOf(floor), WEST).orElseThrow());
					since.set(round.playTicks());
				})
				.then("in the smoke a while", () -> round.playTicks() >= since.get() + 30, () -> {
					helper.assertValueEqual(enemy.get().awareness(player.getUUID()), 0.0, "an enemy in the smoke sees nobody");
					helper.assertTrue(enemy.get().state() != EnemyState.CHASE, "and chases nobody");
					helper.assertTrue(!enemy.get().slowed(), "the base cloud does not slow");
					round.enemies().removeAll();

					command(helper, "polnoch gear module gear_throw_a polnoch:fog 3");
					Vec3 spot = at(round, 4, 15);
					player.snapTo(spot.x, spot.y, spot.z, EAST, 15.0F);
					mark.set((int) round.noiseCount());
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
				})
				.then("silent smoke", () -> round.gear().modules().clouds().size() == 2, () -> {
					helper.assertTrue(round.noisesSince(mark.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.THROWN),
							"the third level throws silently: " + round.noisesSince(mark.get()));
					Modules.Cloud cloud = round.gear().modules().clouds().get(1);
					assertClose(helper, cloud.radius(), 7.0, "upgraded, a cloud of 7 blocks");
					BlockPos floor = BlockPos.containing(cloud.center().x, player.getY() + 0.1, cloud.center().z);
					enemy.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), Vec3.atBottomCenterOf(floor), WEST).orElseThrow());
				})
				.then("slowed", () -> enemy.get().slowed(), () -> {
					round.enemies().removeAll();
					command(helper, "polnoch gear module gear_throw_a polnoch:cricket 0");
					Vec3 spot = at(round, 4, 15);
					player.snapTo(spot.x, spot.y, spot.z, EAST, -10.0F);
					mark.set((int) round.noiseCount());
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
				})
				.then("the decoy chirps", () -> round.noisesSince(mark.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.DECOY), () -> {
					assertNoise(helper, round, mark.get(), NoiseKind.DECOY, 14.0);
					helper.assertValueEqual(round.gear().modules().decoys(), 1, "one decoy");
					command(helper, "polnoch gear module gear_throw_a polnoch:cricket 3");
					mark.set((int) round.noiseCount());
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
				})
				.then("the decoy speaks", () -> round.noisesSince(mark.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.VOICE), () -> {
					assertNoise(helper, round, mark.get(), NoiseKind.VOICE, 14.0);

					command(helper, "polnoch gear module gear_throw_a polnoch:snare 0");
					Vec3 spot = at(round, 8, 15);
					player.snapTo(spot.x, spot.y, spot.z, EAST, 60.0F);
					mark.set((int) round.noiseCount());
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					List<Modules.Snare> snares = round.gear().modules().snares();
					helper.assertValueEqual(snares.size(), 1, "a snare is set");
					snare.set(snares.getFirst().pos());
					helper.assertTrue(round.level().getBlockState(snare.get()).is(PolnochBlocks.SNARE), "the snare lies on the floor at " + snare.get());
					helper.assertTrue(player.position().distanceTo(Vec3.atBottomCenterOf(snare.get())) <= 3.5, "where the player looks, within reach");
					helper.assertTrue(round.gear().modules().avoided(snare.get()), "calm enemies step around a snare they see");
					assertNoise(helper, round, mark.get(), NoiseKind.GEAR, 3.0);
					enemy.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), Vec3.atBottomCenterOf(snare.get()), WEST).orElseThrow());
					// Out of the held enemy's reach: it still swings at whoever stands next to it.
					place(player, at(round, 2, 15), EAST);
					since.set(round.playTicks());
				})
				.then("caught", () -> enemy.get().immobilized(), () -> {
					helper.assertTrue(round.level().getBlockState(snare.get()).isAir(), "the snare is sprung");
					helper.assertTrue(round.gear().modules().snares().isEmpty(), "and gone");
					since.set(round.playTicks());
				})
				.then("free", () -> !enemy.get().immobilized(), () -> {
					int ticks = round.playTicks() - since.get();
					helper.assertTrue(ticks >= 116 && ticks <= 122, "a snare holds for 6 s, held " + ticks + " ticks");
					round.enemies().removeAll();

					command(helper, "polnoch gear module gear_throw_a polnoch:snare 2");
					Vec3 spot = at(round, 3, 15);
					player.snapTo(spot.x, spot.y, spot.z, EAST, 60.0F);
					round.onGearKey(player, GearKeyPayload.Key.MODULE);
					List<Modules.Snare> snares = round.gear().modules().snares();
					helper.assertValueEqual(snares.size(), 1, "another snare is set");
					helper.assertTrue(snares.getFirst().hidden() && !round.gear().modules().avoided(snares.getFirst().pos()),
							"upgraded, enemies do not see it");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(round.gear().modules().clouds().isEmpty() && round.gear().modules().decoys() == 0, "the gadgets went with the round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * The lock pick on the locked side door: a click on the door starts the game; a press outside the zone is a mistake
	 * with a noise; three pins open the lock and the pick is kept; three mistakes break it. «Ловкач» widens the zones.
	 */
	@GameTest(maxTicks = 300)
	public void lockpickOpensSideDoor(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_pick_a");
		Round round = start(helper, List.of(player), 5007L);
		round.onLoadout(player, new Loadout(Optional.of(SPARK), 0, List.of(), List.of(LOCKPICK, BANDAGE)));
		InteractionManager interactions = interactions(helper);

		new Scenario(helper)
				.diagnostics(() -> round + " lock pick " + gear(round, player).lockpicking().active())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					BlockPos door = round.object("door_side").orElseThrow().pos();
					helper.assertValueEqual(Doors.lock(level, door).orElseThrow(), DoorLock.BOLTED, "the side door is bolted");
					Participant participant = participant(round, player);
					Lockpicking game = participant.gear().lockpicking();

					// From the loading bay there is no lock to pick: the door is no way round the card reader.
					place(player, at(round, 12, 22), WEST);
					helper.assertTrue(!Doors.inFront(level, door, player.position()), "the bay is behind the door");
					helper.assertTrue(!RoundGear.pickable(player, door), "nothing to pick from the bay");
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, new InteractionTarget.OfBlock(door)).orElseThrow().hint()),
							"hud.polnoch.hint.door.bolted", "the hint says the lock is on the other side");
					interactions.use(player, new InteractionTarget.OfBlock(door));
					interactions.release(player);
					helper.assertTrue(!game.active(), "a click from the bay starts nothing");
					helper.assertValueEqual(Doors.lock(level, door).orElseThrow(), DoorLock.BOLTED, "and the door stays bolted");

					// From the control room it is a short cut back.
					place(player, at(round, 10, 22), EAST);
					helper.assertTrue(Doors.inFront(level, door, player.position()), "the control room is in front of the door");
					helper.assertTrue(RoundGear.pickable(player, door), "the lock hangs on this side");
					interactions.use(player, new InteractionTarget.OfBlock(door));
					interactions.release(player);
					helper.assertTrue(game.active(), "a click on the bolted door starts the lock pick");
					helper.assertValueEqual(game.pins(), 3, "three pins");
					assertClose(helper, game.width(), 0.2, "zones of 0.2");
					long mark = round.noiseCount();
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, wrong(game), false), Lockpicking.Result.MISS, "a press outside the zone");
					assertNoise(helper, round, mark, NoiseKind.GEAR, 4.0);
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, game.center(), false), Lockpicking.Result.PIN, "the first pin");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, game.center(), false), Lockpicking.Result.PIN, "the second pin");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, game.center(), false), Lockpicking.Result.OPEN, "the third opens");
					helper.assertValueEqual(Doors.lock(level, door).orElseThrow(), DoorLock.NONE, "the lock is open");
					helper.assertValueEqual(count(player, PolnochItems.LOCKPICK), 1, "the pick is kept");

					Doors.setLock(level, door, DoorLock.BOLTED);
					interactions.use(player, new InteractionTarget.OfBlock(door));
					interactions.release(player);
					helper.assertTrue(game.active(), "again");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, wrong(game), false), Lockpicking.Result.MISS, "one mistake");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, wrong(game), false), Lockpicking.Result.MISS, "two");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, wrong(game), false), Lockpicking.Result.BROKEN,
							"three mistakes break the pick");
					helper.assertValueEqual(count(player, PolnochItems.LOCKPICK), 0, "the pick is gone");
					helper.assertValueEqual(Doors.lock(level, door).orElseThrow(), DoorLock.BOLTED, "the door stays bolted");
					helper.assertTrue(interactions.find(player, new InteractionTarget.OfBlock(door)).map(found -> String.valueOf(found.key()).startsWith("lockpick"))
							.orElse(false) == false, "without a pick the door cannot be picked");

					command(helper, "polnoch trial habit gear_pick_a nimble_fingers on");
					round.gear().give(player, new ItemStack(PolnochItems.LOCKPICK));
					interactions.use(player, new InteractionTarget.OfBlock(door));
					interactions.release(player);
					assertClose(helper, game.width(), 0.3, "«Ловкач»: zones of 0.3");
					round.gear().lockpickPress(player, participant, 0.0F, true);
					helper.assertTrue(!game.active(), "given up");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The round inventory: the hand empty and selected, consumables in their slots, key items in theirs; a consumable
	 * that does not fit is not given, one put in a wrong slot falls to the floor, and the floor's consumables are picked up
	 * as soon as there is room — «Запасливый» adds a slot.
	 */
	@GameTest(maxTicks = 300)
	public void roundInventoryKeepsSlots(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_kit_a");
		Round round = start(helper, List.of(player), 5008L);
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " inventory " + items(inventory(player)) + " floor " + floor(round, player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					helper.assertValueEqual(player.getInventory().getSelectedSlot(), Kit.HAND, "the empty hand is selected");
					helper.assertTrue(player.getMainHandItem().isEmpty(), "the hand is empty");
					helper.assertValueEqual(gear(round, player).slots(), 3, "three consumable slots");
					helper.assertValueEqual(items(Kit.consumables(player, 3)), List.of("polnoch:bottle", "polnoch:brick", "polnoch:bandage"),
							"the default loadout in slots 2–4");
					helper.assertValueEqual(player.getAttached(PolnochAttachments.GEAR).slots(), 3, "the client is told the slots");

					ItemStack rest = round.gear().give(player, new ItemStack(PolnochItems.SYRINGE));
					helper.assertValueEqual(rest.getCount(), 1, "a fourth consumable does not fit");
					rest = round.gear().give(player, new ItemStack(PolnochItems.BOTTLE));
					helper.assertTrue(rest.isEmpty(), "a second bottle shares the bottle's slot");
					helper.assertValueEqual(player.getInventory().getItem(Kit.FIRST_CONSUMABLE).getCount(), 2, "two bottles in one slot");
					round.gear().give(player, new ItemStack(PolnochItems.FUSE));
					helper.assertTrue(player.getInventory().getItem(Kit.FIRST_KEY).is(PolnochItems.FUSE), "a key item goes to the key slots");

					player.getInventory().setItem(20, new ItemStack(PolnochItems.SYRINGE));
					player.getInventory().setItem(Kit.HAND, new ItemStack(PolnochItems.BATTERY));
					since.set(round.playTicks());
				})
				// What fell to the floor is waited for: in the first ticks after the map is placed the level may not show a new
				// item at once.
				.then("put in order", () -> round.playTicks() >= since.get() + 2 && floor(round, player).size() >= 2, () -> {
					helper.assertTrue(player.getMainHandItem().isEmpty(), "nothing stays in the hand");
					helper.assertValueEqual(count(player, PolnochItems.SYRINGE) + count(player, PolnochItems.BATTERY), 0, "no room for them");
					helper.assertValueEqual(floor(round, player).size(), 2, "they fall to the floor");
					command(helper, "polnoch trial habit gear_kit_a hoarder on");
				})
				.then("picked up", () -> count(player, PolnochItems.SYRINGE) + count(player, PolnochItems.BATTERY) == 1, () -> {
					helper.assertValueEqual(gear(round, player).slots(), 4, "«Запасливый»: four slots");
					helper.assertTrue(!player.getInventory().getItem(Kit.FIRST_CONSUMABLE + 3).isEmpty(), "picked up into the fourth slot");
					helper.assertValueEqual(floor(round, player).size(), 1, "the other one waits on the floor");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Searching containers: holding the use button on a supply box for 2 s opens it with a rummaging noise (5) and gives
	 * what it holds, as far as the slots allow — the rest stays inside. «Собиратель» searches in 0.6 of the time with half
	 * the noise.
	 */
	@GameTest(maxTicks = 400)
	public void searchingContainers(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_loot_a");
		Round round = start(helper, List.of(player), 5009L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<BlockPos> box = new AtomicReference<>();
		AtomicReference<List<ItemStack>> inside = new AtomicReference<>();
		AtomicReference<Map<String, Integer>> before = new AtomicReference<>();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " holding " + interactions.holding(player))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					box.set(round.toWorld(new BlockPos(13, 1, 6)));
					inside.set(round.gear().loot().contents(box.get()));
					before.set(counts(player));
					Vec3 spot = at(round, 14, 6);
					player.snapTo(spot.x, spot.y, spot.z, WEST, 30.0F);
					mark.set((int) round.noiseCount());
					holding.set(new InteractionTarget.OfBlock(box.get()));
					since.set(round.playTicks());
				})
				.then("searched", () -> round.gear().loot().containers().get(box.get()).searched(), () -> {
					holding.set(null);
					interactions.release(player);
					int ticks = round.playTicks() - since.get();
					helper.assertTrue(ticks >= 36 && ticks <= 46, "a supply box takes 2 s, took " + ticks + " ticks");
					helper.assertTrue(round.level().getBlockState(box.get()).getValue(LootContainerBlock.OPEN), "the box stands open");
					assertNoise(helper, round, mark.get(), NoiseKind.SEARCH, 5.0);
					Map<String, Integer> gained = counts(player);
					before.get().forEach((item, count) -> gained.merge(item, -count, Integer::sum));
					gained.values().removeIf(count -> count == 0);
					Map<String, Integer> left = new HashMap<>();
					round.gear().loot().containers().get(box.get()).items().forEach(stack -> left.merge(id(stack), stack.getCount(), Integer::sum));
					gained.forEach((item, count) -> left.merge(item, count, Integer::sum));
					Map<String, Integer> rolled = new HashMap<>();
					inside.get().forEach(stack -> rolled.merge(id(stack), stack.getCount(), Integer::sum));
					helper.assertValueEqual(left, rolled, "what was inside is now with the player or still in the box");

					command(helper, "polnoch trial habit gear_loot_a scavenger on");
					box.set(round.toWorld(new BlockPos(20, 1, 5)));
					Vec3 spot = at(round, 19, 5);
					player.snapTo(spot.x, spot.y, spot.z, EAST, 30.0F);
					mark.set((int) round.noiseCount());
					holding.set(new InteractionTarget.OfBlock(box.get()));
					since.set(round.playTicks());
				})
				.then("searched quickly", () -> round.gear().loot().containers().get(box.get()).searched(), () -> {
					holding.set(null);
					interactions.release(player);
					int ticks = round.playTicks() - since.get();
					helper.assertTrue(ticks >= 20 && ticks <= 30, "«Собиратель»: 0.6 of 2 s, took " + ticks + " ticks");
					assertNoise(helper, round, mark.get(), NoiseKind.SEARCH, 2.5);
					helper.assertTrue(round.noisesSince(mark.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.SEARCH && noise.radius() > 2.5 + EPS),
							"and half the noise");
					helper.assertValueEqual(round.gear().loot().searched(), 2, "two containers searched");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The loadout: chosen before the round starts playing, it is checked and brought in — the module at its level, the
	 * habits, the consumables in their slots; after the start it can no longer change. The loadout screen offers every
	 * module, habit and consumable (all unlocked while there is no progression).
	 */
	@GameTest(maxTicks = 600)
	public void loadoutIsBroughtIn(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_load_a");
		Round round = start(helper, List.of(player), 5010L);
		round.onLoadout(player, new Loadout(Optional.of(ECHO), 7, List.of(Habit.HOARDER, Habit.THRIFTY, Habit.SCAVENGER, Habit.LIGHT_STEP),
				List.of(SYRINGE, BATTERY, ANTIDOTE, LOCKPICK, SHOCKER)));
		Loadout chosen = participant(round, player).loadout();
		helper.assertValueEqual(chosen.level(), 3, "the level is at most 3");
		helper.assertValueEqual(chosen.habits(), List.of(Habit.HOARDER, Habit.THRIFTY, Habit.SCAVENGER), "three habits");
		helper.assertValueEqual(chosen.consumables(), List.of(SYRINGE, BATTERY, ANTIDOTE, LOCKPICK), "four consumables with «Запасливый»");

		new Scenario(helper)
				.diagnostics(() -> round.toString())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					Participant participant = participant(round, player);
					Gear gear = participant.gear();
					helper.assertValueEqual(gear.module(), Optional.of(ECHO), "the chosen module");
					helper.assertValueEqual(gear.level(), 3, "at its level");
					helper.assertValueEqual(participant.body().habits(), Set.of(Habit.HOARDER, Habit.THRIFTY, Habit.SCAVENGER), "the chosen habits");
					helper.assertValueEqual(gear.slots(), 4, "four slots");
					helper.assertValueEqual(items(Kit.consumables(player, 4)), List.of("polnoch:syringe", "polnoch:battery", "polnoch:antidote", "polnoch:lockpick"),
							"the chosen consumables");
					helper.assertTrue(player.getMainHandItem().isEmpty(), "empty hands");

					round.onLoadout(player, Loadout.DEFAULT);
					helper.assertValueEqual(participant.loadout(), chosen, "too late to change it");

					LoadoutScreenPayload screen = round.gear().loadoutScreen(participant);
					helper.assertValueEqual(screen.modules().size(), 6, "every module is offered");
					helper.assertTrue(screen.modules().stream().allMatch(option -> option.cooldowns().size() == 4), "with its four levels");
					helper.assertValueEqual(screen.habits().stream().map(LoadoutScreenPayload.HabitOption::id).toList(), Habit.BIBLE,
							"every habit, in the Bible's order");
					helper.assertValueEqual(screen.habits().stream().filter(option -> option.extraSlots() == 1).map(LoadoutScreenPayload.HabitOption::id).toList(),
							List.of(Habit.HOARDER), "«Запасливый» adds a slot");
					helper.assertValueEqual(screen.consumables().size(), 8, "every consumable to bring is offered");
					helper.assertTrue(!screen.consumables().contains(CRACKED_BRICK), "a cracked brick is found, not brought");
					helper.assertValueEqual(new Loadout(Optional.of(SPARK), 0, List.of(), List.of(CRACKED_BRICK, BANDAGE)).sanitized(balance(helper)).consumables(),
							List.of(BANDAGE), "nor does a loadout keep it");
					helper.assertValueEqual(screen.baseSlots(), 3, "three slots without habits");
					helper.assertValueEqual(screen.maxHabits(), 3, "three habits at most");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(count(player, PolnochItems.SYRINGE), 0, "the round's things stay in the round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * The shocker stuns an enemy within reach for 5 s (single use, a noise of 10); the gas of the radio room clouds whoever
	 * enters it for 12 s.
	 */
	@GameTest(maxTicks = 300)
	public void shockerAndGas(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_shock_a");
		Round round = start(helper, List.of(player), 5012L);
		round.onLoadout(player, new Loadout(Optional.of(SPARK), 0, List.of(), List.of(SHOCKER, ANTIDOTE)));
		InteractionManager interactions = interactions(helper);

		new Scenario(helper)
				.diagnostics(() -> round + " clouded " + gear(round, player).cloudedTicks())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 8, 15), EAST);
					EnemyBrain enemy = spawn(round, 10, 15, WEST);
					long mark = round.noiseCount();
					helper.assertValueEqual(interactions.use(player, new InteractionTarget.OfEntity(enemy.mob().getId())), UseResult.CONSUME,
							"the shocker reaches an enemy 2 blocks away");
					interactions.release(player);
					helper.assertTrue(enemy.stunned(), "the enemy is stunned");
					helper.assertValueEqual(count(player, PolnochItems.SHOCKER), 0, "the shocker is single-use");
					assertNoise(helper, round, mark, NoiseKind.GEAR, 10.0);
					round.enemies().removeAll();

					AABB radio = round.zoneBox("radio");
					TestPlayers.teleport(player, round.level(), new Vec3(radio.getCenter().x, radio.minY, radio.getCenter().z));
				})
				.then("clouded by the gas", () -> gear(round, player).clouded(), () -> {
					Gear gear = gear(round, player);
					helper.assertTrue(gear.cloudedTicks() > 230 && gear.cloudedTicks() <= 240, "12 s of clouding: " + gear.cloudedTicks());
					helper.assertTrue(!player.hasEffect(MobEffects.NAUSEA), "stage 9: the screen swims on the client, not by the game's nausea");
					helper.assertValueEqual(player.getAttached(PolnochAttachments.GEAR).clouded() > 0, true, "the client is told");
					ServerLevel level = round.level();
					select(player, PolnochItems.ANTIDOTE);
					PolnochItems.ANTIDOTE.use(level, player, InteractionHand.MAIN_HAND);
					PolnochItems.ANTIDOTE.finishUsingItem(player.getUseItem(), level, player);
					player.stopUsingItem();
					helper.assertTrue(!gear.clouded(), "the antidote helps against the gas");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The brick (the first playtest of v0.1.0): thrown at an enemy it stuns it for 3 s and cracks — «надколотый кирпич»
	 * falls at the enemy's feet; picked up and thrown again it stuns once more and crumbles to nothing.
	 */
	@GameTest(maxTicks = 600)
	public void brickStunsAndCracks(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_brick_a");
		Round round = start(helper, List.of(player), 5013L);
		AtomicReference<EnemyBrain> enemy = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " inventory " + items(inventory(player)) + " cracked " + lying(round, player, PolnochItems.CRACKED_BRICK)
						+ " whole " + lying(round, player, PolnochItems.BRICK))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					place(player, at(round, 6, 15), EAST);
					// Its back to the thrower, four blocks down the corridor.
					enemy.set(spawn(round, 10, 15, EAST));
					select(player, PolnochItems.BRICK);
					PolnochItems.BRICK.use(round.level(), player, InteractionHand.MAIN_HAND);
					helper.assertValueEqual(count(player, PolnochItems.BRICK), 0, "the brick has left the pocket");
					since.set(round.playTicks());
				})
				.then("stunned", () -> enemy.get().stunned(), () -> {
					helper.assertTrue(round.playTicks() - since.get() <= 12, "the brick flies four blocks in a moment: " + (round.playTicks() - since.get()));
					List<ItemEntity> cracked = lying(round, player, PolnochItems.CRACKED_BRICK);
					helper.assertValueEqual(cracked.size(), 1, "a cracked brick lies where it hit");
					helper.assertValueEqual(cracked.getFirst().getItem().getCount(), 1, "one of them");
					helper.assertTrue(cracked.getFirst().position().distanceTo(enemy.get().mob().position()) < 2.5,
							"at the enemy's feet: " + cracked.getFirst().position() + " / " + enemy.get().mob().position());
					helper.assertTrue(lying(round, player, PolnochItems.BRICK).isEmpty(), "the whole brick is no more");
					since.set(round.playTicks());
				})
				.then("comes to", () -> !enemy.get().stunned(), () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= 56 && took <= 62, "stunned for 3 s, took " + took);
					round.enemies().removeAll();
					// The player walks up to what is left of the brick: there is room for it where the brick was.
					ItemEntity cracked = lying(round, player, PolnochItems.CRACKED_BRICK).getFirst();
					place(player, new Vec3(cracked.getX(), player.getY(), cracked.getZ()), EAST);
				})
				.then("picked up", () -> count(player, PolnochItems.CRACKED_BRICK) == 1, () -> {
					helper.assertTrue(lying(round, player, PolnochItems.CRACKED_BRICK).isEmpty(), "nothing is left on the floor");
					place(player, at(round, 6, 15), EAST);
					enemy.set(spawn(round, 10, 15, EAST));
					select(player, PolnochItems.CRACKED_BRICK);
					PolnochItems.CRACKED_BRICK.use(round.level(), player, InteractionHand.MAIN_HAND);
					helper.assertValueEqual(count(player, PolnochItems.CRACKED_BRICK), 0, "thrown again");
				})
				.then("stunned again", () -> enemy.get().stunned(), () -> {
					helper.assertTrue(lying(round, player, PolnochItems.CRACKED_BRICK).isEmpty() && lying(round, player, PolnochItems.BRICK).isEmpty(),
							"the cracked brick crumbles: nothing is left of it");
					helper.assertValueEqual(count(player, PolnochItems.CRACKED_BRICK) + count(player, PolnochItems.BRICK), 0, "nor in the pocket");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * The drop key (the first playtest of v0.1.0): one of the consumable in the hand is thrown a couple of blocks ahead
	 * and lies there. The one who threw it does not pick it up again for 3 s, even standing on it; a teammate with room
	 * in the pockets picks it up at once — that is how a bandage is handed over. With empty hands nothing is dropped.
	 */
	@GameTest(maxTicks = 600)
	public void consumablesAreDropped(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_drop_a");
		ServerPlayer mate = TestPlayers.join(server, "gear_drop_b");
		Round round = start(helper, List.of(player, mate), 5014L);
		round.onLoadout(player, new Loadout(Optional.of(SPARK), 0, List.of(), List.of(BANDAGE, SYRINGE)));
		round.onLoadout(mate, new Loadout(Optional.of(SPARK), 0, List.of(), List.of(BANDAGE)));
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " thrower " + items(inventory(player)) + " mate " + items(inventory(mate)) + " floor " + floor(round, player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					TestPlayers.acceptTeleport(mate);
					place(mate, at(round, 3, 27), SOUTH);
					place(player, at(round, 8, 15), EAST);
					helper.assertValueEqual(player.getInventory().getSelectedSlot(), Kit.HAND, "empty hands");
					round.gear().tossSelected(player);
					helper.assertTrue(floor(round, player).isEmpty(), "empty hands drop nothing");
					helper.assertValueEqual(count(player, PolnochItems.BANDAGE) + count(player, PolnochItems.SYRINGE), 2, "everything is still in the pockets");

					select(player, PolnochItems.BANDAGE);
					round.onGearKey(player, GearKeyPayload.Key.DROP);
					helper.assertValueEqual(count(player, PolnochItems.BANDAGE), 0, "the bandage has left the pocket");
					since.set(round.playTicks());
				})
				// Waited for: in the first ticks after the map is placed the level may not show a new item at once.
				.then("it flies ahead", () -> !floor(round, player).isEmpty(), () -> {
					List<ItemEntity> dropped = floor(round, player);
					helper.assertValueEqual(dropped.size(), 1, "one thing flies ahead");
					helper.assertTrue(dropped.getFirst().getItem().is(PolnochItems.BANDAGE) && dropped.getFirst().getItem().getCount() == 1, "one bandage");
				})
				.then("it lies ahead", () -> round.playTicks() >= since.get() + 25, () -> {
					ItemEntity bandage = lying(round, player, PolnochItems.BANDAGE).getFirst();
					helper.assertTrue(bandage.getX() > player.getX() + 1.0 && Math.abs(bandage.getZ() - player.getZ()) < 0.5,
							"a couple of blocks ahead: " + bandage.position() + " from " + player.position());
					helper.assertValueEqual(count(player, PolnochItems.BANDAGE), 0, "out of reach it stays there");
					// The thrower steps onto it.
					place(player, new Vec3(bandage.getX(), player.getY(), bandage.getZ()), EAST);
				})
				.then("not picked up at once", () -> round.playTicks() >= since.get() + 45, () -> {
					helper.assertValueEqual(count(player, PolnochItems.BANDAGE), 0, "the thrower does not take it back at once");
					helper.assertValueEqual(lying(round, player, PolnochItems.BANDAGE).size(), 1, "it lies under their feet");
				})
				.then("picked up again", () -> count(player, PolnochItems.BANDAGE) == 1, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took >= RoundGear.TOSS_REPICK_AGE - 3 && took <= RoundGear.TOSS_REPICK_AGE + 6, "after 3 s it is theirs again: " + took);
					helper.assertTrue(lying(round, player, PolnochItems.BANDAGE).isEmpty(), "nothing is left on the floor");

					place(player, at(round, 8, 15), EAST);
					select(player, PolnochItems.SYRINGE);
					round.gear().tossSelected(player);
					helper.assertValueEqual(count(player, PolnochItems.SYRINGE), 0, "the syringe is thrown to a teammate");
					since.set(round.playTicks());
				})
				.then("the teammate comes", () -> round.playTicks() >= since.get() + 25, () -> {
					ItemEntity syringe = lying(round, player, PolnochItems.SYRINGE).getFirst();
					place(mate, new Vec3(syringe.getX(), mate.getY(), syringe.getZ()), WEST);
				})
				.then("the teammate has it", () -> count(mate, PolnochItems.SYRINGE) == 1, () -> {
					int took = round.playTicks() - since.get();
					helper.assertTrue(took < RoundGear.TOSS_REPICK_AGE - 10, "a teammate takes it at once: " + took);
					helper.assertValueEqual(count(player, PolnochItems.SYRINGE), 0, "it is the teammate's now");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, player);
					TestPlayers.leave(server, mate);
				})
				.start();
	}

	/**
	 * «Железный ящик» (the first playtest of v0.1.0: lock picks are for short cuts back and for some boxes of supplies):
	 * padlocked, it cannot be searched — a click only rattles it; a lock pick opens the padlock with its little game and
	 * is kept; then the box is searched like any other. What does not fit the pockets stays inside, and the hint names
	 * it, item by item.
	 */
	@GameTest(maxTicks = 400)
	public void strongboxNeedsLockpick(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "gear_box_a");
		Round round = start(helper, List.of(player), 5015L);
		// Full pockets of things no strongbox holds: whatever is inside stays inside.
		round.onLoadout(player, new Loadout(Optional.of(SPARK), 0, List.of(), List.of(BOTTLE, BRICK)));
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<BlockPos> box = new AtomicReference<>();
		AtomicReference<List<String>> inside = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " inventory " + items(inventory(player)) + " holding " + interactions.holding(player))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					ServerLevel level = round.level();
					BlockPos pos = round.toWorld(new BlockPos(PolygonZero.STRONGBOX_X, 1, PolygonZero.STRONGBOX_Z));
					box.set(pos);
					InteractionTarget target = new InteractionTarget.OfBlock(pos);
					helper.assertTrue(level.getBlockState(pos).is(PolnochBlocks.STRONGBOX), "the strongbox of the loading bay");
					helper.assertTrue(StrongboxBlock.locked(level, pos), "with its padlock on");
					helper.assertValueEqual(round.gear().loot().containers().get(pos).kind(), ContainerKind.STRONGBOX, "a container of its own kind");
					inside.set(describe(round.gear().loot().contents(pos)));
					helper.assertTrue(!inside.get().isEmpty(), "a strongbox is worth its lock: " + inside.get());

					Vec3 spot = at(round, PolygonZero.STRONGBOX_X, PolygonZero.STRONGBOX_Z + 1);
					player.snapTo(spot.x, spot.y, spot.z, 180.0F, 30.0F);
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.loot.locked",
							"without a lock pick: locked");
					interactions.use(player, target);
					interactions.release(player);
					helper.assertTrue(StrongboxBlock.locked(level, pos), "a click without a lock pick opens nothing");
					helper.assertTrue(!round.gear().loot().containers().get(pos).searched(), "and searches nothing");

					helper.assertTrue(round.gear().give(player, new ItemStack(PolnochItems.LOCKPICK)).isEmpty(), "a lock pick into the third slot");
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.loot.pick",
							"with a lock pick: pick the padlock");
					Participant participant = participant(round, player);
					Lockpicking game = participant.gear().lockpicking();
					interactions.use(player, target);
					interactions.release(player);
					helper.assertTrue(game.active(), "a click starts the lock pick");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, game.center(), false), Lockpicking.Result.PIN, "the first pin");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, game.center(), false), Lockpicking.Result.PIN, "the second pin");
					helper.assertValueEqual(round.gear().lockpickPress(player, participant, game.center(), false), Lockpicking.Result.OPEN, "the third opens");
					helper.assertTrue(!StrongboxBlock.locked(level, pos), "the padlock is off");
					helper.assertTrue(!level.getBlockState(pos).getValue(LootContainerBlock.OPEN), "the lid is still down");
					helper.assertValueEqual(count(player, PolnochItems.LOCKPICK), 1, "the lock pick is kept");
					helper.assertValueEqual(SliceGameTests.key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.loot.search",
							"now it is searched like any box");
					holding.set(target);
				})
				.then("searched", () -> round.gear().loot().containers().get(box.get()).searched(), () -> {
					holding.set(null);
					interactions.release(player);
					InteractionTarget target = new InteractionTarget.OfBlock(box.get());
					Loot.Container container = round.gear().loot().containers().get(box.get());
					helper.assertTrue(round.level().getBlockState(box.get()).getValue(LootContainerBlock.OPEN), "the lid is up");
					helper.assertValueEqual(describe(container.items()), inside.get(), "nothing fits the full pockets: everything stays inside");

					// The hint names what is left, item by item.
					Component hint = interactions.find(player, target).orElseThrow().hint();
					helper.assertValueEqual(SliceGameTests.key(hint), "hud.polnoch.hint.loot.take", "the hint offers what is left");
					Object[] arguments = ((TranslatableContents) hint.getContents()).getArgs();
					helper.assertValueEqual(arguments.length, 2, "the box and its things");
					helper.assertValueEqual(arguments[1], Loot.named(container.items()), "the things by their names");
					long named = ((Component) arguments[1]).getSiblings().stream().filter(part -> SliceGameTests.key(part).equals("message.polnoch.loot.item")).count();
					helper.assertValueEqual(named, (long) container.items().size(), "one name for each stack left");

					// A slot is freed: a click takes the first thing.
					int before = container.items().stream().mapToInt(ItemStack::getCount).sum();
					select(player, PolnochItems.BOTTLE);
					round.gear().tossSelected(player);
					interactions.use(player, target);
					interactions.release(player);
					int after = round.gear().loot().containers().get(box.get()).items().stream().mapToInt(ItemStack::getCount).sum();
					helper.assertTrue(after < before, "with a free slot a click takes something: " + before + " -> " + after);
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	private static BalanceDefinition balance(GameTestHelper helper) {
		return ContentManager.BALANCE.get(BalanceDefinition.DEFAULT_ID).orElseThrow(() -> helper.assertionException("no balance"));
	}

	private static Round start(GameTestHelper helper, List<ServerPlayer> players, long seed) {
		TrialManager manager = TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));

		try {
			return manager.start(PolygonZero.ID, players, RoundOptions.instant(seed));
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + PolygonZero.ID + ": " + e.getMessage());
		}
	}

	private static InteractionManager interactions(GameTestHelper helper) {
		return InteractionManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the interaction manager is not running"));
	}

	private static void command(GameTestHelper helper, String command) {
		MinecraftServer server = helper.getLevel().getServer();
		int result;

		try {
			result = server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack());
		} catch (CommandSyntaxException e) {
			throw helper.assertionException("/" + command + " failed: " + e.getMessage());
		}

		helper.assertTrue(result > 0, "/" + command + " did nothing");
	}

	private static Participant participant(Round round, ServerPlayer player) {
		return round.participant(player.getUUID()).orElseThrow(() -> new IllegalStateException(player.getName().getString() + " is not in " + round));
	}

	private static Gear gear(Round round, ServerPlayer player) {
		return participant(round, player).gear();
	}

	/** An orderly at map column (x, z), on its post, looking along {@code yaw}. */
	private static EnemyBrain spawn(Round round, int x, int z, float yaw) {
		return round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), at(round, x, z), yaw)
				.orElseThrow(() -> new IllegalStateException("the orderly did not appear"));
	}

	private static void place(ServerPlayer player, Vec3 pos, float yaw) {
		player.snapTo(pos.x, pos.y, pos.z, yaw, 0.0F);
	}

	/** Where a player stands on the floor of Полигон-0 at map column (x, z). */
	private static Vec3 at(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}

	/** Selects the hotbar slot that holds the item. */
	private static void select(ServerPlayer player, Item item) {
		for (int slot = 0; slot < 9; slot++) {
			if (player.getInventory().getItem(slot).is(item)) {
				player.getInventory().setSelectedSlot(slot);
				return;
			}
		}

		throw new IllegalStateException(player.getName().getString() + " carries no " + BuiltInRegistries.ITEM.getKey(item) + " in the hotbar");
	}

	private static List<ItemStack> inventory(ServerPlayer player) {
		List<ItemStack> stacks = new ArrayList<>();

		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			stacks.add(player.getInventory().getItem(slot));
		}

		return stacks;
	}

	/** Items of one kind lying anywhere around the player. */
	private static List<ItemEntity> lying(Round round, ServerPlayer player, Item item) {
		return round.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(24.0), entity -> entity.isAlive() && entity.getItem().is(item));
	}

	/** Consumables lying on the floor near the player. */
	private static List<ItemEntity> floor(Round round, ServerPlayer player) {
		return round.level().getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(3.0), item -> item.isAlive() && Kit.isConsumable(item.getItem()));
	}

	/** What the containers of a round hold, by their place in the map. */
	private static Map<BlockPos, List<String>> contents(Round round) {
		BlockPos origin = round.toWorld(BlockPos.ZERO);
		Map<BlockPos, List<String>> found = new HashMap<>();

		for (BlockPos pos : round.gear().loot().containers().keySet()) {
			found.put(pos.subtract(origin), describe(round.gear().loot().contents(pos)));
		}

		return found;
	}

	private static List<String> describe(List<ItemStack> stacks) {
		return stacks.stream().map(stack -> id(stack) + " x" + stack.getCount()).toList();
	}

	/** Item ids of stacks, "-" for an empty one. */
	private static List<String> items(List<ItemStack> stacks) {
		return stacks.stream().map(stack -> stack.isEmpty() ? "-" : id(stack)).toList();
	}

	private static String id(ItemStack stack) {
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	private static Map<String, Integer> counts(ServerPlayer player) {
		Map<String, Integer> counts = new HashMap<>();

		for (ItemStack stack : inventory(player)) {
			if (!stack.isEmpty()) {
				counts.merge(id(stack), stack.getCount(), Integer::sum);
			}
		}

		return counts;
	}

	private static int count(ServerPlayer player, Item item) {
		int total = 0;

		for (ItemStack stack : inventory(player)) {
			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}

	/** A press as far from the zone as the lock goes. */
	private static float wrong(Lockpicking game) {
		return game.center() > 0.5F ? 0.0F : 1.0F;
	}

	private static ModuleDefinition module(GameTestHelper helper, String id) {
		return ContentManager.MODULE.get(Polnoch.id(id)).orElseThrow(() -> helper.assertionException("no module " + id));
	}

	/** The Bible's cooldown, the same at every level, and one charge at the base. */
	private static void assertModule(GameTestHelper helper, ModuleDefinition module, double cooldown, String name) {
		for (int level = 0; level < 4; level++) {
			assertClose(helper, module.level(level).cooldownSeconds(), cooldown, name + " level " + level + ": cooldown");
		}

		helper.assertValueEqual(module.level(0).charges(), 1, name + ": one charge at the base");
	}

	private static ConsumableDefinition assertConsumable(GameTestHelper helper, Identifier id, ConsumableDefinition.Effect effect, double seconds,
			int healStages) {
		ConsumableDefinition definition = ContentManager.CONSUMABLE.get(id).orElseThrow(() -> helper.assertionException("no consumable " + id));
		helper.assertValueEqual(definition.effect(), effect, id + ": effect");
		assertClose(helper, definition.useSeconds(), seconds, id + ": time to apply");
		helper.assertValueEqual(definition.healStages(), healStages, id + ": stages healed");
		helper.assertTrue(BuiltInRegistries.ITEM.containsKey(id), id + " is an item");
		return definition;
	}

	private static void assertStat(GameTestHelper helper, Identifier habit, Stat stat, double expected) {
		helper.assertTrue(ContentManager.HABIT.get(habit).isPresent(), "habit " + habit + " is loaded");
		assertClose(helper, Stats.of(List.of(habit)).get(stat), expected, habit + ": " + stat.id());
	}

	private static <T> void assertProblem(GameTestHelper helper, dev.polnoch.data.ContentType<T> type, String json, String expected) {
		List<String> problems = ContentManager.decodeText(type, json).problems();
		helper.assertTrue(problems.stream().anyMatch(problem -> problem.contains(expected)), "expected a problem with '" + expected + "', got " + problems);
	}

	private static void assertClose(GameTestHelper helper, double actual, double expected, String what) {
		helper.assertTrue(Math.abs(actual - expected) < EPS, what + ": expected " + expected + ", got " + actual);
	}

	private static void assertNoise(GameTestHelper helper, Round round, long from, NoiseKind kind, double radius) {
		List<Noise> made = round.noisesSince(from);
		helper.assertTrue(made.stream().anyMatch(noise -> noise.kind() == kind && Math.abs(noise.radius() - radius) < EPS),
				"expected a " + kind + " noise of radius " + radius + ", got " + made);
	}
}
