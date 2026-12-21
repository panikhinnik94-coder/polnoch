package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.minecraft.network.chat.Component;

import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;

/**
 * Stage 17, «Архив «Тишина»»: one of the files a team looks for — its shelf mark («1955-М»: the year finds the cabinet of
 * the catalogue, the letter its drawer) and its place in the mobile stacks. The files of a round come from its seed and the
 * map alone ({@link #of}): the task of the catalogue and the task of the stacks work them out each for itself, the same.
 *
 * @param number its number in the round, from 1
 * @param year   the year of its shelf mark
 * @param letter the letter of its shelf mark
 * @param drawer the map object of the drawer its card is in ({@code drawer_<cabinet>_<letters>})
 * @param bay    the bay of the mobile stacks (zone {@code bay_<n>})
 * @param aisle  the aisle it looks into: between the carriages {@code aisle} and {@code aisle + 1}
 * @param east   it stands in the carriage west of the aisle and looks east; otherwise in the one east of it
 * @param z      the block of the carriage it is in, relative to the map
 * @param y      the shelf it is on, relative to the map
 */
public record CaseFile(int number, int year, String letter, String drawer, int bay, int aisle, boolean east, int z, int y) {
	/** The name of a drawer on a map: its cabinet and its letters. */
	public static final Pattern DRAWER = Pattern.compile("drawer_([1-3])_([1-5])");
	/** The zones of the bays of the mobile stacks. */
	public static final Pattern BAY = Pattern.compile("bay_([1-9])");
	/** An open aisle of the mobile stacks is this wide, blocks: a bay holds as many carriages as it is wide, less this. */
	public static final int AISLE = 2;
	/** A file stands no nearer than this to the end of its carriage (the wheel is there). */
	private static final int FROM_END = 2;
	/** The first year of each cabinet, five years in each: the plates over them («1948–1952»...). */
	private static final int[] FIRST_YEAR = {1948, 1953, 1958};
	private static final int YEARS = 5;
	/** The letters of each drawer: its plate names the first and the last («А–Г»...). A shelf mark is Cyrillic in any language. */
	private static final String[] LETTERS = {"АБВГ", "ДЕЖЗИК", "ЛМНОП", "РСТУ", "ФХЦЧШЭЮЯ"};

	/** An aisle between two carriages of a bay. */
	record Aisle(int bay, int number, MapZone zone) {
	}

	/** The files of a round: {@code count} of them, each with a drawer and an aisle of its own. Empty when the map has too few. */
	public static List<CaseFile> of(MapTemplate map, long seed, int count) {
		List<String> drawers = map.objects().keySet().stream().filter(name -> DRAWER.matcher(name).matches()).sorted().toList();
		List<Aisle> aisles = aisles(map);

		if (count < 1 || drawers.size() < count || aisles.size() < count) {
			return List.of();
		}

		List<String> cards = SlotPicker.pick(drawers, count, seed, "case:drawers");
		List<Aisle> places = SlotPicker.pick(aisles, count, seed, "case:aisles");
		SplittableRandom random = SlotPicker.random(seed, "case:marks");
		List<CaseFile> files = new ArrayList<>();

		for (int i = 0; i < count; i++) {
			Matcher drawer = DRAWER.matcher(cards.get(i));

			if (!drawer.matches()) {
				throw new IllegalStateException("not a drawer: " + cards.get(i));
			}

			String letters = LETTERS[Integer.parseInt(drawer.group(2)) - 1];
			int year = FIRST_YEAR[Integer.parseInt(drawer.group(1)) - 1] + random.nextInt(YEARS);
			int letter = random.nextInt(letters.length());
			Aisle aisle = places.get(i);
			int first = aisle.zone().min().getZ() + FROM_END;
			int last = aisle.zone().max().getZ() - FROM_END;
			files.add(new CaseFile(i + 1, year, letters.substring(letter, letter + 1), cards.get(i), aisle.bay(), aisle.number(), random.nextBoolean(),
					first + random.nextInt(Math.max(1, last - first + 1)), aisle.zone().min().getY() + 1));
		}

		return List.copyOf(files);
	}

	/** The bays of the mobile stacks of a map, by their number. */
	public static Map<Integer, MapZone> bays(MapTemplate map) {
		Map<Integer, MapZone> bays = new LinkedHashMap<>();
		map.zones().values().stream().sorted(Comparator.comparing(MapZone::id)).forEach(zone -> {
			Matcher name = BAY.matcher(zone.id());

			if (name.matches()) {
				bays.put(Integer.parseInt(name.group(1)), zone);
			}
		});
		return bays;
	}

	/** How many carriages a bay has. */
	public static int rows(MapZone bay) {
		return bay.max().getX() - bay.min().getX() + 1 - AISLE;
	}

	/** The aisles between the carriages of a map: the shut ones a file may be in. */
	static List<Aisle> aisles(MapTemplate map) {
		List<Aisle> aisles = new ArrayList<>();
		bays(map).forEach((number, zone) -> {
			for (int aisle = 1; aisle < rows(zone); aisle++) {
				aisles.add(new Aisle(number, aisle, zone));
			}
		});
		return aisles;
	}

	/** Its shelf mark, as the slip has it. */
	public String mark() {
		return this.year + "-" + this.letter;
	}

	/** The carriage it stands in, from 1. */
	public int row() {
		return this.east ? this.aisle : this.aisle + 1;
	}

	/** Where its card says it is: the bay and the aisle. */
	public Component place() {
		return Component.translatable("trial.polnoch.case.place", this.bay, this.aisle, this.aisle + 1);
	}

	/** The years of a drawer's cabinet, as the plate over it has them. */
	public static Component years(String drawer) {
		Matcher name = DRAWER.matcher(drawer);
		int first = name.matches() ? FIRST_YEAR[Integer.parseInt(name.group(1)) - 1] : 0;
		return Component.literal(first + "–" + (first + YEARS - 1));
	}

	/** The letters of a drawer, as its plate has them. */
	public static Component letters(String drawer) {
		Matcher name = DRAWER.matcher(drawer);
		String letters = name.matches() ? LETTERS[Integer.parseInt(name.group(2)) - 1] : "";
		return Component.literal(letters.isEmpty() ? "" : letters.charAt(0) + "–" + letters.charAt(letters.length() - 1));
	}
}
