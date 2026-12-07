package dev.polnoch.command;

import java.util.List;
import java.util.Locale;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.LightField;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.TrialException;

/**
 * {@code /polnoch light ...} — light sources of a round's light field (stage 22, operators): the test spotlight.
 *
 * <pre>
 * spot [level] [range] [angle] [round]   a spotlight where you stand, at your eyes, shining where you look
 *                                        (by default light 15, 24 blocks, a cone of 30°)
 * point [level] [range] [round]          a point of light at your eyes (light 15, one less per block, 15 blocks)
 * list [round]                           the sources of the round
 * clear [round]                          removes them all
 * </pre>
 *
 * Works on the given round, else on your round, else on the only round of the server. Without a player (the console,
 * {@code execute}) the source stands at the position and rotation of the command.
 */
public final class LightCommand {
	static final int LEVEL = 15;
	static final double SPOT_RANGE = 24.0;
	static final double SPOT_ANGLE = 30.0;
	static final double POINT_RANGE = 15.0;

	private LightCommand() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("light")
				.requires(TrialCommand.admin())
				.then(Commands.literal("spot")
						.executes(context -> spot(context, LEVEL, SPOT_RANGE, SPOT_ANGLE, null))
						.then(Commands.argument("level", IntegerArgumentType.integer(1, LightField.FULL))
								.executes(context -> spot(context, level(context), SPOT_RANGE, SPOT_ANGLE, null))
								.then(Commands.argument("range", DoubleArgumentType.doubleArg(1.0, 128.0))
										.executes(context -> spot(context, level(context), range(context), SPOT_ANGLE, null))
										.then(Commands.argument("angle", DoubleArgumentType.doubleArg(1.0, 180.0))
												.executes(context -> spot(context, level(context), range(context), angle(context), null))
												.then(Commands.argument("round", IntegerArgumentType.integer(1))
														.executes(context -> spot(context, level(context), range(context), angle(context),
																IntegerArgumentType.getInteger(context, "round"))))))))
				.then(Commands.literal("point")
						.executes(context -> point(context, LEVEL, POINT_RANGE, null))
						.then(Commands.argument("level", IntegerArgumentType.integer(1, LightField.FULL))
								.executes(context -> point(context, level(context), POINT_RANGE, null))
								.then(Commands.argument("range", DoubleArgumentType.doubleArg(1.0, 128.0))
										.executes(context -> point(context, level(context), range(context), null))
										.then(Commands.argument("round", IntegerArgumentType.integer(1))
												.executes(context -> point(context, level(context), range(context),
														IntegerArgumentType.getInteger(context, "round")))))))
				.then(Commands.literal("list")
						.executes(context -> list(context, null))
						.then(Commands.argument("round", IntegerArgumentType.integer(1))
								.executes(context -> list(context, IntegerArgumentType.getInteger(context, "round")))))
				.then(Commands.literal("clear")
						.executes(context -> clear(context, null))
						.then(Commands.argument("round", IntegerArgumentType.integer(1))
								.executes(context -> clear(context, IntegerArgumentType.getInteger(context, "round")))));
	}

	private static int level(CommandContext<CommandSourceStack> context) {
		return IntegerArgumentType.getInteger(context, "level");
	}

	private static double range(CommandContext<CommandSourceStack> context) {
		return DoubleArgumentType.getDouble(context, "range");
	}

	private static double angle(CommandContext<CommandSourceStack> context) {
		return DoubleArgumentType.getDouble(context, "angle");
	}

	private static int spot(CommandContext<CommandSourceStack> context, int level, double range, double angle, Integer roundId) {
		CommandSourceStack source = context.getSource();

		try {
			Round round = TrialCommand.resolve(context, roundId);
			LightField.Source spot = round.light().addCone(eye(source), look(source), angle / 2.0, range, level);
			source.sendSuccess(() -> Component.translatable("commands.polnoch.light.spot", spot.id(), level, format(range), format(angle), round.id(),
					position(spot.pos())), true);
			return spot.id();
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int point(CommandContext<CommandSourceStack> context, int level, double range, Integer roundId) {
		CommandSourceStack source = context.getSource();

		try {
			Round round = TrialCommand.resolve(context, roundId);
			LightField.Source point = round.light().addPoint(eye(source), level, range);
			source.sendSuccess(() -> Component.translatable("commands.polnoch.light.point", point.id(), level, format(range), round.id(),
					position(point.pos())), true);
			return point.id();
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int list(CommandContext<CommandSourceStack> context, Integer roundId) {
		CommandSourceStack source = context.getSource();

		try {
			Round round = TrialCommand.resolve(context, roundId);
			List<LightField.Source> sources = round.light().sources();
			source.sendSuccess(() -> Component.translatable("commands.polnoch.light.list.header", round.id(), sources.size()), false);

			for (LightField.Source light : sources) {
				source.sendSuccess(() -> Component.translatable("commands.polnoch.light.list.line", light.id(),
						Component.translatable("commands.polnoch.light.kind." + light.kind().id()), light.level(), format(light.range()),
						format(light.halfAngle() * 2.0), position(light.pos())), false);
			}

			return sources.size();
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int clear(CommandContext<CommandSourceStack> context, Integer roundId) {
		CommandSourceStack source = context.getSource();

		try {
			Round round = TrialCommand.resolve(context, roundId);
			int count = round.light().sources().size();
			round.light().clear();
			source.sendSuccess(() -> Component.translatable("commands.polnoch.light.cleared", count, round.id()), true);
			return count;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	/** Where the light comes from: the eyes of the player, or the position of the command. */
	private static Vec3 eye(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		return player != null ? player.getEyePosition() : source.getPosition();
	}

	/** Where it shines: where the player looks (their rotation, not the head's), or the rotation of the command. */
	private static Vec3 look(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();

		if (player != null) {
			return Vec3.directionFromRotation(player.getXRot(), player.getYRot());
		}

		Vec2 rotation = source.getRotation();
		return Vec3.directionFromRotation(rotation.x, rotation.y);
	}

	private static String format(double value) {
		return String.format(Locale.ROOT, "%.1f", value);
	}

	private static String position(Vec3 pos) {
		return String.format(Locale.ROOT, "%.1f %.1f %.1f", pos.x, pos.y, pos.z);
	}
}
