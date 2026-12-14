package dev.polnoch.institute;

import java.util.Locale;

import net.minecraft.util.StringRepresentable;

/** The small sets of values of the Institute's blocks (stage 23): colours, kinds of lamps, marks, signs and posters. */
public final class InstituteEnums {
	private InstituteEnums() {
	}

	/** What a room's walls are faced with over their paint (stage 23, «облицовка»). */
	public enum CladdingMaterial implements StringRepresentable {
		TILE,
		PLASTER,
		CONCRETE;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A mark on a cladding: damp at the foot, rust running down, a crack. */
	public enum CladdingMark implements StringRepresentable {
		NONE,
		DAMP,
		DRIP,
		CRACK;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** The colour of linoleum. */
	public enum FloorColor implements StringRepresentable {
		BROWN,
		GRAY;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** The colour of a corridor runner. */
	public enum RugColor implements StringRepresentable {
		RED,
		GREEN,
		GRAY;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** The colour of a plate of a code lock (the colours are the code). */
	public enum PlateColor implements StringRepresentable {
		RED,
		GREEN,
		BLUE,
		YELLOW;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A lamp of a room: a fluorescent fixture, a milk-glass plafond, a lamp of the suspended ceiling, a red alarm lamp. */
	public enum LampKind implements StringRepresentable {
		TUBE,
		PLAFOND,
		PANEL,
		ALARM;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** How bright a lamp is when lit: the block light it gives (the maps keep the light of the blocks they replaced). */
	public enum LampPower implements StringRepresentable {
		BRIGHT(15),
		NORMAL(12),
		SOFT(10),
		DIM(8),
		FAINT(4);

		private final int light;

		LampPower(int light) {
			this.light = light;
		}

		public int light() {
			return this.light;
		}

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** Small things on a wall: a switch, a socket, a fire bell, a clock that stopped at midnight. */
	public enum FixtureKind implements StringRepresentable {
		SWITCH,
		SOCKET,
		BELL,
		CLOCK;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A window: its glass painted over, or boarded up. */
	public enum WindowKind implements StringRepresentable {
		PAINTED,
		BOARDED;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A mark on the floor. */
	public enum FloorMark implements StringRepresentable {
		DIRT,
		STAIN,
		DRAG,
		SCRATCHES,
		DEBRIS,
		PAPERS,
		/** v0.5.1: a sheet pulled off a bed. */
		LINEN,
		/** v0.5.1: a jar knocked over, its pills rolled out. */
		PILLS,
		/** v0.5.1: a kidney dish turned over, the instruments out of it. */
		TRAY,
		/** v0.5.1: shoe prints of somebody in a hurry. */
		FOOTPRINTS;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A mark on a wall. */
	public enum WallMark implements StringRepresentable {
		DRIP,
		CRACK,
		DAMP,
		SOOT,
		SCRATCHES,
		/** v0.5.1: days counted in the plaster. */
		TALLY,
		/** v0.5.1: a hand that slid down the wall. */
		HANDPRINT;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** The text of a sign (the plates are drawn by tools/gen_env_textures.py, SIGNS). */
	public enum SignText implements StringRepresentable {
		RECEPTION,
		REGISTRY,
		WARD,
		DOCTORS,
		NURSES,
		HEAD,
		PROCEDURE,
		OPERATING,
		ARCHIVE,
		LAB,
		MORGUE,
		COLD,
		STAFF,
		NO_ENTRY,
		QUIET,
		ON_AIR,
		EXIT,
		/** Paper notes the subjects before left on the walls (stage 23, the staged stories): «НЕ ШУМИ». */
		NOTE_QUIET,
		/** «ОНИ ВИДЯТ СВЕТ». */
		NOTE_LIGHT;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A poster of the Institute, two blocks by two. */
	public enum PosterKind implements StringRepresentable {
		QUIET,
		RULES,
		ROUNDS,
		SAFE;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}
}
