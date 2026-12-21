package dev.polnoch.institute;

import java.util.Optional;

import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.institute.InstituteEnums.PosterKind;
import dev.polnoch.institute.InstituteEnums.SignText;

/**
 * What a poster or a note on a wall says when it is read (v0.6.1, Issue #20: «все таблички и прочее должно иметь смысл
 * геймплейный либо лорный, но не просто быть филлером»): its whole text, a lang key. A poster's face shows only its title
 * and a picture; read, it is a rule of the hospital that is a rule of the game (noise, light, the ward round, the lift), or
 * a word of the Institute. Every poster reads; of the plates, the notes the subjects before left and the warnings do —
 * a plate of a room or a way says all it has on its face.
 */
public final class Readings {
	private Readings() {
	}

	/** The text of the poster or the note this block is part of; empty when there is nothing more to read. */
	public static Optional<String> of(BlockState state) {
		if (state.getBlock() instanceof PosterBlock) {
			return Optional.of(poster(state.getValue(PosterBlock.KIND)));
		}

		if (state.getBlock() instanceof SignBlock) {
			return sign(state.getValue(SignBlock.TEXT));
		}

		return Optional.empty();
	}

	/** The text of a poster. */
	public static String poster(PosterKind kind) {
		return switch (kind) {
			case QUIET -> "hud.polnoch.read.poster.quiet";
			case RULES -> "hud.polnoch.read.poster.rules";
			case ROUNDS -> "hud.polnoch.read.poster.rounds";
			case SAFE -> "hud.polnoch.read.poster.safe";
			case EVACUATION -> "hud.polnoch.read.poster.evacuation";
			case CLOCK -> "hud.polnoch.read.poster.clock";
			case LIFT_MANUAL -> "hud.polnoch.read.poster.lift_manual";
			case SAFETY -> "hud.polnoch.read.poster.safety";
			case CRANE_MANUAL -> "hud.polnoch.read.poster.crane_manual";
			case SILENCE -> "hud.polnoch.read.poster.silence";
			case CATALOG_MANUAL -> "hud.polnoch.read.poster.catalog_manual";
			case STACKS_MANUAL -> "hud.polnoch.read.poster.stacks_manual";
			case POST_MANUAL -> "hud.polnoch.read.poster.post_manual";
		};
	}

	/** The text of a plate, if it has more to say than its face. */
	public static Optional<String> sign(SignText text) {
		return switch (text) {
			case NOTE_QUIET -> Optional.of("hud.polnoch.read.sign.note_quiet");
			case NOTE_LIGHT -> Optional.of("hud.polnoch.read.sign.note_light");
			case NOTE_LIFT -> Optional.of("hud.polnoch.read.sign.note_lift");
			case QUIET -> Optional.of("hud.polnoch.read.sign.quiet");
			case ON_AIR -> Optional.of("hud.polnoch.read.sign.on_air");
			case XRAY_WARN -> Optional.of("hud.polnoch.read.sign.xray_warn");
			case NO_ENTRY -> Optional.of("hud.polnoch.read.sign.no_entry");
			case NOTE_PIPES -> Optional.of("hud.polnoch.read.sign.note_pipes");
			case NOTE_CRANE -> Optional.of("hud.polnoch.read.sign.note_crane");
			case NOTE_HEAT -> Optional.of("hud.polnoch.read.sign.note_heat");
			case NOTE_POUR -> Optional.of("hud.polnoch.read.sign.note_pour");
			case FLAMMABLE -> Optional.of("hud.polnoch.read.sign.flammable");
			case NOTE_HUSH -> Optional.of("hud.polnoch.read.sign.note_hush");
			case NOTE_BOARDS -> Optional.of("hud.polnoch.read.sign.note_boards");
			case NOTE_STILL -> Optional.of("hud.polnoch.read.sign.note_still");
			case NOTE_BOOKS -> Optional.of("hud.polnoch.read.sign.note_books");
			case NOTE_RACKS -> Optional.of("hud.polnoch.read.sign.note_racks");
			default -> Optional.empty();
		};
	}
}
