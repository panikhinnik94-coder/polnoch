package dev.polnoch.trap;

import java.util.Locale;

import com.mojang.serialization.Codec;

import dev.polnoch.data.PolnochCodecs;

/**
 * The traps of stage 7, besides the tripwire of stage 6 («Ловушки» of the Bible). Each has its block and its numbers
 * (content type {@code trap}, {@link TrapDefinition}); a trial says how many of each hang ({@code threat.traps}).
 */
public enum TrapKind {
	/** «Капкан»: steel jaws on the floor, they hold a player until a teammate opens them or the player picks them open. */
	BEAR_TRAP,
	/** «Газ»: a valve on a pipe, whoever comes near lets out a cloud that clouds the mind (the effect of stage 9 later). */
	GAS,
	/** «Сигнальная кукла»: a doll that screams when someone walks up to it. */
	DOLL,
	/** «Дверь с колокольчиком»: a bell above a door rings when the door opens. */
	BELL,
	/** «Хлопушка»: a wire with a firecracker — a bang heard far away, and the one who set it off is stunned. */
	FIRECRACKER;

	public static final Codec<TrapKind> CODEC = PolnochCodecs.enumCodec(TrapKind.class, TrapKind::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.trap." + id();
	}
}
