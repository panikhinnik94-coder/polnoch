package dev.polnoch.command;

import java.util.Optional;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.data.ContentManager;
import dev.polnoch.gear.Gear;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.TrialManager;

/**
 * {@code /polnoch gear} — the gear of a player in a round, for debugging and tests (stage 5; operators):
 *
 * <pre>
 * battery &lt;player&gt; &lt;percent&gt;          sets the battery of the night vision device
 * night_vision &lt;player&gt; on|off        switches the device
 * module &lt;player&gt; &lt;module&gt; [level]   gives a module (all its charges ready)
 * recharge &lt;player&gt;                   every charge of the module back at once
 * cloud &lt;player&gt; &lt;seconds&gt;          clouds the player (as the gas does)
 * </pre>
 */
public final class GearCommand {
	private static final SuggestionProvider<CommandSourceStack> MODULES = (context, builder) ->
			SharedSuggestionProvider.suggest(ContentManager.MODULE.entries().keySet().stream().map(Identifier::toString), builder);

	private GearCommand() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("gear")
				.requires(TrialCommand.admin())
				.then(Commands.literal("battery")
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("percent", DoubleArgumentType.doubleArg(0, 100))
										.executes(context -> withGear(context, (player, gear) -> {
											gear.setBattery(player, DoubleArgumentType.getDouble(context, "percent") / 100.0);
											return Component.translatable("commands.polnoch.gear.battery", player.getName(), (int) Math.round(gear.battery() * 100));
										})))))
				.then(Commands.literal("night_vision")
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.literal("on").executes(context -> nightVision(context, true)))
								.then(Commands.literal("off").executes(context -> nightVision(context, false)))))
				.then(Commands.literal("module")
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("module", IdentifierArgument.id()).suggests(MODULES)
										.executes(context -> module(context, 0))
										.then(Commands.argument("level", IntegerArgumentType.integer(0, 3))
												.executes(context -> module(context, IntegerArgumentType.getInteger(context, "level")))))))
				.then(Commands.literal("recharge")
						.then(Commands.argument("player", EntityArgument.player())
								.executes(context -> withGear(context, (player, gear) -> {
									gear.resetCooldown(player);
									return Component.translatable("commands.polnoch.gear.recharged", player.getName());
								}))))
				.then(Commands.literal("cloud")
						.then(Commands.argument("player", EntityArgument.player())
								.then(Commands.argument("seconds", DoubleArgumentType.doubleArg(0.05, 120))
										.executes(context -> {
											ServerPlayer player = EntityArgument.getPlayer(context, "player");
											Optional<Round> round = round(context, player);

											if (round.isEmpty()) {
												return 0;
											}

											round.get().gear().cloud(player, DoubleArgumentType.getDouble(context, "seconds"));
											context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.gear.clouded", player.getName()), true);
											return 1;
										}))));
	}

	private static int nightVision(CommandContext<CommandSourceStack> context, boolean on) throws CommandSyntaxException {
		return withGear(context, (player, gear) -> {
			gear.setNightVision(player, on);
			return Component.translatable(gear.nightVision() ? "commands.polnoch.gear.night_vision_on" : "commands.polnoch.gear.night_vision_off",
					player.getName());
		});
	}

	private static int module(CommandContext<CommandSourceStack> context, int level) throws CommandSyntaxException {
		Identifier id = TrialCommand.trialId(IdentifierArgument.getId(context, "module"));

		if (ContentManager.MODULE.get(id).isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.gear.unknown_module", id.toString()));
			return 0;
		}

		return withGear(context, (player, gear) -> {
			gear.setModule(player, Optional.of(id), level);
			return Component.translatable("commands.polnoch.gear.module", player.getName(), id.toString(), level);
		});
	}

	/** What a gear subcommand does to a player's gear; its answer. */
	@FunctionalInterface
	private interface GearAction {
		Component apply(ServerPlayer player, Gear gear) throws CommandSyntaxException;
	}

	private static int withGear(CommandContext<CommandSourceStack> context, GearAction action) throws CommandSyntaxException {
		ServerPlayer player = EntityArgument.getPlayer(context, "player");
		Optional<Round> round = round(context, player);

		if (round.isEmpty()) {
			return 0;
		}

		Optional<Participant> participant = round.get().participant(player.getUUID()).filter(found -> found.gear().attached());

		if (participant.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_inside", player.getName()));
			return 0;
		}

		Component answer = action.apply(player, participant.get().gear());
		context.getSource().sendSuccess(() -> answer, true);
		return 1;
	}

	private static Optional<Round> round(CommandContext<CommandSourceStack> context, ServerPlayer player) {
		Optional<Round> round = TrialManager.get(context.getSource().getServer()).flatMap(manager -> manager.roundOf(player.getUUID()));

		if (round.isEmpty()) {
			context.getSource().sendFailure(Component.translatable("commands.polnoch.trial.not_inside", player.getName()));
		}

		return round;
	}
}
