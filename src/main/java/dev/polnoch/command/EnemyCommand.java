package dev.polnoch.command;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.data.ContentManager;
import dev.polnoch.enemy.EnemyBrain;
import dev.polnoch.enemy.EnemyDefinition;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.enemy.model.AnimationSet;
import dev.polnoch.enemy.model.EntityModels;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundState;
import dev.polnoch.trial.TrialException;

/**
 * {@code /polnoch enemy ...} — enemies of a round (stage 4, operators):
 *
 * <pre>
 * spawn [type] [route [round]]   an enemy where you stand, facing your way (a post), or on a patrol route of the map
 * list [round]                   the enemies of the round: state, where, whom they hunt
 * clear [round]                  removes every enemy of the round
 * pose targets animation [s]     stage 8: the enemies hold an animation, over and over, or stopped at {@code s} seconds
 *                                ({@code none}: back to what they do) — to look at a model and its moves
 * </pre>
 *
 * Works on the given round, else on your round, else on the only round of the server.
 */
public final class EnemyCommand {
	private static final SuggestionProvider<CommandSourceStack> ENEMIES = (context, builder) ->
			SharedSuggestionProvider.suggest(ContentManager.ENEMY.entries().keySet().stream().map(Identifier::toString), builder);
	private static final String NONE = "none";
	/** Stage 8: every animation any body has, and "none". */
	private static final SuggestionProvider<CommandSourceStack> ANIMATIONS = (context, builder) -> SharedSuggestionProvider.suggest(
			java.util.stream.Stream.concat(java.util.stream.Stream.of(NONE),
					EntityModels.get().animations().values().stream().flatMap(set -> set.clips().keySet().stream())).distinct().sorted(), builder);

	private EnemyCommand() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("enemy")
				.requires(TrialCommand.admin())
				.then(Commands.literal("spawn")
						.executes(context -> spawn(context, EnemyDefinition.ORDERLY, null, null))
						.then(Commands.argument("type", IdentifierArgument.id()).suggests(ENEMIES)
								.executes(context -> spawn(context, type(context), null, null))
								.then(Commands.argument("route", StringArgumentType.word())
										.executes(context -> spawn(context, type(context), StringArgumentType.getString(context, "route"), null))
										.then(Commands.argument("round", IntegerArgumentType.integer(1))
												.executes(context -> spawn(context, type(context), StringArgumentType.getString(context, "route"),
														IntegerArgumentType.getInteger(context, "round")))))))
				.then(Commands.literal("list")
						.executes(context -> list(context, null))
						.then(Commands.argument("round", IntegerArgumentType.integer(1))
								.executes(context -> list(context, IntegerArgumentType.getInteger(context, "round")))))
				.then(Commands.literal("clear")
						.executes(context -> clear(context, null))
						.then(Commands.argument("round", IntegerArgumentType.integer(1))
								.executes(context -> clear(context, IntegerArgumentType.getInteger(context, "round")))))
				.then(Commands.literal("pose")
						.then(Commands.argument("targets", EntityArgument.entities())
								.then(Commands.argument("animation", StringArgumentType.word()).suggests(ANIMATIONS)
										.executes(context -> pose(context, StringArgumentType.getString(context, "animation"), -1.0F))
										.then(Commands.argument("seconds", FloatArgumentType.floatArg(0.0F, 60.0F))
												.executes(context -> pose(context, StringArgumentType.getString(context, "animation"),
														FloatArgumentType.getFloat(context, "seconds")))))));
	}

	/** Stage 8: an enemy holds an animation (or "none" lets it go). */
	private static int pose(CommandContext<CommandSourceStack> context, String animation, float seconds) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		int posed = 0;

		for (Entity entity : EntityArgument.getEntities(context, "targets")) {
			if (!(entity instanceof EnemyEntity enemy)) {
				continue;
			}

			if (NONE.equals(animation)) {
				enemy.setShow("");
				posed++;
				continue;
			}

			Identifier body = PolnochEntities.bodyOf(enemy.getType());
			Optional<AnimationSet> set = EntityModels.get().animationsOf(body);

			if (set.isEmpty() || !set.get().has(animation)) {
				String known = set.map(found -> String.join(", ", found.clips().keySet().stream().sorted().toList())).orElse("");
				source.sendFailure(Component.translatable("commands.polnoch.enemy.pose.unknown", animation, body.toString(), known));
				return 0;
			}

			enemy.setShow(seconds < 0 ? animation : animation + "@" + String.format(Locale.ROOT, "%.3f", seconds));
			posed++;
		}

		if (posed == 0) {
			source.sendFailure(Component.translatable("commands.polnoch.enemy.pose.nobody"));
			return 0;
		}

		int count = posed;
		source.sendSuccess(() -> NONE.equals(animation) ? Component.translatable("commands.polnoch.enemy.pose.cleared", count)
				: Component.translatable("commands.polnoch.enemy.pose.done", count, animation), true);
		return posed;
	}

	private static Identifier type(CommandContext<CommandSourceStack> context) {
		return TrialCommand.trialId(IdentifierArgument.getId(context, "type"));
	}

	private static int spawn(CommandContext<CommandSourceStack> context, Identifier type, String routeName, Integer roundId) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		Round round;

		try {
			round = playing(context, roundId);
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}

		if (ContentManager.ENEMY.get(type).isEmpty()) {
			source.sendFailure(Component.translatable("commands.polnoch.enemy.unknown", type.toString()));
			return 0;
		}

		List<BlockPos> route;
		Vec3 at;
		float yaw;

		if (routeName != null) {
			Optional<List<BlockPos>> points = round.map().route(routeName);

			if (points.isEmpty()) {
				source.sendFailure(Component.translatable("commands.polnoch.enemy.no_route", routeName, String.join(", ", round.map().routes().keySet())));
				return 0;
			}

			route = points.get().stream().map(round::toWorld).toList();
			at = Vec3.atBottomCenterOf(route.getFirst());
			yaw = route.size() > 1 ? EnemyBrain.yawTo(at, Vec3.atBottomCenterOf(route.get(1))) : 0.0F;
		} else {
			ServerPlayer player = source.getPlayerOrException();

			if (player.level() != round.level()) {
				source.sendFailure(Component.translatable("commands.polnoch.enemy.not_here"));
				return 0;
			}

			route = List.of();
			at = player.position();
			yaw = player.getYRot();
		}

		Optional<EnemyBrain> brain = round.enemies().spawn(type, route, at, yaw);

		if (brain.isEmpty()) {
			source.sendFailure(Component.translatable("commands.polnoch.enemy.unknown", type.toString()));
			return 0;
		}

		Component name = Component.translatable(brain.get().definition().name());
		source.sendSuccess(() -> Component.translatable("commands.polnoch.enemy.spawned", name, position(at)), true);
		return 1;
	}

	private static int list(CommandContext<CommandSourceStack> context, Integer roundId) {
		CommandSourceStack source = context.getSource();
		Round round;

		try {
			round = TrialCommand.resolve(context, roundId);
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}

		List<EnemyBrain> brains = round.enemies().brains();

		if (brains.isEmpty()) {
			source.sendSuccess(() -> Component.translatable("commands.polnoch.enemy.list.none", round.id()), false);
			return 0;
		}

		source.sendSuccess(() -> Component.translatable("commands.polnoch.enemy.list.header", round.id(), brains.size(), round.enemies().detections()), false);

		for (EnemyBrain brain : brains) {
			String target = brain.target().flatMap(round::player).map(player -> player.getName().getString()).orElse("—");
			source.sendSuccess(() -> Component.translatable("commands.polnoch.enemy.list.line", brain.mob().getId(), Component.translatable(brain.definition().name()),
					Component.translatable(brain.state().langKey()), position(brain.mob().position()), target), false);
		}

		return brains.size();
	}

	private static int clear(CommandContext<CommandSourceStack> context, Integer roundId) {
		CommandSourceStack source = context.getSource();

		try {
			Round round = TrialCommand.resolve(context, roundId);
			int count = round.enemies().brains().size();
			round.enemies().removeAll();
			source.sendSuccess(() -> Component.translatable("commands.polnoch.enemy.cleared", count, round.id()), true);
			return count;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static Round playing(CommandContext<CommandSourceStack> context, Integer roundId) throws TrialException {
		Round round = TrialCommand.resolve(context, roundId);

		if (round.state() != RoundState.PLAYING) {
			throw new TrialException(Component.translatable("commands.polnoch.enemy.not_playing", round.id()));
		}

		return round;
	}

	private static String position(Vec3 pos) {
		return String.format(Locale.ROOT, "%.1f %.1f %.1f", pos.x, pos.y, pos.z);
	}
}
