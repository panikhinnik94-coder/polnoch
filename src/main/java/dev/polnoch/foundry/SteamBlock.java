package dev.polnoch.foundry;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Stage 16: «Пар» — a cell of the cloud an open steam valve lets out ({@code dev.polnoch.trial.RoundFoundry}). Nothing
 * bumps into it and it hides nothing from the light, but no eye sees through it — an enemy's, a camera's, a sensor's
 * ({@code dev.polnoch.stealth.Sight}): «пар закрывает обзор и ему, и игрокам». A player inside sees white wisps on every
 * side, a cloud thicker the deeper one looks. The round puts it in and takes it away; nobody breaks it.
 */
public final class SteamBlock extends Block {
	public SteamBlock(Properties properties) {
		super(properties);
	}

	/** Whether a state is steam (the eyes of the round do not see through it). */
	public static boolean is(BlockState state) {
		return state.getBlock() instanceof SteamBlock;
	}
}
