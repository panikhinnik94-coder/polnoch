package dev.polnoch.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionLevel;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;

import dev.polnoch.Polnoch;
import dev.polnoch.config.ConfigManager;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.ContentReport;
import dev.polnoch.debug.DebugMode;
import dev.polnoch.net.PolnochNetwork;

/**
 * {@code /polnoch} — the debug and admin command.
 *
 * <pre>
 * /polnoch [version]      mod, network protocol, Minecraft and loader versions (everyone)
 * /polnoch reload         re-reads config/polnoch.json and all content (operators)
 * /polnoch debug [on|off] shows or switches debug mode for the whole server (operators)
 * /polnoch trial ...      rounds of trials, see {@link TrialCommand}
 * /polnoch lobby ...      the lobby of trials: rooms (stage 6, everyone), see {@link LobbyCommand}
 * /polnoch enemy ...      enemies of a round (stage 4), see {@link EnemyCommand}
 * /polnoch gear ...       gear of a player in a round (stage 5), see {@link GearCommand}
 * /polnoch light ...      light sources of a round: the test spotlight (stage 22), see {@link LightCommand}
 * /polnoch map ...        the map editor: open a map, mark it up, validate, export (stage 12), see {@link MapCommand}
 * </pre>
 *
 * <p>Later stages add spawning and item giving here.
 */
public final class PolnochCommand {
	/** Permission for the operator subcommands; defaults to operator level 2. */
	public static final Identifier ADMIN_PERMISSION = Polnoch.id("command/admin");

	private PolnochCommand() {
	}

	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> register(dispatcher));
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("polnoch")
				.executes(PolnochCommand::version)
				.then(Commands.literal("version")
						.executes(PolnochCommand::version))
				.then(Commands.literal("reload")
						.requires(PermissionPredicates.require(ADMIN_PERMISSION, PermissionLevel.GAMEMASTERS))
						.executes(PolnochCommand::reload))
				.then(Commands.literal("debug")
						.requires(PermissionPredicates.require(ADMIN_PERMISSION, PermissionLevel.GAMEMASTERS))
						.executes(PolnochCommand::debugStatus)
						.then(Commands.literal("on")
								.executes(context -> setDebug(context, true)))
						.then(Commands.literal("off")
								.executes(context -> setDebug(context, false))))
				.then(TrialCommand.build())
				.then(LobbyCommand.build())
				.then(EnemyCommand.build())
				.then(GearCommand.build())
				.then(LightCommand.build())
				.then(MapCommand.build()));
	}

	private static int version(CommandContext<CommandSourceStack> context) {
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.version",
				Polnoch.modVersion(), PolnochNetwork.versionString(), Polnoch.minecraftVersion(), Polnoch.loaderVersion()), false);
		return 1;
	}

	private static int reload(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		MinecraftServer server = source.getServer();

		ConfigManager.LoadResult config = ConfigManager.load();

		if (!config.errors().isEmpty()) {
			source.sendFailure(Component.translatable("commands.polnoch.reload.config_error", config.errors().getFirst()));
		}

		source.sendSuccess(() -> Component.translatable("commands.polnoch.reload.started"), true);
		server.reloadResources(server.getPackRepository().getSelectedIds()).handle((ignored, error) -> {
			server.execute(() -> {
				if (error != null) {
					source.sendFailure(Component.translatable("commands.polnoch.reload.failed", String.valueOf(error.getMessage())));
					return;
				}

				ContentReport report = ContentManager.lastReport();
				source.sendSuccess(() -> Component.translatable("commands.polnoch.reload.success",
						report.totalEntries(), report.problems().size()), true);

				if (!report.problems().isEmpty()) {
					source.sendFailure(Component.translatable("commands.polnoch.reload.content_error", report.problems().getFirst().describe()));
				}
			});
			return null;
		});
		return 1;
	}

	private static int debugStatus(CommandContext<CommandSourceStack> context) {
		boolean enabled = DebugMode.isEnabled();
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.debug.status", onOff(enabled)), false);
		return 1;
	}

	private static int setDebug(CommandContext<CommandSourceStack> context, boolean value) {
		DebugMode.set(context.getSource().getServer(), value);
		context.getSource().sendSuccess(() -> Component.translatable("commands.polnoch.debug.changed", onOff(value)), true);
		return 1;
	}

	private static Component onOff(boolean value) {
		return Component.translatable(value ? "commands.polnoch.debug.on" : "commands.polnoch.debug.off");
	}
}
