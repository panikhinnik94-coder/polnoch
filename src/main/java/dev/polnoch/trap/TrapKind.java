package dev.polnoch.trap;

import java.util.List;
import java.util.Locale;

import com.mojang.serialization.Codec;

import dev.polnoch.data.PolnochCodecs;

/**
 * The traps of stage 7, besides the tripwire of stage 6 («Ловушки» of the Bible), and the hospital's own of stage 24
 * (v0.6.4, «свои ловушки больницы»). Each has its block and its numbers (content type {@code trap},
 * {@link TrapDefinition}); a trial says how many of each hang ({@code threat.traps}).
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
	FIRECRACKER,
	/**
	 * v0.6.4, the hospital's own: «поднос с инструментами на краю каталки» — a tray on the edge of a gurney that clatters
	 * down when somebody brushes the gurney upright, vaults over it or pushes it, or an enemy shoves it.
	 */
	TRAY,
	/** v0.6.4: «дверь на пружине» — a spring over a door: opened, the door slams shut by itself a moment later. */
	SPRING_DOOR,
	/** v0.6.4: «датчик движения» — a sensor under the ceiling: whoever moves in front of it gets a lamp lit over them. */
	MOTION_SENSOR,
	/** v0.6.4: «телефон на посту» — a wall phone of a nurses' post: rings when somebody comes near, and calls an orderly. */
	PHONE,
	/** v0.6.4: «шкаф с сигнальной куклой внутри» — a locker with a doll in it: whoever hides there sets it screaming. */
	DOLL_LOCKER,
	/** Stage 17, the archive's own: «книга-шумелка» — a book on the floor with a spring clapper in it, it bangs under a foot. */
	NOISE_BOOK;

	/** The traps of the Bible (stage 7): every map of a zone may hang them; the rest are the zones' own. */
	public static final List<TrapKind> BIBLE = List.of(BEAR_TRAP, GAS, DOLL, BELL, FIRECRACKER);

	public static final Codec<TrapKind> CODEC = PolnochCodecs.enumCodec(TrapKind.class, TrapKind::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.trap." + id();
	}
}
