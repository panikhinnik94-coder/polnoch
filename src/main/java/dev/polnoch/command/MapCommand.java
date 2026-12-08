package dev.polnoch.command;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.Polnoch;
import dev.polnoch.editor.EditSession;
import dev.polnoch.editor.MapEditor;
import dev.polnoch.editor.MapValidator;
import dev.polnoch.map.MapPackage;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.TrialMaps;
import dev.polnoch.trial.TrialException;

/**
 * {@code /polnoch map ...} — the map editor in the game (stage 12, operators), see {@link MapEditor}.
 *
 * <pre>
 * edit &lt;map&gt;                   opens the map's package in a free pavilion: creative mode, the marker in hand
 * import &lt;name&gt;                 the same with a package exported earlier (polnoch/maps/&lt;name&gt;/ in the game folder)
 * tool point|spawn|remove       what a right click with the marker does: a search point, a spawn, take away
 * tool slot &lt;group&gt;             ... a slot of the objective group (fuse, keycard, record)
 * tool route &lt;name&gt;             ... the next point of the patrol route (a new route if there is none)
 * point|spawn add [x y z]       a search point or a spawn where you stand, or at x y z of the map
 * slot &lt;group&gt; add [x y z]
 * route &lt;name&gt; add [x y z]      the next point of a route; undo takes the last one off, clear the whole route
 * remove [x y z]                the markup point nearest to you (within 1.5 blocks)
 * validate                      checks the markup on the blocks as they stand
 * export [name]                 writes the map as it stands (polnoch/maps/&lt;name&gt;/ in the game folder)
 * leave                         back where you came from, with your things
 * list                          the maps of the mod and the exported packages
 * </pre>
 */
public final class MapCommand {
	/** Problems the validator lists in the chat; the overlay shows them all. */
	static final int PROBLEMS_SHOWN = 12;

	private static final SuggestionProvider<CommandSourceStack> MAPS = (context, builder) ->
			SharedSuggestionProvider.suggest(TrialMaps.ids().stream().map(Identifier::toString), builder);
	private static final SuggestionProvider<CommandSourceStack> EXPORTED = (context, builder) ->
			SharedSuggestionProvider.suggest(MapEditor.exported(), builder);
	private static final SuggestionProvider<CommandSourceStack> GROUPS = (context, builder) ->
			SharedSuggestionProvider.suggest(session(context).map(s -> s.markup().slots().keySet().stream()).orElse(Stream.of("fuse",
					"keycard", "record")), builder);
	private static final SuggestionProvider<CommandSourceStack> ROUTES = (context, builder) ->
			SharedSuggestionProvider.suggest(session(context).map(s -> s.markup().routes().keySet().stream()).orElse(Stream.empty()), builder);

	private MapCommand() {
	}

	public static LiteralArgumentBuilder<CommandSourceStack> build() {
		return Commands.literal("map")
				.requires(TrialCommand.admin())
				.then(Commands.literal("edit")
						.then(Commands.argument("map", IdentifierArgument.id()).suggests(MAPS).executes(MapCommand::edit)))
				.then(Commands.literal("import")
						.then(Commands.argument("name", StringArgumentType.word()).suggests(EXPORTED).executes(MapCommand::importPackage)))
				.then(Commands.literal("tool")
						.then(Commands.literal("point").executes(context -> tool(context, EditSession.Tool.POINT, "")))
						.then(Commands.literal("spawn").executes(context -> tool(context, EditSession.Tool.SPAWN, "")))
						.then(Commands.literal("remove").executes(context -> tool(context, EditSession.Tool.REMOVE, "")))
						.then(Commands.literal("slot").then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
								.executes(context -> tool(context, EditSession.Tool.SLOT, StringArgumentType.getString(context, "group")))))
						.then(Commands.literal("route").then(Commands.argument("route", StringArgumentType.word()).suggests(ROUTES)
								.executes(context -> tool(context, EditSession.Tool.ROUTE, StringArgumentType.getString(context, "route"))))))
				.then(Commands.literal("point").then(at(Commands.literal("add"), context -> put(context, EditSession.Tool.POINT, ""))))
				.then(Commands.literal("spawn").then(at(Commands.literal("add"), context -> put(context, EditSession.Tool.SPAWN, ""))))
				.then(Commands.literal("slot").then(Commands.argument("group", StringArgumentType.word()).suggests(GROUPS)
						.then(at(Commands.literal("add"), context -> put(context, EditSession.Tool.SLOT, StringArgumentType.getString(context, "group"))))))
				.then(Commands.literal("route").then(Commands.argument("route", StringArgumentType.word()).suggests(ROUTES)
						.then(at(Commands.literal("add"), context -> put(context, EditSession.Tool.ROUTE, StringArgumentType.getString(context, "route"))))
						.then(Commands.literal("undo").executes(MapCommand::undo))
						.then(Commands.literal("clear").executes(MapCommand::clear))))
				.then(at(Commands.literal("remove"), context -> put(context, EditSession.Tool.REMOVE, "")))
				.then(Commands.literal("validate").executes(MapCommand::validate))
				.then(Commands.literal("export")
						.executes(context -> export(context, null))
						.then(Commands.argument("name", StringArgumentType.word()).executes(context -> export(context, StringArgumentType.getString(context,
								"name")))))
				.then(Commands.literal("leave").executes(MapCommand::leave))
				.then(Commands.literal("list").executes(MapCommand::list));
	}

	/** {@code <literal> [x y z]}: where you stand, or the given map-relative cell. */
	private static LiteralArgumentBuilder<CommandSourceStack> at(LiteralArgumentBuilder<CommandSourceStack> literal,
			Function<CommandContext<CommandSourceStack>, Integer> action) {
		RequiredArgumentBuilder<CommandSourceStack, Integer> z = Commands.argument("z", IntegerArgumentType.integer()).executes(context -> action.apply(context));
		return literal.executes(context -> action.apply(context))
				.then(Commands.argument("x", IntegerArgumentType.integer()).then(Commands.argument("y", IntegerArgumentType.integer()).then(z)));
	}

	private static Optional<EditSession> session(CommandContext<CommandSourceStack> context) {
		ServerPlayer player = context.getSource().getPlayer();
		return player == null ? Optional.empty() : MapEditor.session(player);
	}

	/** The person's session, or a failure they are told about. */
	private static EditSession require(CommandContext<CommandSourceStack> context) throws TrialException {
		return session(context).filter(EditSession::ready)
				.orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.map.not_editing")));
	}

	private static int edit(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		Identifier typed = IdentifierArgument.getId(context, "map");
		Identifier id = typed.getNamespace().equals("minecraft") && TrialMaps.get(typed).isEmpty() ? Polnoch.id(typed.getPath()) : typed;

		try {
			MapTemplate template = TrialMaps.get(id).orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.map.unknown",
					id.toString(), String.join(", ", TrialMaps.ids().stream().map(Identifier::toString).toList()))));
			MapEditor.open(player, template, false);
			source.sendSuccess(() -> Component.translatable("commands.polnoch.map.opening", id.toString()), true);
			return 1;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int importPackage(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		String name = StringArgumentType.getString(context, "name");
		Path folder = MapEditor.exportFolder(name);

		try {
			MapTemplate template = MapPackage.load(folder);
			MapEditor.open(player, template, false);
			source.sendSuccess(() -> Component.translatable("commands.polnoch.map.imported", template.id().toString(), name), true);
			return 1;
		} catch (IOException e) {
			source.sendFailure(Component.translatable("commands.polnoch.map.import_failed", name, String.valueOf(e.getMessage())));
			return 0;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int tool(CommandContext<CommandSourceStack> context, EditSession.Tool tool, String name) {
		CommandSourceStack source = context.getSource();

		try {
			EditSession session = require(context);
			session.setTool(tool, name);
			source.sendSuccess(() -> Component.translatable("commands.polnoch.map.tool", Component.translatable("commands.polnoch.map.tool." + tool.id()),
					name), false);
			MapEditor.update(source.getPlayer(), session);
			return 1;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	/** Puts (or takes away) markup where the person stands, or at the given map-relative cell. */
	private static int put(CommandContext<CommandSourceStack> context, EditSession.Tool tool, String name) {
		CommandSourceStack source = context.getSource();

		try {
			EditSession session = require(context);
			ServerPlayer player = source.getPlayerOrException();
			BlockPos at = given(context).orElseGet(() -> session.relative(player.blockPosition()));

			if (!session.insideMap(at)) {
				source.sendFailure(Component.translatable("commands.polnoch.map.outside", MapEditor.position(at)));
				return 0;
			}

			Component done = MapEditor.put(player, session, tool, name, at);
			source.sendSuccess(() -> done, false);
			MapEditor.update(player, session);
			return 1;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		} catch (CommandSyntaxException e) {
			source.sendFailure(Component.literal(e.getMessage()));
			return 0;
		}
	}

	private static Optional<BlockPos> given(CommandContext<CommandSourceStack> context) {
		try {
			return Optional.of(new BlockPos(IntegerArgumentType.getInteger(context, "x"), IntegerArgumentType.getInteger(context, "y"),
					IntegerArgumentType.getInteger(context, "z")));
		} catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

	private static int undo(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		String route = StringArgumentType.getString(context, "route");

		try {
			EditSession session = require(context);
			Optional<BlockPos> removed = session.markup().undoRoutePoint(route);
			source.sendSuccess(() -> removed.map(pos -> Component.translatable("commands.polnoch.map.route.undone", route, MapEditor.position(pos)))
					.orElseGet(() -> Component.translatable("commands.polnoch.map.route.none", route)), false);
			MapEditor.update(source.getPlayer(), session);
			return removed.isPresent() ? 1 : 0;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int clear(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		String route = StringArgumentType.getString(context, "route");

		try {
			EditSession session = require(context);
			boolean cleared = session.markup().clearRoute(route);
			source.sendSuccess(() -> Component.translatable(cleared ? "commands.polnoch.map.route.cleared" : "commands.polnoch.map.route.none", route), false);
			MapEditor.update(source.getPlayer(), session);
			return cleared ? 1 : 0;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int validate(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();

		try {
			EditSession session = require(context);
			List<MapValidator.Problem> problems = session.validate();
			MapEditor.update(source.getPlayer(), session);

			if (problems.isEmpty()) {
				source.sendSuccess(() -> Component.translatable("commands.polnoch.map.valid", session.template().id().toString()).withStyle(ChatFormatting.GREEN),
						false);
				return 1;
			}

			source.sendFailure(Component.translatable("commands.polnoch.map.problems", problems.size()));

			for (MapValidator.Problem problem : problems.subList(0, Math.min(PROBLEMS_SHOWN, problems.size()))) {
				source.sendFailure(Component.translatable(problem.key(), problem.name())
						.append(Component.literal(" (" + MapEditor.position(problem.pos()) + ")").withStyle(ChatFormatting.GRAY)));
			}

			return 0;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		}
	}

	private static int export(CommandContext<CommandSourceStack> context, String name) {
		CommandSourceStack source = context.getSource();

		try {
			EditSession session = require(context);
			String folderName = name != null ? name : session.template().id().getPath();
			Path folder = MapEditor.exportFolder(folderName);
			session.export(folder);
			String shown = folder.toAbsolutePath().toString();
			Component path = Component.literal(MapEditor.EXPORTS + "/" + folderName).withStyle(style -> style.withUnderlined(true)
					.withClickEvent(new ClickEvent.CopyToClipboard(shown)).withHoverEvent(new HoverEvent.ShowText(Component.translatable(
							"commands.polnoch.map.exported.hover"))));
			source.sendSuccess(() -> Component.translatable("commands.polnoch.map.exported", session.template().id().toString(), path), true);
			Polnoch.LOGGER.info("Map {} exported to {}", session.template().id(), shown);
			return 1;
		} catch (TrialException e) {
			source.sendFailure(e.component());
			return 0;
		} catch (IOException e) {
			source.sendFailure(Component.translatable("commands.polnoch.map.export_failed", String.valueOf(e.getMessage())));
			Polnoch.LOGGER.warn("Map export failed: {}", e.toString());
			return 0;
		}
	}

	private static int leave(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		boolean left = MapEditor.leave(source.getPlayerOrException());

		if (left) {
			source.sendSuccess(() -> Component.translatable("commands.polnoch.map.left"), false);
		} else {
			source.sendFailure(Component.translatable("commands.polnoch.map.not_editing"));
		}

		return left ? 1 : 0;
	}

	private static int list(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		List<String> maps = TrialMaps.ids().stream().map(Identifier::toString).toList();
		List<String> exported = MapEditor.exported();
		source.sendSuccess(() -> Component.translatable("commands.polnoch.map.list", String.join(", ", maps), exported.isEmpty() ? "—"
				: String.join(", ", exported)), false);
		return maps.size();
	}
}
