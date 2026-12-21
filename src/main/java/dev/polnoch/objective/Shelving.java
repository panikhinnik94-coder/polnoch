package dev.polnoch.objective;

import net.minecraft.core.BlockPos;

/**
 * Stage 17: the mobile stacks of a round as the task «Дела» sees them ({@code dev.polnoch.trial.MobileStacks} moves them). A
 * file goes with its carriage: the block it is in changes, and the object of the round over it with it.
 */
public interface Shelving {
	/** Puts a file into its carriage, its red tag out of the shelf; returns the block it is in now. */
	BlockPos put(CaseFile file);

	/** The file in this block is taken: its tag goes. */
	void take(BlockPos pos);

	/** Whether the aisle the file looks into stands open now and its bay is still. */
	boolean open(CaseFile file);
}
