package dev.polnoch.command;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Predicate;
import java.util.stream.Stream;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.objective.StageRuntime;
import dev.polnoch.objective.TaskRuntime;
import dev.polnoch.player.HabitDefinition;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.stealth.Noise;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.DifficultyDefinition;
import dev.polnoch.trial.Lobby;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOptions;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;

/**
 * {@code /polnoch trial ...} — rounds of trials.
 *
 * <pre>
 * start &lt;trial&gt; [players] [seed] [no_enemies]   start a round (operators); players default to yourself;
 *                                   no_enemies: without the trial's enemies (debugging other systems)
 * join [round]                      join a gathering round
 * spectate &lt;round&gt;                 watch a round
 * leave                             leave your round and go home with your things
 * list | status [round]             what is running
 * skip | stop [round]               shorten the current state / end the round (operators)
 * complete &lt;task&gt; | next_stage | finish [round]   complete objectives (operators, debug)
 * role &lt;player&gt; &lt;role&gt;             set a player's role (operators, debug); health roles set the health
 * habit &lt;player&gt; &lt;habit&gt; [on|off]   give or take a habit (operators, debug until stage 5)
 * voice &lt;player&gt; &lt;loudness&gt;          the player's voice as a noise, loudness 0–1 (operators, until stage 10)
 * </pre>
 */
public final class TrialCommand {
	private static final SuggestionProvider<CommandSourceStack> TRIALS = (context, builder) ->
			SharedSuggestionProvider.suggest(ContentManager.TRIAL.entries().keySet().stream().map(Identifier::toString), builder);
	private static final SuggestionProvider<CommandSourceStack> ROUNDS = (context, builder) ->
			SharedSuggestionProvider.suggest(manager(context).map(m -> m.rounds().stream().map(round -> Integer.toString(round.id())))
					.orElse(Stream.empty()), builder);
	private static final SuggestionProvider<CommandSourceStack> TASKS = (context, builder) ->
			SharedSuggestionProvider.suggest(manager(context).map(m -> m.rounds().stream()
					.flatMap(round -> round.objectives().tasks().stream())
					.filter(task -> !task.isDone())
					.map(TaskRuntime::id)).orElse(Stream.empty()).distinct(), builder);
	private static final SuggestionProvider<CommandSourceStack> ROLES = (context, builder) ->
			SharedSuggestionProvider.suggest(PlayerRole.ids(), builder);
	private static final SuggestionProvider<CommandSourceStack> DIFFICULTIES = (context, builder) ->
			SharedSuggestionProvider.suggest(Lobby.difficulties().stream().map(Identifier::toString), builder);
	private static final SuggestionProvider<CommandSourceStack> HABITS = (context, builder) ->
			SharedSuggestionProvider.suggest(habitIds(), builder);

	private TrialCommand() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("trial")
				.then(Commands.literal("start")
						.requires(admin())
						.then(Commands.argument("trial", IdentifierArgument.id()).suggests(TRIALS)
								.executes(context -> start(context, null, OptionalLong.empty(), true))
								.then(Commands.argument("players", EntityArgument.players())
										.executes(context -> start(context, EntityArgument.getPlayers(context, "players"), OptionalLong.empty(), true))
										.then(Commands.argument("seed", LongArgumentType.longArg())
												.executes(context -> start(context, EntityArgument.getPlayers(context, "players"),
														OptionalLong.of(LongArgumentType.getLong(context, "seed")), true))
												.then(Commands.literal("no_enemies")
														.executes(context -> start(context, EntityArgument.getPlayers(context, "players"),
																OptionalLong.of(LongArgumentType.getLong(context, "seed")), false)))
												.then(Commands.argument("difficulty", IdentifierArgument.id()).suggests(DIFFICULTIES)
														.executes(context -> start(context, EntityArgument.getPlayers(context, "players"),
																OptionalLong.of(LongArgumentType.getLong(context, "seed")), true,
																difficultyId(IdentifierArgument.getId(context, "difficulty")))))))))
				.then(Commands.literal("difficulty")
						.requires(admin())
						.then(Commands.argument("difficulty", IdentifierArgument.id()).suggests(DIFFICULTIES)
								.executes(context -> difficulty(context, null))
								.then(Commands.argument("round", IntegerArgumentType.integer(1)).suggests(ROUNDS)
										.executes(context -> difficulty(context, IntegerArgumentType.getInteger(context, "round"))))))
				.then(Commands.literal("join")
						.executes(context -> join(context, null))
						.then(Commands.argument("round", IntegerArgumentType.integer(1)).suggests(ROUNDS)
								.executes(context -> join(context, IntegerArgumentType.getInteger(context, "round")))))
				.then(Commands.literal("spectate")
						.then(Commands.argument("round", IntegerArgumentType.integer(1)).suggests(ROUNDS)
								.executes(context -> spectate(context, IntegerArgumentType.getInteger(context, "round")))))
				.then(Commands.literal("leave")
						.executes(TrialCommand::leave))
				.then(Commands.literal("loadout")
						.executes(TrialCommand::loadout))
				.then(Commands.literal("list")
						.executes(TrialCommand::list))
				.then(roundCommand("status", false, TrialCommand::status))
				.then(roundCommand("skip", true, TrialCommand::skip))
				.then(roundCommand("stop", true, TrialCommand::stop))
				.then(roundCommand("next_stage", true, TrialCommand::nextStage))
				.then(roundCommand("finish", true, TrialCommand::finish))
				.then(Commands.literal("complete")
						.requires(admin())
						.then(Commands.argument("task", StringArgumentType.word()).suggests(TASKS)
								.executes(context -> complete(context, null))
								.then(Commands.argument("round", IntegerArgumentType.integer(1)).suggests(ROUNDS)
										.executes(context -> complete(context, IntegerArgumentType.getInteger(context, "round"))))))
				.then(Commands.literal("role")
						.requires(admin())
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("role", StringArgumentType.word()).suggests(ROLES)
										.executes(TrialCommand::role))))
				.then(Commands.literal("habit")
						.requires(admin())
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("habit", StringArgumentType.word()).suggests(HABITS)
										.executes(context -> habit(context, true))
										.then(Commands.literal("on").executes(context -> habit(context, true)))
										.then(Commands.literal("off").executes(context -> habit(context, false))))))
				.then(Commands.literal("voice")
						.requires(admin())
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("loudness", DoubleArgumentType.doubleArg(0.0, 1.0))
										.executes(TrialCommand::voice))));
	}

	/**
	 * {@code voice <player> <loudness>}: the player's voice as a noise of the round, as Simple Voice Chat will make it at
	 * stage 10 (loudness 0–1 → {@code noise_radius.voice_min}–{@code voice_max}).
	 */
	private static int voice(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, "player");
		double loudness = DoubleArgumentType.getDouble(context, "loudness");
		Optional<Round> round = manager(context).flatMap(m -> m.roundOf(player.getUUID()));

		if (round.isEmpty() || round.get().participant(player.getUUID()).map(p -> !p.inside() || !p.role().inPlay()).orElse(true)) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_inside", player.getName()));
			return 0;
		}

		Noise noise = round.get().senses().voice(player, loudness);
		round.get().flush();
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.voice", player.getName(),
				String.format(Locale.ROOT, "%.1f", noise.radius())), true);
		return 1;
	}

	static Predicate<CommandSourceStack> admin() {
		return PermissionPredicates.require(PolnochCommand.ADMIN_PERMISSION, PermissionLevel.GAMEMASTERS);
	}

	/** {@code name [round]}: a subcommand that works on a round (yours, the only one, or the given number). */
	private static LiteralArgumentBuilder<CommandSourceStack> roundCommand(String name, boolean adminOnly, RoundAction action) {
		LiteralArgumentBuilder<CommandSourceStack> literal = Commands.literal(name);

		if (adminOnly) {
			literal.requires(admin());
		}

		return literal
				.executes(context -> run(context, null, action))
				.then(Commands.argument("round", IntegerArgumentType.integer(1)).suggests(ROUNDS)
						.executes(context -> run(context, IntegerArgumentType.getInteger(context, "round"), action)));
	}

	@FunctionalInterface
	private interface RoundAction {
		int run(CommandContext<CommandSourceStack> context, Round round) throws CommandSyntaxException;
	}

	private static int run(CommandContext<CommandSourceStack> context, Integer roundId, RoundAction action) throws CommandSyntaxException {
		try {
			return action.run(context, resolve(context, roundId));
		} catch (TrialException e) {
			context.getSource().sendFailure(e.component());
			return 0;
		}
	}

	private static Optional<TrialManager> manager(CommandContext<CommandSourceStack> context) {
		return TrialManager.get(context.getSource().getServer());
	}

	private static TrialManager requireManager(CommandContext<CommandSourceStack> context) throws TrialException {
		return manager(context).orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.trial.not_ready")));
	}

	/** {@code /polnoch trial difficulty <difficulty> [round]}: the difficulty of a round that still gathers its players (stage 7). */
	private static int difficulty(CommandContext<CommandSourceStack> context, Integer roundId) {
		Identifier difficulty = difficultyId(IdentifierArgument.getId(context, "difficulty"));

		try {
			Round round = resolve(context, roundId);
			round.setDifficulty(difficulty);
			context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.difficulty.set", round.id(),
					Component.translatable(round.difficulty().name())), true);
			return round.id();
		} catch (TrialException e) {
			context.getSource().sendFailure(e.component());
			return 0;
		}
	}

	/** The round a command is about: by number, else the player's own, else the only one. */
	static Round resolve(CommandContext<CommandSourceStack> context, Integer roundId) throws TrialException {
		TrialManager manager = requireManager(context);

		if (roundId != null) {
			return manager.round(roundId)
					.orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.trial.no_round", roundId.toString())));
		}

		ServerPlayer player = context.getSource().getPlayer();

		if (player != null) {
			Optional<Round> own = manager.roundOf(player.getUUID());

			if (own.isPresent()) {
				return own.get();
			}
		}

		Collection<Round> rounds = manager.rounds();

		if (rounds.size() == 1) {
			return rounds.iterator().next();
		}

		throw new TrialException(Component.translatable(rounds.isEmpty() ? "commands.polnoch.trial.none_running" : "commands.polnoch.trial.which_round"));
	}

	private static int start(CommandContext<CommandSourceStack> context, Collection<ServerPlayer> players, OptionalLong seed, boolean enemies)
			throws CommandSyntaxException {
		return start(context, players, seed, enemies, DifficultyDefinition.NORMAL);
	}

	private static int start(CommandContext<CommandSourceStack> context, Collection<ServerPlayer> players, OptionalLong seed, boolean enemies,
			Identifier difficulty) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		Collection<ServerPlayer> group = players != null ? players : List.of(source.getPlayerOrException());
		Identifier trial = trialId(IdentifierArgument.getId(context, "trial"));

		if (ContentManager.DIFFICULTY.get(difficulty).isEmpty() && !difficulty.equals(DifficultyDefinition.NORMAL)) {
			source.sendFailure(Component.translatable("commands.polnoch.trial.difficulty.unknown", difficulty.toString()));
			return 0;
		}

		try {
			Round round = requireManager(context).start(trial, group, new RoundOptions(seed, false, enemies).withDifficulty(difficulty));
			source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.started", round.trialName(), round.id(), group.size(),
					Long.toString(round.seed())), true);
			return round.id();
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	/**
	 * {@code polygon_0} means {@code polnoch:polygon_0}: an id typed without a namespace reads as {@code minecraft:},
	 * and trials never live there.
	 */
	static Identifier trialId(Identifier typed) {
		if (typed.getNamespace().equals("minecraft") && ContentManager.TRIAL.get(typed).isEmpty()) {
			return Polnoch.id(typed.getPath());
		}

		return typed;
	}

	/** {@code hard} means {@code polnoch:hard}, as a trial's id does ({@link #trialId}). */
	public static Identifier difficultyId(Identifier typed) {
		if (typed.getNamespace().equals("minecraft") && ContentManager.DIFFICULTY.get(typed).isEmpty()) {
			return Polnoch.id(typed.getPath());
		}

		return typed;
	}

	private static int join(CommandContext<CommandSourceStack> context, Integer roundId) throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();

		try {
			Round round = requireManager(context).join(player, roundId);
			context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.joined", round.trialName(), round.id()), false);
			return 1;
		} catch (TrialException e) {
			context.getSource().sendFailure(e.component());
			return 0;
		}
	}

	private static int spectate(CommandContext<CommandSourceStack> context, int roundId) throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();

		try {
			Round round = requireManager(context).spectate(player, roundId);
			context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.spectating", round.trialName(), round.id()), false);
			return 1;
		} catch (TrialException e) {
			context.getSource().sendFailure(e.component());
			return 0;
		}
	}

	private static int leave(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();

		try {
			requireManager(context).leave(player);
			return 1;
		} catch (TrialException e) {
			context.getSource().sendFailure(e.component());
			return 0;
		}
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		Optional<TrialManager> manager = manager(context);

		if (manager.isEmpty()) {
			source.sendFailure(Component.translatable("commands.polnoch.trial.not_ready"));
			return 0;
		}

		Collection<Round> rounds = manager.get().rounds();
		int free = manager.get().instances().free();

		if (rounds.isEmpty()) {
			source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.list.empty", free), false);
			return 0;
		}

		source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.list.header", rounds.size(), free), false);

		for (Round round : rounds) {
			String instance = round.instance().map(Object::toString).orElse("—");
			source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.list.entry", round.id(), round.trialName(),
					Component.translatable(round.state().langKey()), round.playersCount(), instance), false);
		}

		return rounds.size();
	}

	private static int status(CommandContext<CommandSourceStack> context, Round round) {
		CommandSourceStack source = context.getSource();
		int seconds = round.state() == RoundState.PLAYING ? Math.max(0, (round.timeLimitTicks() - round.playTicks()) / 20) : 0;
		source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.status.header", round.id(), round.trialName(),
				Component.translatable(round.state().langKey()), String.format("%d:%02d", seconds / 60, seconds % 60)).withStyle(ChatFormatting.GOLD), false);

		Optional<StageRuntime> stage = round.objectives().currentStage();

		if (stage.isPresent() && round.state().ordinal() >= RoundState.PLAYING.ordinal()) {
			StageRuntime current = stage.get();
			source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.status.stage", current.index() + 1,
					round.definition().stages().size(), Component.translatable(current.definition().title())), false);

			for (TaskRuntime task : current.tasks()) {
				String mark = task.isDone() ? "✔" : task.status() == TaskRuntime.Status.LOCKED ? "○" : "•";
				source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.status.task", mark,
						Component.translatable(task.definition().title()), task.id(), task.progress(), task.target()), false);
			}
		}

		MutableComponent players = Component.empty();
		boolean first = true;

		for (Participant participant : round.participants()) {
			if (!first) {
				players.append(", ");
			}

			first = false;
			players.append(Component.translatable(participant.connected() ? "commands.polnoch.trial.status.player" : "commands.polnoch.trial.status.player_away",
					participant.name(), Component.translatable(participant.role().langKey())));
		}

		source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.status.players", players), false);
		source.sendSuccess(() -> Component.translatable("commands.polnoch.trial.status.seed", Long.toString(round.seed())), false);
		return round.id();
	}

	private static int skip(CommandContext<CommandSourceStack> context, Round round) {
		round.skip();
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.skipped", round.id(),
				Component.translatable(round.state().langKey())), true);
		return 1;
	}

	private static int stop(CommandContext<CommandSourceStack> context, Round round) {
		round.finish(RoundOutcome.ABORTED);
		round.skip();
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.stopped", round.id()), true);
		return 1;
	}

	private static int nextStage(CommandContext<CommandSourceStack> context, Round round) {
		int completed = round.objectives().completeCurrentStage();
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.stage_completed", round.id(), completed), true);
		return completed;
	}

	private static int finish(CommandContext<CommandSourceStack> context, Round round) {
		int completed = round.objectives().completeAll();
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.finished", round.id(), completed), true);
		return completed;
	}

	private static int complete(CommandContext<CommandSourceStack> context, Integer roundId) throws CommandSyntaxException {
		String task = StringArgumentType.getString(context, "task");
		return run(context, roundId, (ctx, round) -> {
			if (round.objectives().completeTask(task)) {
				ctx.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.completed", task, round.id()), true);
				return 1;
			}

			ctx.getSource().sendFailure(Component.translatable("commands.polnoch.trial.cannot_complete", task, round.id()));
			return 0;
		});
	}

	private static int habit(CommandContext<CommandSourceStack> context, boolean on) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, "player");
		String habitId = StringArgumentType.getString(context, "habit");
		Identifier id = habitId.contains(":") ? Identifier.tryParse(habitId) : Polnoch.id(habitId);
		Optional<HabitDefinition> habit = id == null ? Optional.empty() : ContentManager.HABIT.get(id);

		if (habit.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.unknown_habit", habitId, String.join(", ", habitIds())));
			return 0;
		}

		Optional<Participant> participant = manager(context).flatMap(m -> m.roundOf(player.getUUID())).flatMap(r -> r.participant(player.getUUID()));

		if (participant.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_inside", player.getName()));
			return 0;
		}

		participant.get().body().setHabit(player, id, on);
		context.getSource().sendSuccess(() -> Component.translatable(on ? "commands.polnoch.trial.habit_on" : "commands.polnoch.trial.habit_off",
				player.getName(), Component.translatable(habit.get().name())), true);
		return 1;
	}

	/** Opens the loadout screen of the player's round (stage 5): before the round starts playing. */
	private static int loadout(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();
		Optional<Round> round = manager(context).flatMap(m -> m.roundOf(player.getUUID()));
		Optional<Participant> participant = round.flatMap(r -> r.participant(player.getUUID()));

		if (round.isEmpty() || participant.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_in_round"));
			return 0;
		}

		if (round.get().state().ordinal() >= RoundState.PLAYING.ordinal()) {
			context.getSource().sendFailure(Component.translatable("message.polnoch.loadout.too_late"));
			return 0;
		}

		PolnochNetwork.send(player, round.get().gear().loadoutScreen(participant.get()));
		return 1;
	}

	/** Habits by the path of their id (the mod's own) or the whole id (a data pack's). */
	private static List<String> habitIds() {
		return ContentManager.HABIT.entries().keySet().stream()
				.map(id -> id.getNamespace().equals(Polnoch.MOD_ID) ? id.getPath() : id.toString())
				.toList();
	}

	private static int role(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, "player");
		String roleId = StringArgumentType.getString(context, "role");
		Optional<PlayerRole> role = PlayerRole.byId(roleId);

		if (role.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.unknown_role", roleId, String.join(", ", PlayerRole.ids())));
			return 0;
		}

		Optional<Round> round = manager(context).flatMap(m -> m.roundOf(player.getUUID()));

		if (round.isEmpty() || round.get().participant(player.getUUID()).map(p -> !p.inside()).orElse(true)) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_inside", player.getName()));
			return 0;
		}

		round.get().setRoleFromCommand(player, role.get());
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.trial.role_set", player.getName(),
				Component.translatable(role.get().langKey())), true);
		return 1;
	}
}
