package dev.polnoch.test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.balance.BalanceDefinition;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.door.DoorLock;
import dev.polnoch.door.DoorOpening;
import dev.polnoch.door.Doors;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.gear.Loadout;
import dev.polnoch.gear.ModuleDefinition;
import dev.polnoch.interaction.InteractionManager;
import dev.polnoch.interaction.InteractionTarget;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.WhiteWing;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.net.LobbyStatePayload;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.objective.StageDefinition;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.stealth.Noise;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.stealth.block.HidingBlock;
import dev.polnoch.trial.Lobby;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialDefinition;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * Server GameTests of stage 6, the vertical slice: the wing of Корпус «Белый» and its trial, tripwires, the number of
 * orderlies, the lobby, the team panel and the results, the power and the alarm of the script, the heartbeat in the
 * open. They run in their own batch (the environment {@value #ENVIRONMENT}), after the tests of the earlier stages:
 * a round takes one of the eight instances, and the tests of a batch share them. The bot runs that play the trial to
 * its end are in {@link BotGameTests}.
 */
public class SliceGameTests {
	static final String ENVIRONMENT = "polnoch-test:slice";
	static final Identifier WING = Polnoch.id("white_wing");
	private static final String ROOM = "map.polnoch.white_wing.room.";
	private static final float EAST = -90.0F;

	/** «Карта: 2 этажа, ~25 комнат, вентиляция, >30 укрытий; сценарий из 3 этапов»: the shipped trial and its map. */
	@GameTest(environment = ENVIRONMENT)
	public void wingContentLoads(GameTestHelper helper) {
		helper.assertTrue(ContentManager.lastReport().problems().isEmpty(), "content errors: " + ContentManager.lastReport().problems());
		TrialDefinition wing = wing(helper);
		helper.assertValueEqual(wing.stages().stream().map(StageDefinition::id).toList(), List.of("power", "record", "exit"), "the three stages");
		helper.assertValueEqual(wing.allTasks().size(), 6, "tasks of the wing");
		helper.assertTrue(wing.debug(), "the wing is kept for developers: the whole block took its place in the lobby");
		helper.assertTrue(ContentManager.TRIAL.get(Polnoch.id("polygon_0")).map(TrialDefinition::debug).orElse(false), "Полигон-0 is for developers");

		BalanceDefinition balance = ContentManager.BALANCE.get(wing.balance()).orElseThrow(() -> helper.assertionException("no balance"));
		helper.assertValueEqual(List.of(wing.enemiesFor(1, balance), wing.enemiesFor(2, balance), wing.enemiesFor(3, balance), wing.enemiesFor(4, balance)),
				List.of(2, 3, 4, 4), "2–4 orderlies by the size of the team");
		helper.assertValueEqual(List.of(wing.tripwiresFor(1), wing.tripwiresFor(4)), List.of(4, 7), "tripwires by the size of the team");

		MapTemplate map = wing.mapTemplate();
		helper.assertValueEqual(map.id(), WhiteWing.ID, "the map of the wing");
		List<MapZone> rooms = map.zones().values().stream().filter(zone -> zone.id().startsWith(MapTemplate.ROOM_PREFIX)).toList();
		helper.assertTrue(rooms.size() >= 25, "about 25 rooms, got " + rooms.size());
		helper.assertValueEqual(rooms.stream().map(zone -> zone.min().getY()).collect(Collectors.toSet()), Set.of(WhiteWing.GROUND_Y, WhiteWing.UPPER_Y),
				"two floors");

		Set<BlockPos> spots = new HashSet<>();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);

					if (state.getBlock() instanceof HidingBlock hiding) {
						spots.add(hiding.spot(state, new BlockPos(x, y, z)));
					}
				}
			}
		}

		helper.assertTrue(spots.size() > 30, "more than 30 hiding spots, got " + spots.size());
		long ducts = map.forbidden().keySet().stream().filter(id -> id.startsWith("duct_")).count();
		helper.assertTrue(ducts >= 4, "ventilation ducts on both floors, got " + map.forbidden().keySet());
		helper.assertTrue(map.spawns().size() >= 4, "a spawn point for each of 4 players, has " + map.spawns().size());
		helper.assertTrue(map.slots().getOrDefault("fuse", List.of()).size() >= 9, "fuse slots: three times the three fuses, " + map.slots());
		helper.assertTrue(map.slots().getOrDefault("keycard", List.of()).size() >= 3, "key card slots: " + map.slots());
		helper.assertTrue(map.slots().getOrDefault("record", List.of()).size() >= 3, "slots of the medical record: " + map.slots());
		helper.assertTrue(map.tripwires().size() >= 14, "places for tripwires: twice the most a round hangs, " + map.tripwires().size());

		for (TrialDefinition.EnemySpawn spawn : wing.enemies()) {
			helper.assertValueEqual(spawn.type(), EnemyDefinition.ORDERLY, "the wing has orderlies only");
			helper.assertTrue(map.route(spawn.route()).map(route -> route.size() >= 4).orElse(false), "a patrol route " + spawn.route());
		}

		for (String object : List.of("fuse_box", "switch", "door_archive", "door_storage", "door_isolation", "exit_door_left", "exit_door_right", "exit_lamp",
				"alarm", "alarm_lamp_1", "alarm_lamp_2", "lamp_hall_1", "lamp_hall_2", "lamp_lower_1", "lamp_lower_4", "lamp_upper_1", "lamp_upper_4",
				"lamp_operating_1", "lamp_operating_2")) {
			helper.assertTrue(map.object(object).isPresent(), "object " + object + " is missing on the wing");
		}

		helper.assertTrue(map.zone("exit").isPresent(), "the exit zone");
		helper.assertValueEqual(map.roomAt(8, WhiteWing.GROUND_Y, 11), Optional.of(ROOM + "hall"), "the spawn is in admissions");
		helper.assertValueEqual(map.roomAt(41, WhiteWing.UPPER_Y, 16), Optional.of(ROOM + "archive"), "the archive is upstairs");
		helper.assertValueEqual(map.roomAt(0, 0, 0), Optional.empty(), "a wall is no room");
		helper.succeed();
	}

	/**
	 * «Растяжки»: a round hangs them by its seed; crouching over one or jumping over it is safe, walking into it rings
	 * the bottles for the whole floor and takes the wire down; holding the use key cuts one silently.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 900)
	public void tripwiresClatterOrAreCut(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "slice_wire");
		Round round = start(helper, List.of(player), RoundOptions.instant(6001L));
		InteractionManager interactions = interactions(helper);
		AtomicReference<InteractionTarget> holding = new AtomicReference<>();
		AtomicReference<BlockPos> wire = new AtomicReference<>();
		AtomicInteger ticks = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " wire " + wire.get() + " hung " + round.traps().hung() + " set off " + round.traps().triggered() + " cut "
						+ round.traps().disarmed() + " player " + player.position())
				.everyTick(() -> {
					ticks.incrementAndGet();

					if (holding.get() != null) {
						interactions.use(player, holding.get());
					}
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertValueEqual(round.traps().hung(), 4, "3 tripwires and one more for the player");
					helper.assertTrue(!round.traps().wires().isEmpty(), "the wires hang");

					for (BlockPos pos : round.traps().wires()) {
						helper.assertTrue(round.level().getBlockState(pos).is(PolnochBlocks.TRIPWIRE), "a wire block at " + pos);
					}

					BlockPos first = round.traps().wires().iterator().next();
					wire.set(first);
					player.setShiftKeyDown(true);
					place(player, Vec3.atBottomCenterOf(first));
					mark.set(ticks.get());
				})
				.then("crouched over it", () -> ticks.get() - mark.get() >= 5, () -> {
					helper.assertValueEqual(round.traps().triggered(), 0, "crouching over a wire is safe");
					helper.assertTrue(round.traps().isWire(wire.get()), "the wire still hangs");
					noises.set((int) round.noiseCount());
					player.setShiftKeyDown(false);
				})
				.then("set off", () -> round.traps().triggered() == 1, () -> {
					helper.assertTrue(!round.traps().isWire(wire.get()), "a wire that was set off falls");
					helper.assertTrue(round.level().getBlockState(wire.get()).isAir(), "its block is gone");
					Noise clatter = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.TRIPWIRE).findFirst()
							.orElseThrow(() -> helper.assertionException("the bottles made no noise: " + round.noisesSince(noises.get())));
					helper.assertTrue(Math.abs(clatter.radius() - round.balance().noiseRadius().thrownItem()) < 1e-6, "as loud as a thrown bottle: " + clatter);
					helper.assertValueEqual(clatter.source(), Optional.of(player.getUUID()), "the noise is the player's: enemies come to look");

					BlockPos second = round.traps().wires().iterator().next();
					wire.set(second);
					// In the air over the wire: a jump.
					place(player, Vec3.atBottomCenterOf(second).add(0.0, 0.6, 0.0));
					mark.set(ticks.get());
				})
				.then("jumped over", () -> ticks.get() - mark.get() >= 5, () -> {
					helper.assertValueEqual(round.traps().triggered(), 1, "jumping over a wire is safe");
					helper.assertTrue(round.traps().isWire(wire.get()), "the second wire still hangs");

					player.setShiftKeyDown(true);
					place(player, Vec3.atBottomCenterOf(wire.get()));
					noises.set((int) round.noiseCount());
					InteractionTarget target = new InteractionTarget.OfBlock(wire.get());
					helper.assertValueEqual(key(interactions.find(player, target).orElseThrow(() -> helper.assertionException("nothing to do with a wire")).hint()),
							"hud.polnoch.hint.tripwire", "the hint at a wire");
					helper.assertValueEqual(interactions.use(player, target), UseResult.CONSUME, "cutting starts");
					holding.set(target);
				})
				.then("cut", () -> round.traps().disarmed() == 1, () -> {
					holding.set(null);
					interactions.release(player);
					helper.assertTrue(!round.traps().isWire(wire.get()), "a cut wire is gone");
					helper.assertValueEqual(round.traps().triggered(), 1, "cutting does not set it off");
					helper.assertTrue(round.noisesSince(noises.get()).stream().noneMatch(noise -> noise.kind() == NoiseKind.TRIPWIRE), "cutting is silent");
					helper.assertValueEqual(round.resultsFor(participant(round, player)).trapsHung(), 4, "the results count the wires");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/** «2–4 Санитара»: one more than the players, at most four, each at the start of its own route; tripwires grow too. */
	@GameTest(environment = ENVIRONMENT, maxTicks = 900)
	public void orderliesGrowWithTheTeam(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer solo = TestPlayers.join(server, "slice_solo");
		List<ServerPlayer> team = List.of(TestPlayers.join(server, "slice_team_a"), TestPlayers.join(server, "slice_team_b"),
				TestPlayers.join(server, "slice_team_c"), TestPlayers.join(server, "slice_team_d"));
		Round alone = start(helper, List.of(solo), RoundOptions.instant(6002L).withEnemies(true));
		Round four = start(helper, team, RoundOptions.instant(6003L).withEnemies(true));
		TrialDefinition wing = wing(helper);

		new Scenario(helper)
				.diagnostics(() -> alone + " / " + four)
				.then("solo plays", () -> alone.state() == RoundState.PLAYING, () -> {
					assertOrderlies(helper, alone, wing, 2);
					helper.assertValueEqual(alone.traps().hung(), 4, "tripwires for one");
					alone.finish(RoundOutcome.ABORTED);
				})
				.then("the team plays", () -> four.state() == RoundState.PLAYING, () -> {
					assertOrderlies(helper, four, wing, 4);
					helper.assertValueEqual(four.traps().hung(), 7, "tripwires for four");
					Set<BlockPos> spawns = team.stream().map(ServerPlayer::blockPosition).collect(Collectors.toSet());
					helper.assertValueEqual(spawns.size(), 4, "everyone has a spawn point of their own: " + spawns);
					four.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> alone.state() == RoundState.CLOSED && four.state() == RoundState.CLOSED, () -> {
					TestPlayers.leave(server, solo);
					team.forEach(player -> TestPlayers.leave(server, player));
				})
				.start();
	}

	/**
	 * «Простое лобби (комната, старт, выбор модуля)»: a player makes a room and is its host; another sees it and enters;
	 * the room shows who is ready and what they take; only the host starts; when the host leaves, the next player leads;
	 * the room waits for its host however long.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1600)
	public void lobbyRoom(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		TrialManager manager = manager(helper);
		// The lobby offers the trial players come for: since stage 15 the whole hospital (the block of v0.2, the wing and the
		// polygon are the developers').
		TrialDefinition hospital = HospitalGameTests.hospital(helper);
		ServerPlayer a = TestPlayers.join(server, "lobby_a");
		ServerPlayer b = TestPlayers.join(server, "lobby_b");
		AtomicInteger ticks = new AtomicInteger();
		AtomicBoolean started = new AtomicBoolean();

		LobbyStatePayload before = Lobby.state(manager, a, true, Component.empty());
		helper.assertTrue(before.open() && before.room().isEmpty(), "outside a room: " + before);
		LobbyStatePayload.Trial offered = before.trials().stream().filter(trial -> trial.id().equals(HospitalGameTests.HOSPITAL.toString())).findFirst()
				.orElseThrow(() -> helper.assertionException("the lobby does not offer the hospital: " + before.trials()));
		helper.assertTrue(offered.allowed() && offered.minPlayers() == 1 && offered.maxPlayers() == 4, "everyone may make a room for 1–4: " + offered);
		helper.assertValueEqual(offered.name(), hospital.name(), "the trial's name");
		helper.assertValueEqual(before.trials().getFirst().id(), HospitalGameTests.HOSPITAL.toString(), "the hospital comes first");
		helper.assertValueEqual(before.trials().get(1).id(), FoundryGameTests.FOUNDRY.toString(), "the foundry comes second (stage 16)");
		helper.assertValueEqual(before.trials().get(2).id(), ArchiveGameTests.ARCHIVE.toString(), "the archive comes third (stage 17)");
		helper.assertValueEqual(before.trials().stream().anyMatch(trial -> trial.id().equals(BlockGameTests.BLOCK.toString())), DebugMode.isEnabled(),
				"the block of v0.2 is listed only in debug mode");
		helper.assertValueEqual(before.trials().stream().anyMatch(trial -> trial.id().equals("polnoch:polygon_0")), DebugMode.isEnabled(),
				"the developers' polygon is listed only in debug mode");
		helper.assertValueEqual(before.trials().stream().anyMatch(trial -> trial.id().equals(WING.toString())), DebugMode.isEnabled(),
				"and so is the small wing");

		helper.assertValueEqual(Lobby.handle(manager, a, LobbyRequestPayload.Action.CREATE, HospitalGameTests.HOSPITAL.toString(), true), Optional.empty(),
				"the room is made");
		Round round = manager.roundOf(a.getUUID()).orElseThrow(() -> helper.assertionException("the host is not in a room"));
		String id = Integer.toString(round.id());
		helper.assertTrue(round.lobby() && round.gathering(), "a lobby room that gathers players: " + round);
		helper.assertValueEqual(round.host(), Optional.of(a.getUUID()), "whoever made the room is its host");
		helper.assertTrue(Lobby.handle(manager, a, LobbyRequestPayload.Action.CREATE, HospitalGameTests.HOSPITAL.toString(), false).isPresent(),
				"no second room while in one");

		LobbyStatePayload.Room listed = Lobby.state(manager, b, false, Component.empty()).rooms().stream().filter(room -> room.round() == round.id())
				.findFirst().orElseThrow(() -> helper.assertionException("the room is not listed"));
		helper.assertTrue(listed.host().equals("lobby_a") && listed.players() == 1 && listed.maxPlayers() == 4 && listed.trial().equals(hospital.name()),
				"the room as others see it: " + listed);
		helper.assertValueEqual(Lobby.handle(manager, b, LobbyRequestPayload.Action.JOIN, id, true), Optional.empty(), "the second player enters");
		LobbyStatePayload.Inside inside = Lobby.state(manager, b, false, Component.empty()).room()
				.orElseThrow(() -> helper.assertionException("the guest sees no room"));
		helper.assertTrue(inside.round() == round.id() && !inside.host() && inside.state() == RoundState.WAITING.ordinal(), "the room of the guest: " + inside);
		helper.assertValueEqual(inside.briefing(), hospital.briefing(), "the briefing is on the screen of the room");
		helper.assertValueEqual(inside.members().stream().map(LobbyStatePayload.Member::name).toList(), List.of("lobby_a", "lobby_b"), "who is in the room");
		helper.assertTrue(inside.members().get(0).host() && !inside.members().get(0).self() && inside.members().get(1).self(), "host and self: " + inside);

		helper.assertValueEqual(Lobby.handle(manager, b, LobbyRequestPayload.Action.START, "", false).map(SliceGameTests::key),
				Optional.of("message.polnoch.lobby.error.not_host"), "only the host starts the round");
		helper.assertTrue(round.gathering(), "the room still gathers");

		Lobby.handle(manager, b, LobbyRequestPayload.Action.READY, "", false);
		Identifier echo = Polnoch.id("echo");
		round.onLoadout(a, new Loadout(Optional.of(echo), 2, List.of(), List.of()));
		LobbyStatePayload.Inside hosted = Lobby.state(manager, a, false, Component.empty()).room().orElseThrow(() -> helper.assertionException("no room"));
		helper.assertTrue(hosted.host(), "the host may start: " + hosted);
		LobbyStatePayload.Member host = hosted.members().get(0);
		helper.assertValueEqual(host.module(), ContentManager.MODULE.get(echo).map(ModuleDefinition::name).orElse("?"), "the room shows the chosen module");
		helper.assertTrue(host.level() == 2 && host.self() && !host.ready(), "its level, and that the host is not ready yet: " + host);
		helper.assertTrue(hosted.members().get(1).ready(), "the guest pressed «Готов»: " + hosted.members().get(1));

		Lobby.handle(manager, a, LobbyRequestPayload.Action.LEAVE, "", false);
		helper.assertTrue(manager.roundOf(a.getUUID()).isEmpty(), "the host left the room");
		helper.assertValueEqual(round.host(), Optional.of(b.getUUID()), "the player who has been in the room longest leads now");
		helper.assertValueEqual(Lobby.handle(manager, a, LobbyRequestPayload.Action.JOIN, id, false), Optional.empty(), "the first host comes back as a guest");
		LobbyStatePayload.Member back = Lobby.state(manager, a, false, Component.empty()).room().orElseThrow(() -> helper.assertionException("no room"))
				.members().stream().filter(LobbyStatePayload.Member::self).findFirst().orElseThrow(() -> helper.assertionException("not in the room"));
		helper.assertTrue(back.level() == 2 && back.module().equals(host.module()) && !back.host(), "the gear chosen last is chosen already: " + back);

		new Scenario(helper)
				.diagnostics(() -> round + " history " + round.history())
				.everyTick(() -> {
					ticks.incrementAndGet();

					// The service states of a real round last seconds; the test hurries them as an operator would.
					if (started.get() && round.state() != RoundState.WAITING && round.state() != RoundState.PLAYING && round.state() != RoundState.CLOSED) {
						round.skip();
					}
				})
				.then("no timer", () -> ticks.get() >= 20 * 21, () -> {
					helper.assertValueEqual(round.state(), RoundState.WAITING, "a lobby room waits for its host, however long (the trial's own wait is 20 s)");
					helper.assertValueEqual(Lobby.handle(manager, b, LobbyRequestPayload.Action.START, "", false), Optional.empty(), "the host starts the round");
					started.set(true);
				})
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertTrue(a.level() == round.level() && b.level() == round.level(), "both players are in the pavilion");
					helper.assertValueEqual(round.enemies().brains().size(), 4, "a room plays with the trial's orderlies: two and one for each player");
					helper.assertTrue(Lobby.state(manager, a, false, Component.empty()).room().map(room -> room.state() == RoundState.PLAYING.ordinal())
							.orElse(false), "the lobby says the room has become a round (its screen closes)");
					helper.assertValueEqual(Lobby.handle(manager, a, LobbyRequestPayload.Action.READY, "", false).map(SliceGameTests::key),
							Optional.of("message.polnoch.lobby.error.started"), "nothing of the lobby works in a running round");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					helper.assertTrue(Lobby.state(manager, a, false, Component.empty()).room().isEmpty(), "after the round the player is free again");
					TestPlayers.leave(server, a);
					TestPlayers.leave(server, b);
				})
				.start();
	}

	/**
	 * «Временный HUD: состояние команды; экран итогов с рейтингом»: the panel lists every player with their state and the
	 * room they are in, counts the seconds of an unconscious one; the results screen gets the rating and what everyone did.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 900)
	public void teamPanelAndResults(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer a = TestPlayers.join(server, "team_a");
		ServerPlayer b = TestPlayers.join(server, "team_b");
		Round round = start(helper, List.of(a, b), RoundOptions.instant(6004L));
		TrialDefinition wing = wing(helper);

		new Scenario(helper)
				.diagnostics(() -> round + " history " + round.history())
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertValueEqual(round.place(participant(round, a)), ROOM + "hall", "the round starts in admissions");
					stand(a, round, 20, WhiteWing.GROUND_Y, 11);
					stand(b, round, 41, WhiteWing.UPPER_Y, 16);
				})
				.then("moved", () -> true, () -> {
					TrialHudPayload hud = round.hud(participant(round, a));
					helper.assertValueEqual(hud.team().size(), 2, "both players are on the panel: " + hud.team());
					TrialHudPayload.Mate self = hud.team().get(0);
					TrialHudPayload.Mate mate = hud.team().get(1);
					helper.assertTrue(self.self() && self.name().equals("team_a") && self.role() == PlayerRole.INTACT.ordinal(), "the player's own row: " + self);
					helper.assertValueEqual(self.place(), ROOM + "corridor_lower", "the room the player is in");
					helper.assertTrue(!mate.self() && mate.name().equals("team_b"), "the teammate's row: " + mate);
					helper.assertValueEqual(mate.place(), ROOM + "archive", "the room the teammate is in");
					helper.assertTrue(round.hud(participant(round, b)).team().get(1).self(), "everyone has their own mark");
					round.setRoleFromCommand(b, PlayerRole.DOWNED);
				})
				.then("one is down", () -> participant(round, b).role() == PlayerRole.DOWNED, () -> {
					TrialHudPayload.Mate downed = round.hud(participant(round, a)).team().get(1);
					helper.assertValueEqual(downed.role(), PlayerRole.DOWNED.ordinal(), "the panel says who is down");
					int window = (int) round.balance().downed().reviveWindowSeconds();
					helper.assertTrue(downed.seconds() > window - 5 && downed.seconds() <= window, "and counts the seconds left to help: " + downed.seconds());
					round.finish(RoundOutcome.FAILED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> {
					ResultsPayload results = round.resultsFor(participant(round, a));
					helper.assertValueEqual(results.trial(), wing.name(), "the results name the trial");
					helper.assertTrue(!results.success() && results.outcome().equals("trial.polnoch.finale.failed.subtitle"), "how it ended: " + results);
					helper.assertValueEqual(results.rating(), "D", "a round lost at once is rated D");
					helper.assertTrue(results.stagesTotal() == 3 && results.tasksTotal() == 6 && results.stagesDone() == 0, "the progress: " + results);
					helper.assertValueEqual(results.trapsHung(), 5, "tripwires for two");
					helper.assertValueEqual(results.players().stream().map(ResultsPayload.Player::name).toList(), List.of("team_a", "team_b"), "who played");
					helper.assertTrue(results.players().get(0).self() && !results.players().get(1).self(), "the viewer is marked: " + results.players());
					helper.assertTrue(TrialHudPayload.HIDDEN.team().isEmpty() && round.hud(participant(round, a)).team().isEmpty(), "no team outside the game");
					TestPlayers.leave(server, a);
					TestPlayers.leave(server, b);
				})
				.start();
	}

	/**
	 * The script of the wing: the power stage lights the lamps of the corridors and lays out the key card and the medical
	 * record; taking the record rings the alarm — a noise the nearest orderly comes to —, releases the lock of the
	 * storage room and opens the way out.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 1200)
	public void powerAndAlarm(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "slice_alarm");
		Round round = start(helper, List.of(player), RoundOptions.instant(6005L));
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicReference<Vec3> post = new AtomicReference<>();
		AtomicInteger ticks = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();
		AtomicInteger noises = new AtomicInteger();
		List<String> lamps = List.of("lamp_hall_1", "lamp_hall_2", "lamp_lower_1", "lamp_lower_2", "lamp_lower_3", "lamp_lower_4", "lamp_upper_1",
				"lamp_upper_2", "lamp_upper_3", "lamp_upper_4", "lamp_operating_1", "lamp_operating_2");

		new Scenario(helper)
				.diagnostics(() -> round + " orderly " + (orderly.get() == null ? "none" : orderly.get().state() + " at " + orderly.get().mob().position()
						+ " interest " + orderly.get().interest()))
				.everyTick(ticks::incrementAndGet)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					ServerLevel level = round.level();

					for (String lamp : lamps) {
						helper.assertTrue(!lit(round, lamp), "the wing is dark until the switchboard works: " + lamp);
					}

					helper.assertValueEqual(Doors.lock(level, object(round, "door_storage")), Optional.of(DoorLock.BOLTED),
							"the storage room is bolted from inside: a way out of the archive, not into it");
					helper.assertValueEqual(Doors.lock(level, object(round, "door_archive")), Optional.of(DoorLock.KEYCARD), "the archive has a card reader");
					helper.assertValueEqual(Doors.lock(level, object(round, "door_isolation")), Optional.of(DoorLock.BOARDED), "the isolation ward is boarded up");
					helper.assertValueEqual(Doors.lock(level, object(round, "exit_door_left")), Optional.of(DoorLock.SEALED), "the way out is sealed");
					helper.assertValueEqual(round.objectives().pickupPositions("fuses").size(), 3, "three fuses lie at their slots");
					helper.assertTrue(round.objectives().pickupPositions("keycard").isEmpty() && round.objectives().pickupPositions("record").isEmpty(),
							"the key card and the record come with the second stage");
					round.objectives().completeCurrentStage();
				})
				.then("the lights are on", () -> lit(round, "lamp_lower_1"), () -> {
					for (String lamp : lamps) {
						helper.assertTrue(lit(round, lamp), "the power lights " + lamp);
					}

					helper.assertTrue(lit(round, "fuse_box"), "the lamp of the fuse box");
					helper.assertTrue(!lit(round, "exit_lamp") && !lit(round, "alarm_lamp_1"), "the exit and the alarm stay dark");
					helper.assertTrue(round.isStageDone("power"), "the power stage is done");
					MapTemplate map = round.map();
					List<BlockPos> card = round.objectives().pickupPositions("keycard");
					List<BlockPos> record = round.objectives().pickupPositions("record");
					helper.assertTrue(card.size() == 1 && map.slots().get("keycard").stream().map(round::toWorld).anyMatch(card.getFirst()::equals),
							"the key card lies at one of its slots: " + card);
					helper.assertTrue(record.size() == 1 && map.slots().get("record").stream().map(round::toWorld).anyMatch(record.getFirst()::equals),
							"the medical record lies at one of its slots: " + record);

					// The player has found the card (there is no other way into the archive), opened the archive with it and is
					// inside; an orderly stands on its post further down the corridor of the floor, its back to the archive.
					helper.assertValueEqual(round.onUseBlock(player, card.getFirst()), UseResult.CONSUME, "the key card is picked up");
					helper.assertTrue(round.isTaskDone("keycard") && !round.isStageDone("record"), "the card is half of the stage");
					Doors.setLock(round.level(), object(round, "door_archive"), DoorLock.NONE);
					stand(player, round, 41, WhiteWing.UPPER_Y, 16);
					Vec3 at = Vec3.atBottomCenterOf(round.toWorld(new BlockPos(30, WhiteWing.UPPER_Y, 11)));
					post.set(at);
					orderly.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), at, 90.0F)
							.orElseThrow(() -> helper.assertionException("the orderly did not appear")));
					mark.set(ticks.get());
				})
				.then("quiet", () -> ticks.get() - mark.get() >= 20, () -> {
					helper.assertTrue(orderly.get().interest().isEmpty(), "nothing has happened yet: " + orderly.get().interest());
					noises.set((int) round.noiseCount());
					helper.assertTrue(round.objectives().completeTask("record"), "the record is taken");
				})
				.then("the alarm rings", () -> round.noisesSince(noises.get()).stream().anyMatch(noise -> noise.kind() == NoiseKind.ALARM), () -> {
					ServerLevel level = round.level();
					Noise alarm = round.noisesSince(noises.get()).stream().filter(noise -> noise.kind() == NoiseKind.ALARM).findFirst().orElseThrow();
					helper.assertTrue(Math.abs(alarm.radius() - 40.0) < 1e-6, "the alarm carries 40 blocks: " + alarm);
					helper.assertValueEqual(alarm.source(), Optional.of(player.getUUID()), "enemies take it for the player's");
					helper.assertTrue(alarm.pos().distanceTo(Vec3.atCenterOf(object(round, "alarm"))) < 0.01, "it rings at the alarm of the archive: " + alarm);
					helper.assertTrue(lit(round, "alarm_lamp_1") && lit(round, "alarm_lamp_2"), "the red lamps of the archive");
					helper.assertValueEqual(Doors.lock(level, object(round, "door_storage")), Optional.of(DoorLock.NONE), "the alarm releases the storage lock");
					helper.assertValueEqual(Doors.opening(level, object(round, "door_storage")), Optional.of(DoorOpening.OPEN), "and its door swings open");
				})
				.then("the way out is open", () -> round.isStageDone("record")
						&& Doors.opening(round.level(), object(round, "exit_door_left")).orElse(DoorOpening.CLOSED) == DoorOpening.OPEN, () -> {
					helper.assertValueEqual(Doors.opening(round.level(), object(round, "exit_door_right")), Optional.of(DoorOpening.OPEN), "both leaves of the exit");
					helper.assertTrue(lit(round, "exit_lamp"), "the lamp over the exit");
				})
				.then("the orderly heard it", () -> orderly.get().interest().isPresent(), () ->
						helper.assertTrue(orderly.get().interest().orElseThrow().distanceTo(Vec3.atCenterOf(object(round, "alarm"))) < 0.01,
								"it wants to look at the alarm: " + orderly.get().interest()))
				.then("and comes", () -> orderly.get().mob().position().x - post.get().x > 3.0, () -> round.finish(RoundOutcome.ABORTED))
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	/**
	 * «Сердцебиение»: the heart beats in the open too, but only when the enemy is within two thirds of the range it is
	 * heard from in a hiding spot.
	 */
	@GameTest(environment = ENVIRONMENT, maxTicks = 900)
	public void heartBeatsInTheOpen(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		ServerPlayer player = TestPlayers.join(server, "slice_heart");
		Round round = start(helper, List.of(player), RoundOptions.instant(6006L));
		AtomicReference<EnemyBrain> orderly = new AtomicReference<>();
		AtomicInteger ticks = new AtomicInteger();
		AtomicInteger mark = new AtomicInteger();

		new Scenario(helper)
				.diagnostics(() -> round + " threat " + participant(round, player).concealment().threat() + " player " + player.position() + " orderly "
						+ (orderly.get() == null ? "none" : orderly.get().state() + " at " + orderly.get().mob().position()))
				.everyTick(ticks::incrementAndGet)
				.then("playing", () -> round.state() == RoundState.PLAYING, () -> {
					helper.assertValueEqual(participant(round, player).concealment().threat(), 0, "nobody is near");
					// The upper corridor: the player six blocks behind the orderly's back.
					stand(player, round, 14, WhiteWing.UPPER_Y, 11);
					mark.set(ticks.get());
				})
				.then("settled", () -> ticks.get() - mark.get() >= 5, () -> {
					orderly.set(round.enemies().spawn(EnemyDefinition.ORDERLY, List.of(), Vec3.atBottomCenterOf(round.toWorld(new BlockPos(20, WhiteWing.UPPER_Y, 11))),
							EAST).orElseThrow(() -> helper.assertionException("the orderly did not appear")));
					mark.set(ticks.get());
				})
				.then("the heart beats", () -> participant(round, player).concealment().threat() > 0, () -> {
					double range = round.balance().stealth().heartbeatRange();
					helper.assertTrue(player.distanceTo(orderly.get().mob()) <= range * 2 / 3, "6 blocks is within two thirds of " + range);
					helper.assertTrue(!participant(round, player).concealment().hiding().hidden(), "the player stands in the open");
					// Further off, still within the range of a hiding spot: silence in the open.
					stand(player, round, 10, WhiteWing.UPPER_Y, 11);
					mark.set(ticks.get());
				})
				.then("too far for the open", () -> ticks.get() - mark.get() >= 25, () -> {
					double distance = player.distanceTo(orderly.get().mob());
					double range = round.balance().stealth().heartbeatRange();
					helper.assertTrue(distance > range * 2 / 3 && distance < range, "between the two ranges: " + distance);
					helper.assertValueEqual(participant(round, player).concealment().threat(), 0, "in the open the heart is quiet at " + distance + " blocks");
					round.finish(RoundOutcome.ABORTED);
				})
				.then("closed", () -> round.state() == RoundState.CLOSED, () -> TestPlayers.leave(server, player))
				.start();
	}

	// --- Helpers ---------------------------------------------------------------------------------------------

	static TrialManager manager(GameTestHelper helper) {
		return TrialManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the trial manager is not running"));
	}

	static TrialDefinition wing(GameTestHelper helper) {
		return ContentManager.TRIAL.get(WING).orElseThrow(() -> helper.assertionException("trial " + WING + " is not loaded"));
	}

	static Round start(GameTestHelper helper, List<ServerPlayer> players, RoundOptions options) {
		return start(helper, WING, players, options);
	}

	static Round start(GameTestHelper helper, Identifier trial, List<ServerPlayer> players, RoundOptions options) {
		try {
			return manager(helper).start(trial, players, options);
		} catch (TrialException e) {
			throw helper.assertionException("cannot start " + trial + ": " + e.getMessage());
		}
	}

	static InteractionManager interactions(GameTestHelper helper) {
		return InteractionManager.get(helper.getLevel().getServer()).orElseThrow(() -> helper.assertionException("the interaction manager is not running"));
	}

	static Participant participant(Round round, ServerPlayer player) {
		return round.participant(player.getUUID()).orElseThrow(() -> new IllegalStateException(player.getName().getString() + " is not in " + round));
	}

	static BlockPos object(Round round, String id) {
		return round.object(id).orElseThrow(() -> new IllegalStateException("no object " + id + " in " + round)).pos();
	}

	/** Whether the lamp object of the round is lit. */
	static boolean lit(Round round, String object) {
		BlockState state = round.level().getBlockState(object(round, object));
		return state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT);
	}

	/**
	 * v0.8.0: the lamps of the map that do not burn, by their cells on it. With every section of the power on there is none
	 * (the corridors of the foundry stayed dark in v0.7.0: their lamps hung a block over the objects the power switches).
	 */
	static List<BlockPos> darkLamps(Round round) {
		List<BlockPos> dark = new ArrayList<>();

		for (int y = 0; y < round.map().sizeY(); y++) {
			for (int z = 0; z < round.map().sizeZ(); z++) {
				for (int x = 0; x < round.map().sizeX(); x++) {
					BlockPos cell = new BlockPos(x, y, z);

					if (round.map().getState(x, y, z).is(PolnochBlocks.LAMP)) {
						BlockState state = round.level().getBlockState(round.toWorld(cell));

						if (!state.hasProperty(BlockStateProperties.LIT) || !state.getValue(BlockStateProperties.LIT)) {
							dark.add(cell);
						}
					}
				}
			}
		}

		return dark;
	}

	static void place(ServerPlayer player, Vec3 pos) {
		player.snapTo(pos.x, pos.y, pos.z, player.getYRot(), 0.0F);
		player.setOnGround(true);
	}

	/** Puts a player on the floor of the map cell (x, y, z). */
	static void stand(ServerPlayer player, Round round, int x, int y, int z) {
		place(player, Vec3.atBottomCenterOf(round.toWorld(new BlockPos(x, y, z))));
	}

	static String key(Component component) {
		return component.getContents() instanceof TranslatableContents translatable ? translatable.getKey() : component.getString();
	}

	private static void assertOrderlies(GameTestHelper helper, Round round, TrialDefinition wing, int expected) {
		List<EnemyBrain> brains = round.enemies().brains();
		helper.assertValueEqual(brains.size(), expected, "orderlies of " + round);

		for (int i = 0; i < expected; i++) {
			List<BlockPos> route = round.map().route(wing.enemies().get(i).route()).orElseThrow();
			EnemyBrain brain = brains.get(i);
			helper.assertValueEqual(brain.route().size(), route.size(), "the route " + wing.enemies().get(i).route() + " of orderly " + i);
			Vec3 first = Vec3.atBottomCenterOf(round.toWorld(route.getFirst()));
			helper.assertTrue(brain.mob().position().distanceTo(first) < 1.0, "orderly " + i + " starts at the first point of its route, is at "
					+ brain.mob().position());
		}

		// Nobody starts next to the players.
		for (ServerPlayer player : round.playersInPlay()) {
			for (EnemyBrain brain : brains) {
				helper.assertTrue(brain.mob().distanceTo(player) > 12.0, "an orderly starts " + brain.mob().distanceTo(player) + " blocks from a player");
			}
		}
	}
}
