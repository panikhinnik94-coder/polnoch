package dev.polnoch.editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;
import dev.polnoch.institute.ZoneSet;
import dev.polnoch.map.MapPackage;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.net.MapMarkupPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.player.PlayerSnapshot;
import dev.polnoch.player.PolnochAttachments;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.trial.TrialException;
import dev.polnoch.trial.TrialManager;
import dev.polnoch.trial.instance.TrialInstance;

/**
 * The map editor in the game (stage 12, operators): a person opens a map ({@code /polnoch map edit}) in a free pavilion
 * and walks it in creative mode with the marker ({@link PolnochItems#DEBUG_MARKER}): a right click puts the markup of the
 * tool in hand — a search point, a spawn, a slot of an objective, the next point of a patrol route —, with sneak it takes
 * the nearest point away. The overlay ({@link MapMarkupPayload}) shows the markup and what the validator found. {@code
 * /polnoch map export} writes the map as it stands into a package of the game folder ({@value #EXPORTS}); {@code
 * tools/gen_maps.py --import} takes it back into the repository as the map's hand edits.
 *
 * <p>The person's things and place are kept like a player's in a round ({@link PolnochAttachments#RETURN_POINT}):
 * {@code /polnoch map leave}, leaving the server or a restart send them back with everything they had.
 */
public final class MapEditor {
	/** Where exported packages go, in the game folder. */
	public static final String EXPORTS = "polnoch/maps";
	/** The number of the pavilion an editor takes (for the log; no round has it). */
	static final int EDITOR_ROUND = 0;
	static final long PLACEMENT_BUDGET_NANOS = 6_000_000L;
	/** How far from a click the marker takes a point away. */
	static final double REMOVE_RADIUS = 1.5;

	private static final Map<UUID, EditSession> SESSIONS = new ConcurrentHashMap<>();
	/** Sessions whose map is placed at once (tests). */
	private static final Map<UUID, Boolean> INSTANT = new ConcurrentHashMap<>();

	private MapEditor() {
	}

	public static void init() {
		ServerTickEvents.END_SERVER_TICK.register(MapEditor::tick);
		ServerPlayerEvents.LEAVE.register(player -> {
			EditSession session = SESSIONS.remove(player.getUUID());

			if (session != null) {
				// The return point stays: the person is sent home when they come back.
				release(player.level().getServer(), session);
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
				if (SESSIONS.containsKey(player.getUUID())) {
					leave(player);
				}
			}
		});
	}

	public static Optional<EditSession> session(ServerPlayer player) {
		return Optional.ofNullable(SESSIONS.get(player.getUUID()));
	}

	/** The folder of the game where {@code /polnoch map export <name>} writes. */
	public static Path exportFolder(String name) {
		return FabricLoader.getInstance().getGameDir().resolve(EXPORTS).resolve(name);
	}

	/** Packages exported into the game folder (what {@code /polnoch map import} opens). */
	public static List<String> exported() {
		Path folder = FabricLoader.getInstance().getGameDir().resolve(EXPORTS);

		if (!Files.isDirectory(folder)) {
			return List.of();
		}

		try (Stream<Path> entries = Files.list(folder)) {
			return entries.filter(entry -> Files.exists(entry.resolve(MapPackage.META))).map(entry -> entry.getFileName().toString()).sorted().toList();
		} catch (IOException e) {
			return List.of();
		}
	}

	/**
	 * Opens {@code template} for the person in a free pavilion; with {@code instant} the map stands at once (tests).
	 * The person comes into it when it stands, in creative mode with the marker in hand.
	 */
	public static EditSession open(ServerPlayer player, MapTemplate template, boolean instant) throws TrialException {
		MinecraftServer server = player.level().getServer();
		TrialManager manager = TrialManager.get(server).orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.map.no_instance")));

		if (manager.roundOf(player.getUUID()).isPresent()) {
			throw new TrialException(Component.translatable("commands.polnoch.map.in_round"));
		}

		if (SESSIONS.containsKey(player.getUUID())) {
			leave(player);
		}

		TrialInstance instance = manager.instances().acquire(EDITOR_ROUND)
				.orElseThrow(() -> new TrialException(Component.translatable("commands.polnoch.map.no_instance")));
		EditSession session = new EditSession(player.getUUID(), template, instance);

		if (!player.hasAttached(PolnochAttachments.RETURN_POINT)) {
			player.setAttached(PolnochAttachments.RETURN_POINT, PlayerSnapshot.capture(player, EDITOR_ROUND, player.level().dimension(), player.position(),
					player.getYRot(), player.getXRot()));
		}

		SESSIONS.put(player.getUUID(), session);
		INSTANT.put(player.getUUID(), instant);
		Polnoch.LOGGER.info("{} edits map {} in instance {}", player.getName().getString(), template.id(), instance);

		if (instant) {
			tickSession(server, session);
		}

		return session;
	}

	/** Back home with everything the person had; the pavilion is free again. */
	public static boolean leave(ServerPlayer player) {
		EditSession session = SESSIONS.remove(player.getUUID());

		if (session == null) {
			return false;
		}

		release(player.level().getServer(), session);
		TrialManager.restoreHome(player);
		PolnochNetwork.send(player, MapMarkupPayload.HIDDEN);
		return true;
	}

	private static void release(MinecraftServer server, EditSession session) {
		INSTANT.remove(session.player());
		TrialManager.get(server).ifPresent(manager -> manager.instances().release(session.instance()));
		Polnoch.LOGGER.info("The editor of map {} released instance {}", session.template().id(), session.instance());
	}

	private static void tick(MinecraftServer server) {
		for (EditSession session : List.copyOf(SESSIONS.values())) {
			if (!session.ready()) {
				tickSession(server, session);
			}
		}
	}

	private static void tickSession(MinecraftServer server, EditSession session) {
		if (!session.place(PLACEMENT_BUDGET_NANOS, INSTANT.getOrDefault(session.player(), false))) {
			return;
		}

		ServerPlayer player = server.getPlayerList().getPlayer(session.player());

		if (player == null) {
			return;
		}

		MapTemplate.Spawn spawn = session.template().spawns().getFirst();
		player.teleport(new TeleportTransition(session.level(), Vec3.atBottomCenterOf(session.origin().offset(spawn.pos())), Vec3.ZERO, spawn.yaw(), 0.0F,
				TeleportTransition.DO_NOTHING));
		player.setGameMode(GameType.CREATIVE);
		giveMarker(player);
		givePalette(player, session.template().id());
		player.sendSystemMessage(Component.translatable("commands.polnoch.map.ready", session.template().id().toString()).withStyle(ChatFormatting.GREEN));
		update(player, session);
	}

	/** The marker in the main hand: into an empty slot of the hot bar, the hot bar's first slot if none is empty. */
	static void giveMarker(ServerPlayer player) {
		Inventory inventory = player.getInventory();

		for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
			if (inventory.getItem(slot).is(PolnochItems.DEBUG_MARKER)) {
				select(player, slot);
				return;
			}
		}

		for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
			if (inventory.getItem(slot).isEmpty()) {
				inventory.setItem(slot, new ItemStack(PolnochItems.DEBUG_MARKER));
				select(player, slot);
				return;
			}
		}

		inventory.setItem(0, new ItemStack(PolnochItems.DEBUG_MARKER));
		select(player, 0);
	}

	/**
	 * The blocks of the map's zone set (stage 23, {@link ZoneSet}) into the free slots of the inventory above the hot bar,
	 * each with the state of its role: the map is built of them, and the validator names any vanilla block that is not
	 * allowed (tag {@code polnoch:map_allowed}).
	 */
	static void givePalette(ServerPlayer player, Identifier map) {
		ZoneSet.of(map).ifPresent(set -> {
			Inventory inventory = player.getInventory();
			int slot = Inventory.getSelectionSize();

			for (ItemStack stack : set.items()) {
				while (slot < Inventory.INVENTORY_SIZE && !inventory.getItem(slot).isEmpty()) {
					slot++;
				}

				if (slot >= Inventory.INVENTORY_SIZE) {
					return;
				}

				inventory.setItem(slot++, stack);
			}
		});
	}

	/** The hot bar slot in hand, on the client too (as {@code Kit} does it). */
	private static void select(ServerPlayer player, int slot) {
		player.getInventory().setSelectedSlot(slot);
		player.connection.send(new ClientboundSetHeldSlotPacket(slot));
	}

	/** Sends the person the markup as it is now. */
	public static void update(ServerPlayer player, EditSession session) {
		PolnochNetwork.send(player, session.payload());
	}

	/**
	 * A right click of the marker on the block {@code clicked} from its face {@code above} (the cell in front of the
	 * face): the tool's markup there, or — sneaking, or with the tool «remove» — the nearest point taken away.
	 */
	public static void mark(ServerPlayer player, BlockPos cell, boolean sneaking) {
		EditSession session = SESSIONS.get(player.getUUID());

		if (session == null || !session.ready() || player.level() != session.level()) {
			player.sendOverlayMessage(Component.translatable("commands.polnoch.map.not_editing").withStyle(ChatFormatting.GRAY));
			return;
		}

		BlockPos at = session.relative(cell);

		if (!session.insideMap(at)) {
			player.sendOverlayMessage(Component.translatable("commands.polnoch.map.outside", position(at)));
			return;
		}

		Component done = sneaking || session.tool() == EditSession.Tool.REMOVE ? remove(session, at) : put(player, session, session.tool(),
				session.toolName(), at);
		player.sendOverlayMessage(done);
		update(player, session);
	}

	/** Puts the markup of {@code tool} at a map-relative position; what the person is told. */
	public static Component put(ServerPlayer player, EditSession session, EditSession.Tool tool, String name, BlockPos at) {
		MapMarkup markup = session.markup();
		session.changed();
		return switch (tool) {
			case POINT -> {
				markup.addSearchPoint(at);
				yield Component.translatable("commands.polnoch.map.point.added", position(at), markup.searchPoints().size());
			}
			case SPAWN -> {
				markup.addSpawn(at, Math.round(player.getYRot() / 90.0F) * 90.0F);
				yield Component.translatable("commands.polnoch.map.spawn.added", position(at), markup.spawns().size());
			}
			case SLOT -> {
				markup.addSlot(name, at);
				yield Component.translatable("commands.polnoch.map.slot.added", name, position(at), markup.slots().get(name).size());
			}
			case ROUTE -> {
				int count = markup.addRoutePoint(name, at);
				yield Component.translatable("commands.polnoch.map.route.added", name, position(at), count);
			}
			case REMOVE -> remove(session, at);
		};
	}

	/** Takes away the markup point nearest to a map-relative position. */
	public static Component remove(EditSession session, BlockPos at) {
		session.changed();
		return session.markup().removeNear(at, REMOVE_RADIUS)
				.map(removed -> (Component) Component.translatable("commands.polnoch.map.removed", Component.translatable("commands.polnoch.map.kind."
						+ removed.kind()), removed.name(), position(removed.pos())))
				.orElseGet(() -> Component.translatable("commands.polnoch.map.nothing_near", position(at)));
	}

	/** The map-relative position as the commands and the overlay write it. */
	public static String position(BlockPos pos) {
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}

	/** Every map an editor has open (for tests and the command list). */
	public static List<EditSession> sessions() {
		return new ArrayList<>(SESSIONS.values());
	}
}
