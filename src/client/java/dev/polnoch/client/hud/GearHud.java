package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.fx.Clouding;
import dev.polnoch.client.fx.FxSettings;
import dev.polnoch.client.fx.ScreenEffects;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.gear.GearState;
import dev.polnoch.gear.Kit;
import dev.polnoch.gear.Lockpicking;
import dev.polnoch.item.ConsumableItem;
import dev.polnoch.net.EchoPayload;
import dev.polnoch.net.LockpickPayload;

/**
 * Gear on the screen (stage 5):
 *
 * <ul>
 *     <li><b>night vision</b>: since stage 9 a post effect ({@code polnoch:night_vision}); the HUD says the battery is
 *     going, and draws the old green filter with scan lines and dark edges only when the post effects fall back;</li>
 *     <li><b>the gear panel</b>, bottom left: the device and its battery, the module with its charges and cooldown,
 *     the clouding;</li>
 *     <li><b>the round inventory</b>: a colour mark over each hotbar slot — the hand, the consumable slots, the key
 *     items;</li>
 *     <li><b>applying a consumable</b>: a ring around the crosshair fills as the hands work;</li>
 *     <li><b>the lock pick's game</b>: the lock with the pin's zone and the running marker, the pins and the misses;</li>
 *     <li><b>«Эхо»</b>: frames around enemies and marks on things and traps, seen through walls.</li>
 * </ul>
 */
public final class GearHud {
	public static final Identifier ID = Polnoch.id("gear_hud");
	public static final Identifier NIGHT_VISION_ID = Polnoch.id("night_vision");
	/** Width of the gear panel, bottom left. */
	private static final int PANEL_WIDTH = 100;

	private static final int BACK = 0xC0101010;
	private static final int BORDER = 0xFF3A3A3A;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int GOOD = 0xFF7FD67F;
	private static final int WARN = 0xFFE8C547;
	private static final int BAD = 0xFFE0533D;
	private static final int HAND = 0xFF8A8F94;
	private static final int CONSUMABLE = 0xFFE8A13D;
	private static final int CLOSED = 0xFF303030;
	private static final int KEY = 0xFF5E9BE8;
	private static final int ECHO_ENEMY = 0xFFFF4A3D;
	private static final int ECHO_THING = 0xFF5ED1E8;
	private static final int ECHO_TRAP = 0xFFF2C94C;

	private GearHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, NIGHT_VISION_ID, GearHud::nightVision);
		HudElementRegistry.addLast(ID, GearHud::extract);
	}

	// --- Night vision ------------------------------------------------------------------------------------

	private static void nightVision(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (!ClientGear.inPlay(player)) {
			return;
		}

		GearState state = ClientGear.state(player);

		if (!state.nightVision()) {
			return;
		}

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		long tick = player.level().getGameTime();
		boolean calm = FxSettings.noFlicker();

		if (ScreenEffects.drawing()) {
			// Stage 9: the device is a post effect (polnoch:night_vision); the HUD only says the battery is going.
			if (state.flicker()) {
				graphics.centeredText(minecraft.font, Component.translatable("hud.polnoch.night_vision.low"), width / 2, height / 2 - 24,
						calm || (tick / 10) % 2 == 0 ? BAD : 0xFF7A2A2A);
			}

			return;
		}

		if (state.flicker() && !calm && dropout(tick)) {
			// The image drops out for a moment: the battery is nearly flat.
			graphics.fill(0, 0, width, height, 0xD0020802);
			graphics.centeredText(minecraft.font, Component.translatable("hud.polnoch.night_vision.low"), width / 2, height / 2 - 24, BAD);
			return;
		}

		int tint = state.flicker() && !calm && (tick / 3) % 2 == 0 ? 0x4418C838 : 0x5A20E040;
		graphics.fill(0, 0, width, height, tint);

		for (int y = (int) (tick % 3); y < height; y += 3) {
			graphics.fill(0, y, width, y + 1, 0x1A001000);
		}

		// Dark edges, like an eyepiece.
		int band = Math.max(8, height / 5);
		graphics.fillGradient(0, 0, width, band, 0xB0000000, 0x00000000);
		graphics.fillGradient(0, height - band, width, height, 0x00000000, 0xB0000000);

		for (int i = 0; i < 8; i++) {
			int alpha = 0xB0 * (8 - i) / 8;
			int strip = band / 8 + 1;
			int color = alpha << 24;
			graphics.fill(i * strip, 0, (i + 1) * strip, height, color);
			graphics.fill(width - (i + 1) * strip, 0, width - i * strip, height, color);
		}

		if (state.flicker()) {
			// Always there while the battery is low, blinking between bright and dim.
			// Above the crosshair: the top of the screen belongs to the trial's panel.
			graphics.centeredText(minecraft.font, Component.translatable("hud.polnoch.night_vision.low"), width / 2, height / 2 - 24,
					calm || (tick / 10) % 2 == 0 ? BAD : 0xFF7A2A2A);
		}
	}

	/** A few ticks in a dozen the image is gone (a fixed hash of the tick, the same on every machine). */
	static boolean dropout(long tick) {
		long hash = tick * 0x9E3779B97F4A7C15L;
		return ((hash >>> 59) & 7) == 0 || (tick % 23) == 0;
	}

	// --- The rest ------------------------------------------------------------------------------------------

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (!ClientGear.inPlay(player) || player.isSpectator()) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		GearState state = ClientGear.state(player);
		echo(graphics, minecraft, partialTick);
		slots(graphics, state);
		panel(graphics, minecraft, state);
		using(graphics, minecraft, player);
		lockpick(graphics, minecraft, partialTick);
	}

	/** Colour marks over the hotbar slots: the hand, the consumable slots (open and closed), the key items. */
	private static void slots(GuiGraphicsExtractor graphics, GearState state) {
		int left = graphics.guiWidth() / 2 - 91;
		int top = graphics.guiHeight() - 24;
		int last = Kit.lastConsumable(state.slots());

		for (int slot = 0; slot < 9; slot++) {
			int color = slot == Kit.HAND ? HAND : slot <= Kit.LAST_CONSUMABLE ? slot <= last ? CONSUMABLE : CLOSED : KEY;
			int x = left + 2 + slot * 20;
			graphics.fill(x, top, x + 18, top + 2, color);
		}
	}

	/** Bottom left: the device and its battery, the module and its charges, the clouding. */
	private static void panel(GuiGraphicsExtractor graphics, Minecraft minecraft, GearState state) {
		// Narrow enough to stay left of the hotbar (it starts 91 px left of the middle; 427 px is the narrowest GUI).
		Font font = minecraft.font;
		int x = 6;
		int right = x + PANEL_WIDTH;
		int lines = state.clouded() > 0 ? 3 : 2;
		int y = graphics.guiHeight() - 8 - lines * 13;
		graphics.fill(x - 3, y - 3, right + 3, y + lines * 13, BACK);
		graphics.outline(x - 3, y - 3, PANEL_WIDTH + 6, lines * 13 + 3, BORDER);

		// The night vision device: [N] ПНВ, the percent on the right, the battery as a thin bar under them.
		int battery = Math.clamp(state.battery(), 0, 100);
		int color = battery > 30 ? GOOD : battery > 10 ? WARN : BAD;
		Component key = ClientGear.nightVisionKey().getTranslatedKeyMessage();
		graphics.text(font, Component.translatable(state.nightVision() ? "hud.polnoch.night_vision.on" : "hud.polnoch.night_vision.off", key), x, y,
				state.nightVision() ? GOOD : MUTED, true);
		Component percent = Component.literal(battery + "%");
		graphics.text(font, percent, right - font.width(percent), y, color, true);
		graphics.fill(x, y + 9, right, y + 10, CLOSED);
		graphics.fill(x, y + 9, x + Math.round(PANEL_WIDTH * battery / 100.0F), y + 10, color);

		// The module: its name and key, a box per charge on the right, the cooldown of the next one as a bar under them.
		int my = y + 13;

		if (state.hasModule()) {
			Identifier id = Identifier.tryParse(state.module());
			Component name = id == null ? Component.literal(state.module()) : Component.translatable("module." + id.getNamespace() + "." + id.getPath());
			graphics.text(font, Component.translatable("hud.polnoch.module", name, ClientGear.moduleKey().getTranslatedKeyMessage()), x, my,
					state.charges() > 0 ? TEXT : MUTED, true);

			for (int i = 0; i < state.maxCharges(); i++) {
				int cx = right - 5 - i * 7;
				graphics.fill(cx, my + 1, cx + 5, my + 6, i < state.charges() ? GOOD : CLOSED);
			}

			if (state.cooldown() > 0 && state.cooldownTotal() > 0) {
				float done = 1.0F - state.cooldown() / (float) state.cooldownTotal();
				graphics.fill(x, my + 9, right, my + 10, CLOSED);
				graphics.fill(x, my + 9, x + Math.round(PANEL_WIDTH * Math.clamp(done, 0.0F, 1.0F)), my + 10, WARN);
			}
		} else {
			graphics.text(font, Component.translatable("hud.polnoch.module.none"), x, my, MUTED, true);
		}

		if (state.clouded() > 0) {
			graphics.text(font, Component.translatable("hud.polnoch.clouded", (state.clouded() + 19) / 20), x, my + 13, 0xFFC08AE8, true);
		}
	}

	/** A consumable being applied: the ring fills as the hands work. */
	private static void using(GuiGraphicsExtractor graphics, Minecraft minecraft, LocalPlayer player) {
		ItemStack stack = player.getUseItem();

		if (!player.isUsingItem() || !(stack.getItem() instanceof ConsumableItem item)) {
			return;
		}

		int duration = stack.getUseDuration(player);

		if (duration <= 0) {
			return;
		}

		float fraction = Math.clamp(player.getTicksUsingItem() / (float) duration, 0.0F, 1.0F);
		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() / 2;
		InteractionHud.ring(graphics, cx, cy, fraction);
		graphics.centeredText(minecraft.font, Component.translatable("hud.polnoch.applying." + item.effect().id(), stack.getHoverName()), cx, cy + 16,
				WARN);
	}

	/** The lock pick's game: the lock, the zone of the pin, the marker, the pins and the misses. */
	private static void lockpick(GuiGraphicsExtractor graphics, Minecraft minecraft, float partialTick) {
		LockpickPayload game = ClientGear.lockpick();
		float since = ClientGear.sinceResult(partialTick);
		boolean ended = !game.active() && since < 30 && game.result() != Lockpicking.Result.NONE.ordinal();

		if (!game.active() && !ended) {
			return;
		}

		Font font = minecraft.font;
		int cx = graphics.guiWidth() / 2;
		// Under the crosshair, where the interaction hints are (InteractionHud hides them during the game), and above the
		// line of the game's overlay messages.
		int top = graphics.guiHeight() / 2 + 22;
		// Wide enough for the hint of the keys under the lock (the Russian one is the longest) and for the title line.
		int width = Math.max(176, font.width(Component.translatable("hud.polnoch.lockpick.hint")) - 6);
		int left = cx - width / 2;
		int flash = since < 8 ? game.result() == Lockpicking.Result.PIN.ordinal() || game.result() == Lockpicking.Result.OPEN.ordinal() ? GOOD
				: game.result() == Lockpicking.Result.MISS.ordinal() || game.result() == Lockpicking.Result.BROKEN.ordinal() ? BAD : BORDER : BORDER;
		graphics.fill(left - 6, top - 14, left + width + 6, top + 23, BACK);
		graphics.outline(left - 6, top - 14, width + 12, 37, flash);

		if (ended) {
			String key = game.result() == Lockpicking.Result.OPEN.ordinal() ? "hud.polnoch.lockpick.open" : "hud.polnoch.lockpick.broken";
			graphics.centeredText(font, Component.translatable(key), cx, top + 1, game.result() == Lockpicking.Result.OPEN.ordinal() ? GOOD : BAD);
			return;
		}

		// The pin on the left, the misses on the right.
		graphics.text(font, Component.translatable("hud.polnoch.lockpick.title", game.pin() + 1, game.pins()), left, top - 11, TEXT, true);
		Component misses = Component.translatable("hud.polnoch.lockpick.mistakes", game.mistakes(), game.maxMistakes());
		graphics.text(font, misses, left + width - font.width(misses), top - 11, game.mistakes() > 0 ? BAD : MUTED, true);
		// The lock, the zone of the current pin, the marker; lifted pins as notches along the bottom of the lock.
		graphics.fill(left - 1, top - 1, left + width + 1, top + 11, BORDER);
		graphics.fill(left, top, left + width, top + 10, 0xFF181818);
		int zoneLeft = left + Math.round((game.center() - game.width() / 2) * width);
		int zoneRight = left + Math.round((game.center() + game.width() / 2) * width);
		graphics.fill(zoneLeft, top, zoneRight, top + 10, 0xFF2F7A3A);

		for (int i = 0; i < game.pins(); i++) {
			int px = left + 2 + i * 7;
			graphics.fill(px, top + 7, px + 5, top + 9, i < game.pin() ? GOOD : i == game.pin() ? WARN : CLOSED);
		}

		int marker = left + Math.round(ClientGear.marker(partialTick) * width);
		graphics.fill(marker - 1, top - 3, marker + 1, top + 13, 0xFFFFFFFF);
		graphics.centeredText(font, Component.translatable("hud.polnoch.lockpick.hint"), cx, top + 13, MUTED);
	}

	/** «Эхо»: a frame around each enemy, a mark on each thing and trap — through the walls. */
	private static void echo(GuiGraphicsExtractor graphics, Minecraft minecraft, float partialTick) {
		for (ClientGear.Echo echo : ClientGear.echoes()) {
			AABB box = echo.box(minecraft, partialTick);
			int color = switch (echo.kind()) {
				case EchoPayload.ENEMY -> ECHO_ENEMY;
				case EchoPayload.TRAP -> ECHO_TRAP;
				default -> ECHO_THING;
			};
			int[] rect = project(minecraft, graphics, echo.kind() == EchoPayload.ENEMY ? box : box.deflate(0.25));

			if (rect == null) {
				continue;
			}

			if (echo.kind() == EchoPayload.ENEMY) {
				graphics.outline(rect[0], rect[1], rect[2] - rect[0], rect[3] - rect[1], color);
				graphics.outline(rect[0] + 1, rect[1] + 1, rect[2] - rect[0] - 2, rect[3] - rect[1] - 2, color);
				graphics.centeredText(minecraft.font, Component.literal("!"), (rect[0] + rect[2]) / 2, rect[1] - 10, color);
			} else {
				int x = (rect[0] + rect[2]) / 2;
				int y = (rect[1] + rect[3]) / 2;
				graphics.fill(x - 3, y - 3, x + 3, y + 3, 0xC0101010);
				graphics.fill(x - 2, y - 2, x + 2, y + 2, color);
			}
		}
	}

	/** The screen rectangle {x1, y1, x2, y2} a box covers, or null when any corner is behind the camera. */
	private static int[] project(Minecraft minecraft, GuiGraphicsExtractor graphics, AABB box) {
		double minX = Double.MAX_VALUE;
		double minY = Double.MAX_VALUE;
		double maxX = -Double.MAX_VALUE;
		double maxY = -Double.MAX_VALUE;

		for (int corner = 0; corner < 8; corner++) {
			Vec3 point = new Vec3((corner & 1) == 0 ? box.minX : box.maxX, (corner & 2) == 0 ? box.minY : box.maxY, (corner & 4) == 0 ? box.minZ : box.maxZ);
			Vec3 ndc = HudProjection.project(minecraft, point);

			if (ndc.z > 1.0) {
				return null;
			}

			minX = Math.min(minX, ndc.x);
			maxX = Math.max(maxX, ndc.x);
			minY = Math.min(minY, ndc.y);
			maxY = Math.max(maxY, ndc.y);
		}

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		// Stage 9: clouded, the frames of «Эхо» drift off what they frame.
		float[] drift = Clouding.drift((float) (box.minX * 0.37 + box.minY * 0.11 + box.minZ * 0.53), System.nanoTime() / 5.0e7F % 100000.0F);
		int x1 = (int) Math.round((minX + 1.0) / 2.0 * width + drift[0]);
		int x2 = (int) Math.round((maxX + 1.0) / 2.0 * width + drift[0]);
		int y1 = (int) Math.round((1.0 - maxY) / 2.0 * height + drift[1]);
		int y2 = (int) Math.round((1.0 - minY) / 2.0 * height + drift[1]);

		if (x2 < 0 || x1 > width || y2 < 0 || y1 > height) {
			return null;
		}

		return new int[] {x1, y1, Math.max(x2, x1 + 4), Math.max(y2, y1 + 4)};
	}
}
