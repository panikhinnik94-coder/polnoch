package dev.polnoch.gear;

import java.util.Locale;

import com.mojang.serialization.Codec;

import dev.polnoch.data.PolnochCodecs;

/**
 * Kinds of containers a player searches for loot (stage 5): each is a block of the mod ({@link LootContainerBlock}), and
 * a trial names the loot table of each kind ({@code loot.tables} of the trial file).
 */
public enum ContainerKind {
	/** «Ящик с припасами»: a small wooden box on the floor. */
	SUPPLY_BOX,
	/** «Тумбочка»: a bedside cabinet with a drawer. */
	NIGHTSTAND,
	/** «Аптечка»: a medicine cabinet on the wall. */
	MEDICINE_CABINET,
	/** «Железный ящик»: a steel box with a padlock, opened with a lock pick first ({@link StrongboxBlock}). */
	STRONGBOX;

	public static final Codec<ContainerKind> CODEC = PolnochCodecs.enumCodec(ContainerKind.class, ContainerKind::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "block.polnoch." + id();
	}
}
