package dev.polnoch.item;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

import dev.polnoch.editor.MapEditor;

/**
 * «Разметчик» — the marker of the map editor (stage 12, until then the debug tag): a right click on a block puts the
 * markup of the editor's tool into the cell in front of the face clicked (on the floor: the cell above it); with sneak it
 * takes the nearest markup point away. Outside the editor it does nothing.
 */
public final class MarkerItem extends Item {
	public MarkerItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult useOn(UseOnContext context) {
		if (context.getLevel().isClientSide()) {
			return InteractionResult.SUCCESS;
		}

		if (context.getPlayer() instanceof ServerPlayer player) {
			BlockPos cell = context.getClickedPos().relative(context.getClickedFace());
			MapEditor.mark(player, cell, player.isShiftKeyDown());
			return InteractionResult.SUCCESS;
		}

		return InteractionResult.PASS;
	}
}
