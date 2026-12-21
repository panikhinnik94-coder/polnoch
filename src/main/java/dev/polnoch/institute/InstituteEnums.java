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
		CONCRETE,
		/** Stage 24: the quilted leatherette of the padded room. */
		PADDED;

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
		BOARDED,
		/** v0.6.1 (stage 24, a landmark of the laboratory): the glass gone, the polar night and its snow behind the bars. */
		BROKEN;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/** A mark on the floor. */
	/** v0.6.4 (stage 24): the paint of bars — dark steel, or the red of a fire stair's railing. */
	public enum BarsPaint implements StringRepresentable {
		STEEL,
		RED;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

	/**
	 * v0.6.4 (stage 24, «номера комнат»): the department a numbered room belongs to, as the letter on its number plate:
	 * А — admission, Б — the wards, В — surgery, Г — the laboratory, Д — the morgue.
	 */
	public enum Department implements StringRepresentable {
		A,
		B,
		C,
		D,
		E;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}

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
		FOOTPRINTS,
		/** Stage 24: the stripes of floor paint that lead to the departments, in their colours; red leads out. */
		STRIPE_GREEN,
		STRIPE_OCHRE,
		STRIPE_BLUE,
		STRIPE_GRAY,
		STRIPE_RED,
		/**
		 * v0.6.4 (the hospital's own traps): a rag doll's leg out from under the door of a locker — the doll inside screams
		 * when someone hides there («шкаф с сигнальной куклой внутри»). Set by the round, not by the plan.
		 */
		DOLL;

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
		NOTE_LIGHT,
		/** v0.6.1: the note of the lift mechanic in the machine room, «ШТУРВАЛ У МЕНЯ». */
		NOTE_LIFT,
		/** Stage 24: the plates of the departments, «А — ПРИЁМНОЕ»… */
		DEPT_A,
		DEPT_B,
		DEPT_C,
		DEPT_D,
		DEPT_E,
		/** Stage 24: the signs that show the way (the arrow as the reader sees it). */
		WAY_WARDS_R,
		WAY_WARDS_L,
		WAY_ADMISSION_R,
		WAY_ADMISSION_L,
		WAY_SURGERY_UP,
		WAY_SURGERY_R,
		WAY_SURGERY_L,
		WAY_ARCHIVE_R,
		WAY_ARCHIVE_L,
		WAY_LAB_UP,
		WAY_LAB_R,
		WAY_LAB_L,
		WAY_MORGUE_DOWN,
		WAY_MORGUE_R,
		WAY_MORGUE_L,
		WAY_EXIT_R,
		WAY_EXIT_L,
		WAY_STAIRS_R,
		WAY_STAIRS_L,
		/** Stage 24: the numbers of the rooms that come in rows. */
		WARD_1,
		WARD_2,
		WARD_3,
		OPERATING_1,
		OPERATING_2,
		/** Stage 24: the X-ray room and the warning over its door. */
		XRAY,
		XRAY_WARN,
		/**
		 * v0.6.1 (Issue #20): the plates that say what a room is for instead of «СЛУЖЕБНЫЙ ВХОД» and «ВХОД ЗАПРЕЩЁН», as the
		 * room is named: the switch rooms (fuse boxes, breakers), the stores (supplies), the linen rooms, the utility room,
		 * the closets, the lift's machine room.
		 */
		SWITCH_ROOM,
		ELECTRICAL,
		STORE,
		LINEN,
		UTILITY,
		CLOSET,
		MACHINE_ROOM,
		/**
		 * v0.6.1 (Issue #20, the names of the rooms): the plate says what the team's panel calls the room, and no two doors
		 * near each other read the same: the supply room, the linen store, the dressing room, the autopsy room.
		 */
		SUPPLIES,
		LINEN_STORE,
		DRESSING,
		AUTOPSY,
		/** Stage 16, the foundry «Ржавчина»: the plates of its departments, «А — ПРОХОДНАЯ»… */
		DEPT_RUST_A,
		DEPT_RUST_B,
		DEPT_RUST_C,
		DEPT_RUST_D,
		/** Stage 16: the pointers of the foundry. */
		WAY_BOILER_R,
		WAY_BOILER_L,
		WAY_SHOP_R,
		WAY_SHOP_L,
		WAY_STORE_R,
		WAY_STORE_L,
		WAY_AIRLOCK_R,
		WAY_AIRLOCK_L,
		/** Stage 16: the plates of the rooms of the foundry. */
		CHECKPOINT,
		LOCKERS,
		FIRST_AID,
		CANTEEN,
		TIME_OFFICE,
		SHOP_OFFICE,
		RED_CORNER,
		ACCOUNTING,
		DRAWING_ARCHIVE,
		FOREMAN,
		DESIGN_OFFICE,
		COAL_STORE,
		BOILER_ROOM,
		ASH_ROOM,
		PUMP_ROOM,
		CONTROL_ROOM,
		WATER_TREATMENT,
		SCRAP,
		TOOL_CRIB,
		QC_LAB,
		GOODS_STORE,
		STOREKEEPER,
		FLAMMABLE,
		PACKING,
		LOADING,
		CORE_SHOP,
		FETTLING,
		DRYING,
		PATTERNS,
		AIRLOCK,
		CRANE,
		DEN,
		/** Stage 16: the notes of the subjects before in the foundry (they read: the pipes, the crane, the heat, the pour). */
		NOTE_PIPES,
		NOTE_CRANE,
		NOTE_HEAT,
		NOTE_POUR,
		/** Stage 17, the archive «Тишина»: the plates of its departments, «А — ЧИТАЛЬНЯ»… */
		DEPT_SILENCE_A,
		DEPT_SILENCE_B,
		DEPT_SILENCE_C,
		DEPT_SILENCE_D,
		/** Stage 17: the pointers of the archive. */
		WAY_CATALOG_R,
		WAY_CATALOG_L,
		WAY_READING_R,
		WAY_READING_L,
		WAY_STACKS_R,
		WAY_STACKS_L,
		WAY_POST_R,
		WAY_POST_L,
		WAY_SERVICE_R,
		WAY_SERVICE_L,
		/** Stage 17: the years of the cabinets of the catalogue, the numbers of the bays of the mobile stacks. */
		YEARS_1,
		YEARS_2,
		YEARS_3,
		BAY_1,
		BAY_2,
		BAY_3,
		/** Stage 17: the plates of the rooms of the archive. */
		COATS,
		REGISTRATION,
		BUFFET,
		SMOKING,
		NEWSPAPERS,
		READING_HALL,
		ISSUE_DESK,
		PERIODICALS,
		LECTURE_HALL,
		EXHIBITION,
		HEAD_READER,
		METHOD_ROOM,
		RADIO_ROOM,
		REST_ROOM,
		CATALOG_HALL,
		CATALOGUING,
		BIBLIOGRAPHER,
		TYPISTS,
		COPYING,
		RESTORATION,
		BINDERY,
		MICROFILM,
		PHOTO_LAB,
		VIEWING,
		PAPER_STORE,
		ACCESSION,
		DIRECTOR,
		COUNCIL,
		MAIN_STACKS,
		MOBILE_STACKS,
		KEEPER,
		SPECIAL_STORE,
		MAP_STORE,
		FILM_STORE,
		DISINFECTION,
		DUSTING,
		BOOK_LIFT,
		STACK_POST,
		DRAWINGS_STORE,
		POST_HALL,
		COMPRESSOR,
		SORTING,
		DISPATCHER,
		CRATES_STORE,
		VENT_CHAMBER,
		DRAINAGE,
		JOINERY,
		PROJECTION,
		MUSEUM,
		DUPLICATES,
		PERSONNEL,
		RESERVE,
		PHONOTHEQUE,
		BOUND_PAPERS,
		NEGATIVES,
		MANUSCRIPTS,
		EVACUATED,
		CONSERVATION,
		BROADCAST_STORE,
		GATEHOUSE,
		/** Stage 17: the notes of the subjects before in the archive (they read: her ears, the boards, standing still, the books, the racks). */
		NOTE_HUSH,
		NOTE_BOARDS,
		NOTE_STILL,
		NOTE_BOOKS,
		NOTE_RACKS;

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
		SAFE,
		/** Stage 24: the plan of the floor with «ВЫ ЗДЕСЬ». */
		EVACUATION,
		/** Stage 24: the big clock of the reception hall, stopped at midnight. */
		CLOCK,
		/** v0.6.1: the instruction in the lift's machine room — the hand wheel, the brake, turn. */
		LIFT_MANUAL,
		/** Stage 16: the foundry's safety poster — at a fire five seconds at most. */
		SAFETY,
		/** Stage 16: the instruction of the crane — the hook, the cab, drive. */
		CRANE_MANUAL,
		/** Stage 17: «СОБЛЮДАЙТЕ ТИШИНУ» — the archive's rule. */
		SILENCE,
		/** Stage 17: how to find a card — the year is the cabinet, the letter the drawer. */
		CATALOG_MANUAL,
		/** Stage 17: how to move a carriage — the wheel, the row, look who stands in the aisle. */
		STACKS_MANUAL,
		/** Stage 17: how to send a file by the post — the green lamp, one capsule at a time. */
		POST_MANUAL;

		@Override
		public String getSerializedName() {
			return name().toLowerCase(Locale.ROOT);
		}
	}
}
