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
import dev.polnoch.client.ui.Ui;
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
 *     <li>the device, the module and the clouding are on the panel «СОСТОЯНИЕ» ({@link StatusHud}) and the round
 *     inventory is the kit ({@link KitHud}) since stage 11;</li>
 *     <li><b>applying a consumable</b>: a ring around the crosshair fills as the hands work;</li>
 *     <li><b>the lock pick's game</b>: the lock with the pin's zone and the running marker, the pins and the misses;</li>
 *     <li><b>«Эхо»</b>: frames around enemies and marks on things and traps, seen through walls.</li>
 * </ul>
 */
public final class GearHud {
	public static final Identifier ID = Polnoch.id("gear_hud");
	public static final Identifier NIGHT_VISION_ID = Polnoch.id("night_vision");

	private static final int ECHO_ENEMY = Ui.RED;
	private static final int ECHO_THING = Ui.CYAN;
	private static final int ECHO_TRAP = Ui.AMBER;

	private GearHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, NIGHT_VISION_ID, GearHud::nightVision);
		HudElementRegistry.addLast(ID, HudLayout.shown(GearHud::extract));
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
				Ui.centered(graphics, Component.translatable("hud.polnoch.night_vision.low"), width / 2, height / 2 - 30,
						calm || (tick / 10) % 2 == 0 ? Ui.RED : Ui.RED_DIM);
			}

			return;
		}

		if (state.flicker() && !calm && dropout(tick)) {
			// The image drops out for a moment: the battery is nearly flat.
			graphics.fill(0, 0, width, height, 0xD0020802);
			Ui.centered(graphics, Component.translatable("hud.polnoch.night_vision.low"), width / 2, height / 2 - 30, Ui.RED);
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
			Ui.centered(graphics, Component.translatable("hud.polnoch.night_vision.low"), width / 2, height / 2 - 30,
					calm || (tick / 10) % 2 == 0 ? Ui.RED : Ui.RED_DIM);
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
		echo(graphics, minecraft, partialTick);
		using(graphics, minecraft, player);
		lockpick(graphics, minecraft, partialTick);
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
		InteractionHud.ring(graphics, cx, cy, fraction, Ui.CYAN);
		Ui.hint(graphics, Component.translatable("hud.polnoch.applying." + item.effect().id(), stack.getHoverName()), cx, cy + 18, Ui.CYAN);
	}

	/** The lock pick's game: the lock, the zone of the pin, the marker, the pins and the misses. */
	private static void lockpick(GuiGraphicsExtractor graphics, Minecraft minecraft, float partialTick) {
		LockpickPayload game = ClientGear.lockpick();
		float since = ClientGear.sinceResult(partialTick);
		boolean ended = !game.active() && since < 30 && game.result() != Lockpicking.Result.NONE.ordinal();

		if (!game.active() && !ended) {
			return;
		}

		int cx = graphics.guiWidth() / 2;
		// Under the crosshair, where the interaction hints are (InteractionHud hides them during the game), and above the
		// line of the game's overlay messages.
		int top = graphics.guiHeight() / 2 + 24;
		// Wide enough for the hint of the keys under the lock and for the title line with the misses, as far as the middle
		// of the screen has room between the panels of the edges.
		Component title = Component.translatable("hud.polnoch.lockpick.title", game.pin() + 1, game.pins());
		Component misses = Component.translatable("hud.polnoch.lockpick.mistakes", game.mistakes(), game.maxMistakes());
		int wanted = Math.max(176, Math.max(Ui.width(Component.translatable("hud.polnoch.lockpick.hint")) - 6, Ui.width(title) + Ui.width(misses) + 12));
		int width = Math.min(wanted, Math.max(140, HudLayout.centerRoom(graphics.guiWidth(), top - 15, top + 25) - 12));
		int left = cx - width / 2;
		boolean good = game.result() == Lockpicking.Result.PIN.ordinal() || game.result() == Lockpicking.Result.OPEN.ordinal();
		boolean bad = game.result() == Lockpicking.Result.MISS.ordinal() || game.result() == Lockpicking.Result.BROKEN.ordinal();
		int flash = since < 8 ? good ? Ui.GREEN : bad ? Ui.RED : Ui.CORNER : Ui.CORNER;
		Ui.panel(graphics, left - 6, top - 15, width + 12, 40, Ui.GLASS, flash);

		if (ended) {
			String key = game.result() == Lockpicking.Result.OPEN.ordinal() ? "hud.polnoch.lockpick.open" : "hud.polnoch.lockpick.broken";
			Ui.centered(graphics, Component.translatable(key), cx, top + 1, game.result() == Lockpicking.Result.OPEN.ordinal() ? Ui.GREEN : Ui.RED);
			return;
		}

		// The pin on the left, the misses on the right.
		Ui.right(graphics, misses, left + width, top - 11, game.mistakes() > 0 ? Ui.RED : Ui.DIM);
		Ui.text(graphics, Ui.fit(title, width - Ui.width(misses) - 8), left, top - 11, Ui.INK);
		// The lock, the zone of the current pin, the marker; lifted pins as notches along the bottom of the lock.
		graphics.fill(left - 1, top - 1, left + width + 1, top + 11, Ui.BEZEL);
		graphics.fill(left, top, left + width, top + 10, 0xFF0B110D);
		Ui.scanlines(graphics, left, top, width, 10, 0x30);
		int zoneLeft = left + Math.round((game.center() - game.width() / 2) * width);
		int zoneRight = left + Math.round((game.center() + game.width() / 2) * width);
		graphics.fill(zoneLeft, top, zoneRight, top + 10, Ui.withAlpha(Ui.GREEN, 0.45F));

		for (int i = 0; i < game.pins(); i++) {
			int px = left + 2 + i * 7;
			graphics.fill(px, top + 7, px + 5, top + 9, i < game.pin() ? Ui.GREEN : i == game.pin() ? Ui.AMBER : Ui.FAINT);
		}

		int marker = left + Math.round(ClientGear.marker(partialTick) * width);
		graphics.fill(marker - 1, top - 3, marker + 1, top + 13, 0xFFFFF1C4);
		Ui.hint(graphics, Component.translatable("hud.polnoch.lockpick.hint"), cx, top + 14, Ui.DIM);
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
				Ui.icon(graphics, "eye", (rect[0] + rect[2]) / 2 - 4, rect[1] - 11, color);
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
