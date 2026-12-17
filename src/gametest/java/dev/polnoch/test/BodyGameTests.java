package dev.polnoch.test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.body.Body;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.Motion;
import dev.polnoch.body.MotionPlanner;
import dev.polnoch.body.StaminaState;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.PolygonZero;
import dev.polnoch.objective.UseResult;
import dev.polnoch.ping.PingKind;
import dev.polnoch.ping.Pings;
import dev.polnoch.player.Habit;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Rating;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of stage 2, the body of a test subject: health stages and no regeneration, stamina, falling
 * unconscious and getting up (with a teammate, alone with «Стальной хребет»), a hit while unconscious, everyone down,
 * the watching camera, interactions with doors (click and hold, locks), vaulting and crawling on Полигон-0, carrying the
 * crate at a walk, team marks and the trial's damage action. Rounds of Полигон-0 run with {@link RoundOptions#instant}.
 *
 * <p>Test players have no client: what a client does is done here. Holding the use button is a call of
 * {@link InteractionManager#use} every tick (a real client repeats the click every 4 ticks), letting go is
 * {@link InteractionManager#release}; a move a client would make is followed with {@link Body#stepTestMove}.
 */
public class BodyGameTests {
	private static final int INVULNERABLE_TICKS = 11;

	/**
	 * Health follows the Bible's stages: below 70 % «ранен» (limp −10 %), below 35 % «тяжело ранен» (−25 %); health never
	 * comes back by itself in a round; a wounded player who walks leaves a blood trail; going home heals.
	 */
	@GameTest(maxTicks = 400)
	public void healthStagesWithoutRegeneration(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "stages_a");
		Vec3 home = player.position();
		Round round = start(helper, List.of(player), 2001L);
		AtomicInteger hitAt = new AtomicInteger();
		AtomicInteger moving = new AtomicInteger(-1);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(player))
				.everyTick(() -> {
					if (moving.get() >= 0) {
						// Walking along the spawn room: 0.1 block per tick.
						player.setPos(player.getX() + 0.1, player.getY(), player.getZ());
						moving.incrementAndGet();
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					BodyState state = state(helper, player);
					helper.assertValueEqual(state.stage(), HealthStage.INTACT, "stage at the start");
					helper.assertValueEqual(player.getAttached(PolnochAttachments.STAMINA), StaminaState.FULL, "stamina at the start");
					helper.assertTrue(player.getHealth() == player.getMaxHealth(), "full health at the start, " + player.getHealth());

					// 20 → 12 (60 %): wounded.
					player.hurtServer(round.level(), player.damageSources().generic(), player.getMaxHealth() * 0.4F);
					hitAt.set(round.playTicks());
					helper.assertValueEqual(state(helper, player).stage(), HealthStage.WOUNDED, "stage after a hit to 60 %");
					helper.assertValueEqual(role(round, player), PlayerRole.WOUNDED, "role after a hit to 60 %");
					assertLimp(helper, player, -0.10);
				})
				.then("fed and trying to heal", () -> round.playTicks() >= hitAt.get() + 2, () -> {
					helper.assertValueEqual(player.getFoodData().getFoodLevel(), Body.FOOD_OK, "food level in a round");
					helper.assertTrue(player.getFoodData().getSaturationLevel() == 0.0F, "no saturation in a round");
					player.heal(6.0F);
				})
				.then("no regeneration", () -> round.playTicks() >= hitAt.get() + 4, () -> {
					helper.assertTrue(Math.abs(player.getHealth() - player.getMaxHealth() * 0.6F) < 0.01F,
							"health must not come back in a round: " + player.getHealth());
				})
				.then("second hit", () -> round.playTicks() >= hitAt.get() + INVULNERABLE_TICKS, () -> {
					// 12 → 6 (30 %): badly wounded.
					player.hurtServer(round.level(), player.damageSources().generic(), player.getMaxHealth() * 0.3F);
					helper.assertValueEqual(state(helper, player).stage(), HealthStage.BADLY_WOUNDED, "stage after a hit to 30 %");
					helper.assertValueEqual(role(round, player), PlayerRole.BADLY_WOUNDED, "role after a hit to 30 %");
					assertLimp(helper, player, -0.25);
					helper.assertTrue(body(round, player).trail().isEmpty(), "no blood before walking");
					moving.set(0);
				})
				.then("walked a while", () -> moving.get() >= 30, () -> {
					moving.set(-1);
					List<Vec3> trail = body(round, player).trail();
					helper.assertTrue(!trail.isEmpty(), "a badly wounded player who walks for 1.5 s leaves blood (every 1 s)");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("home", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(player.level().dimension() == Level.OVERWORLD && player.position().distanceTo(home) < 0.01, "back home");
					helper.assertTrue(player.getHealth() == player.getMaxHealth(), "healed at home, " + player.getHealth());
					helper.assertTrue(!player.hasAttached(PolnochAttachments.BODY) && !player.hasAttached(PolnochAttachments.STAMINA), "no body outside a round");
					helper.assertTrue(player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(Polnoch.id("limp")) == null, "no limp outside a round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/** Sprinting empties the stamina bar in 6 s: then the player cannot sprint until a quarter of it is back. */
	@GameTest(maxTicks = 500)
	public void staminaRunsOut(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "stamina_a");
		Round round = start(helper, List.of(player), 2002L);
		AtomicReference<Boolean> sprinting = new AtomicReference<>(false);

		new Scenario(helper)
				.diagnostics(() -> round + " " + player.getAttached(PolnochAttachments.STAMINA))
				.everyTick(() -> {
					if (sprinting.get()) {
						player.setSprinting(true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> sprinting.set(true))
				.then("exhausted", () -> stamina(player).exhausted(), () -> {
					sprinting.set(false);
					helper.assertValueEqual(stamina(player).percent(), 0, "stamina when exhausted");
					helper.assertTrue(round.playTicks() >= 110, "6 s of sprinting empty the bar, it took " + round.playTicks() + " ticks");
				})
				.then("cannot sprint", () -> !player.isSprinting(), () ->
						helper.assertValueEqual(player.getFoodData().getFoodLevel(), Body.FOOD_NO_SPRINT, "an exhausted player is kept from sprinting"))
				.then("rested", () -> !stamina(player).exhausted(), () -> {
					helper.assertTrue(stamina(player).percent() >= 25, "sprinting comes back at 25 %: " + stamina(player));
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * v0.6.1 (Issue #20: jumping along on the run outran every enemy): a jump costs stamina — a running one a quarter, as
	 * much as a slide, a standing one 5 % — and its landing is heard: a running one as far as a landing (10 blocks), and
	 * the legs lose the pace for half a second (−40 % speed); a standing one as far as a step (6). The server counts a
	 * jump in the player's statistics, as it does for a real one; a test player is put in the air and on the ground by
	 * hand (nothing moves it).
	 */
	@GameTest(maxTicks = 300)
	public void jumpsCostStamina(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "jumper");
		Round round = start(helper, List.of(player), 2003L);
		AtomicInteger noises = new AtomicInteger();
		AtomicInteger before = new AtomicInteger();
		AtomicReference<Boolean> sprinting = new AtomicReference<>(false);

		new Scenario(helper)
				.diagnostics(() -> round + " " + player.getAttached(PolnochAttachments.STAMINA) + " stumbling " + stumbling(player))
				.everyTick(() -> {
					if (sprinting.get()) {
						player.setSprinting(true);
					}
				})
				// A few ticks into the round: the body has counted the jumps the player made before it.
				.then("playing", () -> round.state() == RoundState.PLAYING && round.playTicks() > 5, () -> {
					noises.set((int) round.noiseCount());
					sprinting.set(true);
					player.setSprinting(true);
					player.setOnGround(false);
					player.awardStat(Stats.JUMP);
				})
				.then("a running jump", () -> stamina(player).percent() <= 75, () -> {
					helper.assertTrue(stamina(player).percent() >= 70, "a running jump takes a quarter: " + stamina(player));
					helper.assertTrue(round.noisesSince(noises.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.LANDING),
							"nothing is heard while in the air");
					sprinting.set(false);
					player.setSprinting(false);
					player.setOnGround(true);
				})
				.then("landed", () -> round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.LANDING), () -> {
					assertNoise(helper, round, noises.get(), NoiseKind.LANDING, 10.0);
					helper.assertTrue(stumbling(player), "after a running jump the legs lose the pace");
				})
				// Rested to the full, so that nothing comes back in the tick of the next jump.
				.then("the pace and the breath are back", () -> !stumbling(player) && stamina(player).percent() >= 100, () -> {
					before.set(stamina(player).percent());
					noises.set((int) round.noiseCount());
					player.setOnGround(false);
					player.awardStat(Stats.JUMP);
				})
				.then("a standing jump", () -> stamina(player).percent() < before.get(), () -> {
					int took = before.get() - stamina(player).percent();
					helper.assertTrue(took >= 4 && took <= 6, "a standing jump takes 5 %, it took " + took);
					player.setOnGround(true);
				})
				.then("landed softly", () -> round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.LANDING), () -> {
					assertNoise(helper, round, noises.get(), NoiseKind.LANDING, 6.0);
					helper.assertTrue(!stumbling(player), "a standing jump does not break the pace");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(!stumbling(player), "the stumble goes with the round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	private static boolean stumbling(ServerPlayer player) {
		AttributeInstance speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
		return speed != null && speed.getModifier(Polnoch.id("stumble")) != null;
	}

	/**
	 * A fatal hit knocks a player unconscious (they keep their things and crawl); a teammate holds the use button on
	 * them for 4 s and they get up with 30 % health. A hit to the helper stops the help.
	 */
	@GameTest(maxTicks = 600)
	public void reviveByHolding(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer down = TestPlayers.join(server, "revive_a");
		ServerPlayer helperPlayer = TestPlayers.join(server, "revive_b");
		Round round = start(helper, List.of(down, helperPlayer), 2003L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicInteger since = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(down) + " / " + interactions.holding(helperPlayer))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(helperPlayer, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(down);
					TestPlayers.acceptTeleport(helperPlayer);
					round.onUseBlock(down, round.objectives().pickupPositions("fuses").getFirst());
					helperPlayer.snapTo(down.getX() + 1.0, down.getY(), down.getZ());

					down.hurtServer(round.level(), down.damageSources().generic(), 1000.0F);
					helper.assertTrue(down.isAlive(), "a fatal hit in a trial must not kill");
					helper.assertValueEqual(role(round, down), PlayerRole.DOWNED, "the fatal hit knocks the player unconscious, not out");
					helper.assertTrue(state(helper, down).downed() && state(helper, down).downedUntil() > 0, "unconscious with a timer");
					helper.assertValueEqual(down.getPose(), Pose.SWIMMING, "an unconscious player lies low");
					helper.assertValueEqual(count(down, PolnochItems.FUSE), 1, "an unconscious player keeps the fuse");
					helper.assertValueEqual(round.state(), RoundState.PLAYING, "the round goes on");

					InteractionTarget target = InteractionTarget.OfEntity.of(down);
					Interaction revive = interactions.find(helperPlayer, target).orElseThrow(() -> helper.assertionException("no way to help up"));
					helper.assertValueEqual(key(revive.hint()), "hud.polnoch.hint.revive", "hint over an unconscious teammate");
					helper.assertValueEqual(revive.holdTicks(), 80, "helping up takes 4 s");
					helper.assertValueEqual(interactions.use(helperPlayer, target), UseResult.CONSUME, "the hold starts");
					holding.set(target);
					since.set(round.playTicks());
				})
				.then("helping a while", () -> round.playTicks() >= since.get() + 20, () -> {
					BodyState state = state(helper, down);
					helper.assertTrue(state.revive() > 0 && state.reviver().equals("revive_b"), "the unconscious player sees who helps: " + state);
					helper.assertTrue(interactions.holding(helperPlayer).isPresent(), "the helper is holding");

					// A hit stops the help.
					helperPlayer.hurtServer(round.level(), helperPlayer.damageSources().generic(), 2.0F);
					helper.assertTrue(interactions.holding(helperPlayer).isEmpty(), "a hit interrupts the hold");
					helper.assertValueEqual(state(helper, down).revive(), 0, "the help is reset");
					helper.assertValueEqual(key(interactions.shown(helperPlayer).orElseThrow().message()), "message.polnoch.interaction.hurt",
							"the helper is told why");
					helper.assertValueEqual(role(round, helperPlayer), PlayerRole.INTACT, "a light hit leaves the helper unhurt enough");
					holding.set(null);
				})
				.then("help again", () -> true, () -> {
					// Letting go of the button and pressing it again starts a new hold.
					interactions.release(helperPlayer);
					InteractionTarget target = InteractionTarget.OfEntity.of(down);
					helper.assertValueEqual(interactions.use(helperPlayer, target), UseResult.CONSUME, "the hold starts again");
					holding.set(target);
				})
				.then("up", () -> role(round, down) != PlayerRole.DOWNED, () -> {
					holding.set(null);
					interactions.release(helperPlayer);
					helper.assertValueEqual(role(round, down), PlayerRole.BADLY_WOUNDED, "30 % health after getting up is «тяжело ранен»");
					helper.assertTrue(Math.abs(down.getHealth() - down.getMaxHealth() * 0.3F) < 0.01F, "30 % health after getting up: " + down.getHealth());
					helper.assertValueEqual(down.getPose(), Pose.STANDING, "standing again");
					helper.assertValueEqual(participant(round, helperPlayer).revives(), 1, "the helper is credited");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(round.results().orElseThrow().revives(), 1, "revives in the results");
					TestPlayers.leave(server, down);
					TestPlayers.leave(server, helperPlayer);
				})
				.start();
	}

	/**
	 * «Стальной хребет»: once per trial an unconscious player gets up alone by holding the button. The second time they
	 * cannot, and a player alone and unconscious bleeds out: the round is lost.
	 */
	@GameTest(maxTicks = 700)
	public void steelSpineGetsUpOnce(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "spine_a");
		Round round = start(helper, List.of(player), 2004L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<Boolean> holding = new AtomicReference<>(false);
		AtomicInteger upAt = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(player))
				.everyTick(() -> {
					if (holding.get()) {
						interactions.use(player, InteractionTarget.Nothing.INSTANCE);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					command(helper, "polnoch trial habit spine_a steel_spine on");
					helper.assertTrue(body(round, player).has(Habit.STEEL_SPINE), "the habit is given by the command");
					player.hurtServer(round.level(), player.damageSources().generic(), 1000.0F);
					helper.assertValueEqual(role(round, player), PlayerRole.DOWNED, "knocked down");
					helper.assertTrue(state(helper, player).selfRevive(), "«Стальной хребет» lets them get up alone");

					Interaction getUp = interactions.find(player, InteractionTarget.Nothing.INSTANCE)
							.orElseThrow(() -> helper.assertionException("no way to get up alone"));
					helper.assertValueEqual(key(getUp.hint()), "hud.polnoch.hint.self_revive", "hint of an unconscious player with the habit");
					holding.set(true);
				})
				.then("got up", () -> role(round, player) != PlayerRole.DOWNED, () -> {
					holding.set(false);
					interactions.release(player);
					helper.assertValueEqual(role(round, player), PlayerRole.BADLY_WOUNDED, "up with 30 % health");
					helper.assertTrue(!state(helper, player).selfRevive(), "the habit works once per trial");
					helper.assertValueEqual(round.state(), RoundState.PLAYING, "the round goes on: the only player got up");
					upAt.set(round.playTicks());
				})
				.then("down again", () -> round.playTicks() >= upAt.get() + INVULNERABLE_TICKS, () -> {
					player.hurtServer(round.level(), player.damageSources().generic(), 1000.0F);
					helper.assertValueEqual(role(round, player), PlayerRole.DOWNED, "knocked down again");
					helper.assertTrue(!state(helper, player).selfRevive(), "no second time");
					Interaction nothing = interactions.find(player, InteractionTarget.Nothing.INSTANCE)
							.orElseThrow(() -> helper.assertionException("an unconscious player still gets a hint"));
					helper.assertValueEqual(key(nothing.hint()), "hud.polnoch.hint.unconscious", "only waiting is left");
				})
				.then("bled out", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertValueEqual(round.outcome(), RoundOutcome.ALL_OUT, "a lone unconscious player loses the round");
					TestPlayers.leave(server, player);
				})
				.start();
	}

	/**
	 * A hit while unconscious puts the player out: their key items fall, they watch through the eyes of the teammate
	 * still playing. When everyone left is unconscious, they all bleed out and the round is lost.
	 */
	@GameTest(maxTicks = 600)
	public void hitWhileDownPutsOut(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer h = TestPlayers.join(server, "death_h");
		ServerPlayer i = TestPlayers.join(server, "death_i");
		h.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, 4));
		Vec3 homeH = h.position();
		Round round = start(helper, List.of(h, i), 99L);
		AtomicInteger downAt = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(h) + " / " + describe(i))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(h);
					TestPlayers.acceptTeleport(i);
					round.onUseBlock(h, round.objectives().pickupPositions("fuses").getFirst());
					h.hurtServer(round.level(), h.damageSources().fellOutOfWorld(), 1000.0F);
					helper.assertValueEqual(role(round, h), PlayerRole.DOWNED, "a fatal hit knocks down");
					helper.assertValueEqual(count(h, PolnochItems.FUSE), 1, "the fuse stays in the pocket while unconscious");
					downAt.set(round.playTicks());
				})
				.then("hit again", () -> round.playTicks() >= downAt.get() + INVULNERABLE_TICKS, () -> {
					h.hurtServer(round.level(), h.damageSources().generic(), 2.0F);
					helper.assertValueEqual(role(round, h), PlayerRole.OUT, "a hit while unconscious puts the player out");
					helper.assertTrue(h.isSpectator(), "a player who is out watches");
					helper.assertValueEqual(round.level().getEntitiesOfClass(ItemEntity.class, new AABB(h.blockPosition()).inflate(3),
							item -> item.getItem().is(PolnochItems.FUSE)).size(), 1, "the fuse of a player who drops out falls to the floor");
				})
				.then("watching", () -> h.getCamera() == i, () -> {
					i.hurtServer(round.level(), i.damageSources().fellOutOfWorld(), 1000.0F);
					helper.assertValueEqual(role(round, i), PlayerRole.DOWNED, "the last player is knocked down");
					downAt.set(round.playTicks());
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(round.playTicks() >= downAt.get() + 55, "everyone down: the round waits 3 s before it is lost");
					helper.assertValueEqual(round.outcome(), RoundOutcome.ALL_OUT, "outcome");
					helper.assertValueEqual(round.results().orElseThrow().rating(), Rating.D, "nothing done: rating D");
					helper.assertTrue(h.level().dimension() == Level.OVERWORLD && h.position().distanceTo(homeH) < 0.01, "back home");
					helper.assertTrue(h.getInventory().getItem(0).is(Items.IRON_INGOT), "iron back in slot 0");
					helper.assertTrue(i.level().dimension() == Level.OVERWORLD, "the other player is home too");
					TestPlayers.leave(server, h);
					TestPlayers.leave(server, i);
				})
				.start();
	}

	/**
	 * Doors of the Institute on Полигон-0: a click pushes a door open and slams it shut (noise 16), holding opens it
	 * quietly through «ajar» (noise 6); a boarded door is torn open by holding, a card reader needs a key card, the
	 * sealed exit does not open at all.
	 */
	@GameTest(maxTicks = 900)
	public void doorsOpenSlamAndUnlock(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "doors_a");
		Round round = start(helper, List.of(player), 2005L);
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<BlockPos> door = new AtomicReference<>();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " door " + door.get() + " " + (door.get() == null ? "" : Doors.opening(round.level(), door.get())
						+ "/" + Doors.lock(round.level(), door.get())) + " holding " + interactions.holding(player))
				.everyTick(() -> {
					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					BlockPos lower = object(round, "door_spawn");
					door.set(lower);
					standBefore(player, lower);
					InteractionTarget target = new InteractionTarget.OfBlock(lower.above());
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.door.closed",
							"hint at a closed door (aimed at its upper half)");

					noises.set((int) round.noiseCount());
					tap(interactions, player, target);
					helper.assertValueEqual(Doors.opening(round.level(), lower).orElseThrow(), DoorOpening.OPEN, "a click pushes the door open");
					assertNoise(helper, round, noises.get(), NoiseKind.DOOR_SLAM, 16.0);

					noises.set((int) round.noiseCount());
					tap(interactions, player, target);
					helper.assertValueEqual(Doors.opening(round.level(), lower).orElseThrow(), DoorOpening.CLOSED, "a click on an open door slams it");
					assertNoise(helper, round, noises.get(), NoiseKind.DOOR_SLAM, 16.0);

					noises.set((int) round.noiseCount());
					helper.assertValueEqual(interactions.use(player, target), UseResult.CONSUME, "holding starts");
					holding.set(target);
				})
				.then("ajar", () -> Doors.opening(round.level(), door.get()).orElseThrow() == DoorOpening.AJAR, () -> {
					assertNoise(helper, round, noises.get(), NoiseKind.DOOR, 6.0);
					helper.assertValueEqual(round.level().getBlockState(door.get().above()).getValue(InstituteDoorBlock.AJAR), true,
							"both halves stand ajar");
				})
				.then("opened quietly", () -> Doors.opening(round.level(), door.get()).orElseThrow() == DoorOpening.OPEN, () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertTrue(round.noisesSince(noises.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.DOOR_SLAM),
							"opening by holding makes no bang");

					// The boarded door of the radio room: a click only rattles it, holding tears the boards off.
					BlockPos boarded = object(round, "door_radio");
					door.set(boarded);
					standBefore(player, boarded);
					InteractionTarget target = new InteractionTarget.OfBlock(boarded);
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.door.boarded", "hint at a boarded door");
					tap(interactions, player, target);
					helper.assertValueEqual(Doors.lock(round.level(), boarded).orElseThrow(), DoorLock.BOARDED, "a click does not unboard");
					interactions.use(player, target);
					holding.set(target);
				})
				.then("unboarded", () -> Doors.lock(round.level(), door.get()).orElseThrow() == DoorLock.NONE, () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertValueEqual(Doors.opening(round.level(), door.get()).orElseThrow(), DoorOpening.CLOSED, "an unboarded door is still closed");

					// The control room: a card reader.
					BlockPos reader = object(round, "door_control");
					door.set(reader);
					standBefore(player, reader);
					InteractionTarget target = new InteractionTarget.OfBlock(reader);
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.door.keycard_needed",
							"hint at a card reader without a card");
					interactions.use(player, target);
					interactions.release(player);
					helper.assertValueEqual(Doors.lock(round.level(), reader).orElseThrow(), DoorLock.KEYCARD, "no card, no entry");

					player.getInventory().add(new ItemStack(PolnochItems.KEYCARD));
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.door.keycard", "hint with a card");
					interactions.use(player, target);
					holding.set(target);
				})
				.then("unlocked", () -> Doors.lock(round.level(), door.get()).orElseThrow() == DoorLock.NONE, () -> {
					holding.set(null);
					interactions.release(player);

					// The sealed exit: nothing a player does opens it.
					BlockPos exit = object(round, "exit_door_left");
					standBefore(player, exit);
					InteractionTarget target = new InteractionTarget.OfBlock(exit);
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow().hint()), "hud.polnoch.hint.door.sealed", "hint at the sealed exit");
					tap(interactions, player, target);
					interactions.use(player, target);
					interactions.release(player);
					helper.assertValueEqual(Doors.lock(round.level(), exit).orElseThrow(), DoorLock.SEALED, "the exit stays sealed");
					helper.assertValueEqual(Doors.opening(round.level(), exit).orElseThrow(), DoorOpening.CLOSED, "the exit stays shut");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Полигон-0's corridor: the barricade (1.5 blocks) is vaulted over, taking stamina and landing with a noise; the duct
	 * (a gap one block high) cannot be walked through standing but can be crawled through lying low.
	 */
	@GameTest(maxTicks = 400)
	public void vaultAndCrawl(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "moves_a");
		Round round = start(helper, List.of(player), 2006L);
		AtomicReference<Boolean> vaulting = new AtomicReference<>(false);
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(player) + " at " + player.position())
				.everyTick(() -> {
					if (vaulting.get()) {
						body(round, player).stepTestMove(player);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					ServerLevel level = round.level();
					Body body = body(round, player);
					float east = -90.0F;

					// Nothing to vault in the open corridor, and the duct is too high.
					Vec3 open = feet(round, 10, 15);
					helper.assertTrue(MotionPlanner.planVault(level, player, open, east, 1.6, 12).isEmpty(), "nothing to vault over in the open");
					helper.assertTrue(MotionPlanner.planVault(level, player, feet(round, PolygonZero.BARRIER_X - 1, 16), east, 1.6, 12).isEmpty(),
							"the duct is a wall above the gap, not an obstacle to vault");

					Vec3 before = feet(round, PolygonZero.BARRIER_X - 1, 14);
					player.snapTo(before.x, before.y, before.z, east, 0.0F);
					Optional<MotionPlanner.VaultPath> path = MotionPlanner.planVault(level, player, before, east, 1.6, 12);
					helper.assertTrue(path.isPresent(), "the barricade can be vaulted from " + before);
					helper.assertTrue(Math.abs(path.get().height() - 1.5) < 0.01, "the barricade is 1.5 blocks high: " + path.get().height());

					noises.set((int) round.noiseCount());
					helper.assertTrue(body.startMove(player, Motion.VAULT, player.position(), east), "the vault is allowed");
					helper.assertValueEqual(state(helper, player).motion(), Motion.VAULT, "the body vaults");
					helper.assertValueEqual(player.getPose(), Pose.SWIMMING, "over the obstacle lying low");
					helper.assertValueEqual(stamina(player).percent(), 85, "a vault takes 15 % stamina");
					vaulting.set(true);
				})
				.then("landed", () -> state(helper, player).motion() == Motion.NONE, () -> {
					vaulting.set(false);
					Vec3 behind = feet(round, PolygonZero.BARRIER_X + 1, 14);
					helper.assertTrue(player.getX() > behind.x - 0.3 && Math.abs(player.getY() - behind.y) < 0.01, "landed behind the barricade at "
							+ player.position() + ", expected near " + behind);
					assertNoise(helper, round, noises.get(), NoiseKind.LANDING, 10.0);
					helper.assertValueEqual(player.getPose(), Pose.STANDING, "standing after the vault");

					// The duct: standing, the way is blocked.
					ServerLevel level = round.level();
					Body body = body(round, player);
					float east = -90.0F;
					Vec3 start = feet(round, PolygonZero.BARRIER_X - 1, 16);
					player.snapTo(start.x, start.y, start.z, east, 0.0F);
					player.move(MoverType.SELF, new Vec3(2.0, 0.0, 0.0));
					double face = round.toWorld(new BlockPos(PolygonZero.BARRIER_X, 1, 16)).getX();
					helper.assertTrue(player.getX() < face, "a standing player cannot pass the duct: at " + player.position());
					helper.assertTrue(MotionPlanner.lowGapAhead(level, player, player.position(), east), "a low gap ahead");
					helper.assertTrue(body.startMove(player, Motion.PRONE, player.position(), east), "lying low is allowed");
					helper.assertValueEqual(player.getPose(), Pose.SWIMMING, "crawling");
					player.move(MoverType.SELF, new Vec3(2.0, 0.0, 0.0));
					helper.assertTrue(player.getX() > face + 1.0, "a crawling player passes under the duct: at " + player.position());
					helper.assertTrue(MotionPlanner.crouchFits(level, player, player.position()), "room to get up behind the duct");
					helper.assertTrue(body.startMove(player, Motion.NONE, player.position(), east), "standing up is allowed");
					helper.assertValueEqual(player.getPose(), Pose.STANDING, "standing behind the duct");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * A slide: only right after sprinting; it takes a quarter of the stamina, makes a running noise and carries the
	 * player several blocks lying low, then they stand up.
	 */
	@GameTest(maxTicks = 300)
	public void slideAfterSprint(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "slide_a");
		Round round = start(helper, List.of(player), 2009L);
		AtomicReference<Boolean> sliding = new AtomicReference<>(false);
		AtomicInteger noises = new AtomicInteger();
		AtomicReference<Vec3> from = new AtomicReference<>();
		AtomicInteger sprintFrom = new AtomicInteger(-1);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(player) + " at " + player.position())
				.everyTick(() -> {
					if (sprintFrom.get() >= 0) {
						player.setSprinting(true);
					}

					if (sliding.get()) {
						body(round, player).stepTestMove(player);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					float east = -90.0F;
					Vec3 start = feet(round, 5, 15);
					player.snapTo(start.x, start.y, start.z, east, 0.0F);
					helper.assertTrue(!body(round, player).startMove(player, Motion.SLIDE, player.position(), east), "no slide without running");
					helper.assertValueEqual(stamina(player).percent(), 100, "a refused slide costs nothing");
					sprintFrom.set(round.playTicks());
				})
				.then("running", () -> round.playTicks() >= sprintFrom.get() + 3, () -> {
					sprintFrom.set(-1);
					player.setSprinting(false);
					float east = -90.0F;
					noises.set((int) round.noiseCount());
					from.set(player.position());
					helper.assertTrue(body(round, player).startMove(player, Motion.SLIDE, player.position(), east), "a slide right after running");
					helper.assertValueEqual(state(helper, player).motion(), Motion.SLIDE, "the body slides");
					helper.assertValueEqual(player.getPose(), Pose.SWIMMING, "sliding lying low");
					helper.assertTrue(stamina(player).percent() <= 75, "a slide takes 25 % stamina: " + stamina(player));
					assertNoise(helper, round, noises.get(), NoiseKind.RUN, 14.0);
					sliding.set(true);
				})
				.then("slid", () -> state(helper, player).motion() == Motion.NONE, () -> {
					sliding.set(false);
					double distance = player.position().x - from.get().x;
					helper.assertTrue(distance > 3.0 && distance < 8.0, "a slide carries the player 3–8 blocks, went " + distance);
					helper.assertTrue(Math.abs(player.getZ() - from.get().z) < 0.01, "straight along the look");
					helper.assertValueEqual(player.getPose(), Pose.STANDING, "standing after the slide");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * Carrying the crate is walking only. In the air the game moves a player at a speed that slowness does not lower,
	 * and a jump while sprinting pushes them forward, so jumping along used to carry the crate faster than walking.
	 * Now the carriers' food bar stays at 6 (no sprint), their jump strength is 0, and a slide, a vault or a crawl is
	 * refused even where it would start, at no cost. Once the crate is put down in the dock, all of it comes back.
	 */
	@GameTest(maxTicks = 400)
	public void carriersOnlyWalk(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer a = TestPlayers.join(server, "carry_a");
		ServerPlayer b = TestPlayers.join(server, "carry_b");
		Round round = start(helper, List.of(a, b), 2011L);
		AtomicReference<Boolean> sprinting = new AtomicReference<>(false);
		AtomicInteger mark = new AtomicInteger(-1);
		AtomicReference<Double> jumpStrength = new AtomicReference<>(0.0);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(a) + " / " + describe(b) + " carriers " + round.objectives().carriers("crate"))
				.everyTick(() -> {
					if (sprinting.get()) {
						a.setSprinting(true);
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					jumpStrength.set(a.getAttributeValue(Attributes.JUMP_STRENGTH));
					helper.assertTrue(jumpStrength.get() > 0.4, "a player on their feet jumps: " + jumpStrength.get());
					round.objectives().completeCurrentStage();
					helper.assertTrue(round.isStageDone("power"), "the first stage is done (debug path)");
					// The first carrier runs up to the crate.
					sprinting.set(true);
					mark.set(round.playTicks());
				})
				.then("lifted", () -> round.playTicks() >= mark.get() + 3, () -> {
					sprinting.set(false);
					// Both next to the crate: carriers farther than 4.5 blocks apart drop it at once.
					Vec3 nearA = feet(round, 15, 23);
					Vec3 nearB = feet(round, 17, 23);
					a.snapTo(nearA.x, nearA.y, nearA.z, -90.0F, 0.0F);
					b.snapTo(nearB.x, nearB.y, nearB.z, -90.0F, 0.0F);
					BlockPos crate = object(round, "crate");
					round.onUseBlock(a, crate);
					round.onUseBlock(b, crate);
					helper.assertValueEqual(round.objectives().carriers("crate").size(), 2, "two players lift the crate");
					mark.set(round.playTicks());
				})
				.then("burdened", () -> round.playTicks() >= mark.get() + 2, () -> {
					for (ServerPlayer player : List.of(a, b)) {
						String name = player.getName().getString();
						helper.assertTrue(round.objectives().carrying(player.getUUID()), name + " carries the crate");
						helper.assertTrue(body(round, player).burdened() && state(helper, player).burdened(), name + "'s body is burdened, clients know it");
						helper.assertTrue(player.getAttributeValue(Attributes.JUMP_STRENGTH) == 0.0,
								name + " cannot jump with the crate: jump strength " + player.getAttributeValue(Attributes.JUMP_STRENGTH));
						helper.assertValueEqual(player.getFoodData().getFoodLevel(), Body.FOOD_NO_SPRINT, name + "'s food bar keeps them from sprinting");
						helper.assertTrue(!player.isSprinting(), name + " does not sprint with the crate");
					}

					ServerLevel level = round.level();
					Body body = body(round, a);
					float east = -90.0F;
					int stamina = stamina(a).percent();
					helper.assertTrue(stamina >= 25, "enough stamina for a slide: " + stamina(a));

					// Right after running a slide would start; not with the crate.
					helper.assertTrue(!body.startMove(a, Motion.SLIDE, a.position(), east), "no slide with the crate, even right after running");

					// The barricade and the duct of the corridor: both carriers go there together.
					Vec3 before = feet(round, PolygonZero.BARRIER_X - 1, 14);
					Vec3 behind = feet(round, PolygonZero.BARRIER_X - 3, 14);
					a.snapTo(before.x, before.y, before.z, east, 0.0F);
					b.snapTo(behind.x, behind.y, behind.z, east, 0.0F);
					helper.assertTrue(MotionPlanner.planVault(level, a, before, east, 1.6, 12).isPresent(), "the barricade could be vaulted from " + before);
					helper.assertTrue(!body.startMove(a, Motion.VAULT, a.position(), east), "no vault with the crate");
					Vec3 duct = feet(round, PolygonZero.BARRIER_X - 1, 16);
					a.snapTo(duct.x, duct.y, duct.z, east, 0.0F);
					helper.assertTrue(MotionPlanner.lowGapAhead(level, a, a.position(), east), "a low gap ahead");
					helper.assertTrue(!body.startMove(a, Motion.PRONE, a.position(), east), "no crawling with the crate");
					helper.assertValueEqual(state(helper, a).motion(), Motion.NONE, "the carrier keeps walking");
					helper.assertValueEqual(a.getPose(), Pose.STANDING, "the carrier stands");
					helper.assertTrue(stamina(a).percent() >= stamina, "refused moves cost nothing: " + stamina + " -> " + stamina(a));
					helper.assertTrue(body.startMove(a, Motion.NONE, a.position(), east), "standing still is always allowed");

					AABB dock = round.zoneBox("dock");
					TestPlayers.teleport(a, level, new Vec3(dock.getCenter().x - 1, dock.minY, dock.getCenter().z));
					TestPlayers.teleport(b, level, new Vec3(dock.getCenter().x + 1, dock.minY, dock.getCenter().z));
				})
				.then("delivered", () -> round.isTaskDone("crate") && !body(round, a).burdened() && !body(round, b).burdened(), () -> {
					helper.assertTrue(round.objectives().carriers("crate").isEmpty(), "nobody carries a delivered crate");

					for (ServerPlayer player : List.of(a, b)) {
						String name = player.getName().getString();
						helper.assertTrue(!state(helper, player).burdened(), name + "'s clients know the crate is down");
						helper.assertTrue(player.getAttribute(Attributes.JUMP_STRENGTH).getModifier(Polnoch.id("no_jump")) == null, name + " jumps again");
						helper.assertTrue(Math.abs(player.getAttributeValue(Attributes.JUMP_STRENGTH) - jumpStrength.get()) < 1e-6,
								name + "'s jump strength is back: " + player.getAttributeValue(Attributes.JUMP_STRENGTH));
					}

					mark.set(round.playTicks());
				})
				.then("can sprint", () -> round.playTicks() >= mark.get() + 2, () -> {
					helper.assertValueEqual(a.getFoodData().getFoodLevel(), Body.FOOD_OK, "the food bar lets a free player sprint again");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, a);
					TestPlayers.leave(server, b);
				})
				.start();
	}

	/**
	 * Team marks: on a block a point, on an item an item, on a creature an enemy that the mark follows. One mark per
	 * player (a new one replaces the old), not more often than every half second, and not farther than the range.
	 */
	@GameTest(maxTicks = 300)
	public void pingKinds(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer a = TestPlayers.join(server, "pings_a");
		ServerPlayer b = TestPlayers.join(server, "pings_b");
		Round round = start(helper, List.of(a, b), 2007L);
		AtomicInteger last = new AtomicInteger();
		AtomicReference<Zombie> zombie = new AtomicReference<>();

		new Scenario(helper)
				.diagnostics(() -> round + " marks " + round.pings().active())
				.cleanup(() -> {
					if (zombie.get() != null) {
						zombie.get().discard();
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					Pings pings = round.pings();
					Vec3 floor = a.position().add(2.0, -0.01, 0.0);
					Pings.Ping point = pings.request(a, floor, -1).orElseThrow(() -> helper.assertionException("a mark on the floor is refused"));
					helper.assertValueEqual(point.kind(), PingKind.POINT, "a mark on the floor");
					helper.assertTrue(pings.request(a, floor, -1).isEmpty(), "a second mark right away is refused");
					helper.assertTrue(pings.request(b, a.position().add(100, 0, 0), -1).isEmpty(), "a mark out of range is refused");
					last.set(round.playTicks());
				})
				.then("item", () -> round.playTicks() >= last.get() + Pings.COOLDOWN_TICKS, () -> {
					Pings pings = round.pings();
					ServerLevel level = round.level();
					ItemEntity item = new ItemEntity(level, a.getX() + 1.5, a.getY(), a.getZ(), new ItemStack(Items.STICK));
					helper.assertTrue(level.addFreshEntity(item), "the item is added");
					helper.assertValueEqual(pings.request(a, item.position(), item.getId()).orElseThrow().kind(), PingKind.ITEM, "a mark on an item");
					helper.assertValueEqual(pings.active().size(), 1, "a new mark replaces the player's old one");
					item.discard();

					Zombie creature = new Zombie(level);
					creature.snapTo(a.getX() + 3.0, a.getY(), a.getZ(), 0.0F, 0.0F);
					helper.assertTrue(level.addFreshEntity(creature), "the creature is added");
					zombie.set(creature);
					Pings.Ping enemy = pings.request(b, creature.position(), creature.getId()).orElseThrow(() -> helper.assertionException("no enemy mark"));
					helper.assertValueEqual(enemy.kind(), PingKind.ENEMY, "a mark on a creature");
					helper.assertValueEqual(enemy.entity(), creature.getId(), "the enemy mark follows the creature");
					helper.assertValueEqual(pings.active().size(), 2, "each player has their own mark");
					creature.discard();
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(round.pings().active().isEmpty() || round.state() == RoundState.CLOSED, "marks end with the round");
					TestPlayers.leave(server, a);
					TestPlayers.leave(server, b);
				})
				.start();
	}

	/** The trial's damage action: the bare panel of Полигон-0 gives a shock of 35 % of the health to who touches it. */
	@GameTest(maxTicks = 300)
	public void shockPanelHurts(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "shock_a");
		Round round = start(helper, List.of(player), 2008L);

		new Scenario(helper)
				.diagnostics(() -> round + " " + describe(player))
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					TestPlayers.acceptTeleport(player);
					round.onUseBlock(player, object(round, "shock_panel"));
					helper.assertTrue(Math.abs(player.getHealth() - player.getMaxHealth() * 0.65F) < 0.01F, "a shock of 35 %: health " + player.getHealth());
					helper.assertValueEqual(state(helper, player).stage(), HealthStage.WOUNDED, "65 % is «ранен»");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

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

		try {
			server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack());
		} catch (CommandSyntaxException e) {
			throw helper.assertionException("/" + command + " failed: " + e.getMessage());
		}
	}

	private static Participant participant(Round round, ServerPlayer player) {
		return round.participant(player.getUUID()).orElseThrow(() -> new IllegalStateException(player.getName().getString() + " is not in " + round));
	}

	private static Body body(Round round, ServerPlayer player) {
		return participant(round, player).body();
	}

	private static PlayerRole role(Round round, ServerPlayer player) {
		return participant(round, player).role();
	}

	private static BodyState state(GameTestHelper helper, ServerPlayer player) {
		BodyState state = player.getAttached(PolnochAttachments.BODY);

		if (state == null) {
			throw helper.assertionException(player.getName().getString() + " has no body attachment");
		}

		return state;
	}

	private static StaminaState stamina(ServerPlayer player) {
		StaminaState stamina = player.getAttached(PolnochAttachments.STAMINA);
		return stamina == null ? new StaminaState(-1, false) : stamina;
	}

	private static String describe(ServerPlayer player) {
		return player.getName().getString() + " health " + player.getHealth() + " body " + player.getAttached(PolnochAttachments.BODY) + " pose "
				+ player.getPose();
	}

	private static BlockPos object(Round round, String id) {
		return round.object(id).orElseThrow(() -> new IllegalStateException("no object " + id + " in " + round)).pos();
	}

	/** Where a player stands on the floor of Полигон-0 at map column (x, z). */
	private static Vec3 feet(Round round, int x, int z) {
		return Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, 1, z)));
	}

	/** Puts the player in the corridor in front of a door of the north wall (the doors of Полигон-0 face south). */
	private static void standBefore(ServerPlayer player, BlockPos doorLower) {
		player.snapTo(doorLower.getX() + 0.5, doorLower.getY(), doorLower.getZ() + 1.6, 180.0F, 0.0F);
	}

	/** A short click: pressed and let go in the same tick. */
	private static void tap(InteractionManager interactions, ServerPlayer player, InteractionTarget target) {
		interactions.use(player, target);
		interactions.release(player);
	}

	private static void assertLimp(GameTestHelper helper, ServerPlayer player, double expected) {
		AttributeModifier limp = player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(Polnoch.id("limp"));
		helper.assertTrue(limp != null && Math.abs(limp.amount() - expected) < 1e-6, "limp modifier " + expected + ", got " + limp);
	}

	private static void assertNoise(GameTestHelper helper, Round round, int from, NoiseKind kind, double radius) {
		List<Noise> made = round.noisesSince(from);
		helper.assertTrue(made.stream().anyMatch(noise -> noise.kind() == kind && Math.abs(noise.radius() - radius) < 1e-6),
				"expected a " + kind + " noise of radius " + radius + ", got " + made);
	}

	private static String key(Component component) {
		return component.getContents() instanceof TranslatableContents translatable ? translatable.getKey() : component.getString();
	}

	private static int count(ServerPlayer player, Item item) {
		int total = 0;

		for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
			ItemStack stack = player.getInventory().getItem(slot);

			if (stack.is(item)) {
				total += stack.getCount();
			}
		}

		return total;
	}
}
