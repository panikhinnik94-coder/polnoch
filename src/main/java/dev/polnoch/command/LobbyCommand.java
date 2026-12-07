package dev.polnoch.command;

import java.util.Optional;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.data.ContentManager;
import dev.polnoch.net.LobbyRequestPayload;
import dev.polnoch.trial.Lobby;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.TrialManager;

/**
 * {@code /polnoch lobby ...} — the lobby of trials from the chat (stage 6). The lobby screen (key J) does the same.
 *
 * <pre>
 * lobby                  show the lobby screen
 * lobby create &lt;trial&gt;   make a room for a trial and become its host
 * lobby join &lt;round&gt;     enter a room
 * lobby ready            press or release «Готов»
 * lobby start            the host starts the round
 * lobby leave            leave the room
 * </pre>
 */
public final class LobbyCommand {
	private static final SuggestionProvider<CommandSourceStack> TRIALS = (context, builder) ->
			SharedSuggestionProvider.suggest(ContentManager.TRIAL.entries().keySet().stream().map(Identifier::toString), builder);
	private static final SuggestionProvider<CommandSourceStack> ROOMS = (context, builder) ->
			SharedSuggestionProvider.suggest(TrialManager.get(context.getSource().getServer()).stream()
					.flatMap(manager -> manager.rounds().stream()).filter(Round::gathering).map(round -> Integer.toString(round.id())), builder);

	private LobbyCommand() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("lobby")
				.executes(context -> run(context, LobbyRequestPayload.Action.OPEN, "", true))
				.then(Commands.literal("create")
						.then(Commands.argument("trial", IdentifierArgument.id()).suggests(TRIALS)
								.executes(context -> run(context, LobbyRequestPayload.Action.CREATE,
										TrialCommand.trialId(IdentifierArgument.getId(context, "trial")).toString(), true))))
				.then(Commands.literal("join")
						.then(Commands.argument("round", IntegerArgumentType.integer(1)).suggests(ROOMS)
								.executes(context -> run(context, LobbyRequestPayload.Action.JOIN,
										Integer.toString(IntegerArgumentType.getInteger(context, "round")), true))))
				.then(Commands.literal("ready")
						.executes(context -> run(context, LobbyRequestPayload.Action.READY, "", false)))
				.then(Commands.literal("start")
						.executes(context -> run(context, LobbyRequestPayload.Action.START, "", false)))
				.then(Commands.literal("leave")
						.executes(context -> run(context, LobbyRequestPayload.Action.LEAVE, "", false)));
	}

	private static int run(CommandContext<CommandSourceStack> context, LobbyRequestPayload.Action action, String argument, boolean open)
			throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();
		Optional<TrialManager> manager = TrialManager.get(context.getSource().getServer());

		if (manager.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_ready"));
			return 0;
		}

		Optional<Component> refusal = Lobby.handle(manager.get(), player, action, argument, open);

		if (refusal.isPresent()) {
			context.getSource().sendFailure(refusal.get());
			return 0;
		}

		return 1;
	}
}
