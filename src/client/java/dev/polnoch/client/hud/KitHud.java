package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.gear.GearState;
import dev.polnoch.gear.Kit;

/**
 * The kit (stage 11): the hotbar of a round, drawn by the control room in place of the game's — three groups of cells
 * with a gap between them, as the round lays the inventory out ({@link Kit}): the empty hand, the consumables (a cell
 * that the habits have not opened is hatched) and the key items of the trial. The chosen cell is framed in amber; for a
 * moment after the choice its item's name shows above the kit.
 */
public final class KitHud {
	private static final int CELL = 18;
	private static final int STEP = 20;
	private static final int GROUP_GAP = 4;
	/** The name of the chosen item stays this many milliseconds. */
	private static final long NAME_MILLIS = 1800L;

	private static int lastSelected = -1;
	private static ItemStack lastStack = ItemStack.EMPTY;
	private static long selectedAt;

	private KitHud() {
	}

	/** The left edge of a cell (0–8). */
	static int cellX(int left, int slot) {
		int x = left + slot * STEP;

		if (slot > Kit.HAND) {
			x += GROUP_GAP;
		}

		if (slot >= Kit.FIRST_KEY) {
			x += GROUP_GAP;
		}

		return x;
	}

	/** Drawn in place of the game's hotbar while the player is in play ({@link VanillaHud}). */
	static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || ResultsHud.results() != null) {
			return;
		}

		GearState gear = ClientGear.state(player);
		int left = HudLayout.kitLeft(graphics.guiWidth());
		int top = graphics.guiHeight() - HudLayout.KIT_HEIGHT - 2;
		int selected = player.getInventory().getSelectedSlot();
		int lastOpen = Kit.lastConsumable(gear.slots());
		ItemStack held = player.getInventory().getItem(selected);

		if (selected != lastSelected || !ItemStack.isSameItem(held, lastStack)) {
			lastSelected = selected;
			lastStack = held.copy();
			selectedAt = System.currentTimeMillis();
		}

		graphics.fill(left - 3, top - 2, left + HudLayout.KIT_WIDTH + 3, top + HudLayout.KIT_HEIGHT + 1, 0x90000000);

		for (int slot = 0; slot < 9; slot++) {
			int x = cellX(left, slot);
			boolean key = slot >= Kit.FIRST_KEY;
			boolean consumable = slot >= Kit.FIRST_CONSUMABLE && slot <= Kit.LAST_CONSUMABLE;
			boolean closed = consumable && slot > lastOpen;
			int edge = slot == Kit.HAND ? Ui.DIM : key ? Ui.BLUE : Ui.AMBER;
			graphics.fill(x, top, x + CELL, top + CELL, closed ? 0xC0050605 : 0xD0080D0A);

			if (closed) {
				// A cell the habits have not opened: hatched.
				for (int d = 2; d < CELL * 2; d += 4) {
					for (int i = Math.max(0, d - CELL + 1); i < Math.min(CELL, d + 1); i++) {
						int px = x + i;
						int py = top + d - i;

						if (py < top + CELL) {
							graphics.fill(px, py, px + 1, py + 1, 0x30FFFFFF);
						}
					}
				}
			}

			graphics.outline(x, top, CELL, CELL, Ui.withAlpha(edge, closed ? 0.25F : 0.55F));
			ItemStack stack = player.getInventory().getItem(slot);

			if (!stack.isEmpty()) {
				graphics.item(stack, x + 1, top + 1);
				graphics.itemDecorations(minecraft.font, stack, x + 1, top + 1);
			} else if (slot == Kit.HAND) {
				Ui.icon(graphics, "hand", x + 5, top + 5, Ui.FAINT);
			}

			if (slot == selected) {
				graphics.outline(x - 1, top - 1, CELL + 2, CELL + 2, Ui.AMBER);
				graphics.fill(x + 3, top + CELL + 1, x + CELL - 3, top + CELL + 2, Ui.AMBER);
			}
		}

		long since = System.currentTimeMillis() - selectedAt;

		if (since < NAME_MILLIS && !held.isEmpty()) {
			float fade = Math.clamp((NAME_MILLIS - since) / 400.0F, 0.0F, 1.0F);
			Component name = held.getHoverName();
			Ui.centered(graphics, name, graphics.guiWidth() / 2, top - 12, Ui.withAlpha(Ui.INK, fade));
		}
	}
}
