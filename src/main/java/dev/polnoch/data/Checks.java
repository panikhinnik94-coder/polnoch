package dev.polnoch.data;

import java.util.ArrayList;
import java.util.List;

/** Collects validation problems as "field.path: what is wrong" messages. */
public final class Checks {
	private final List<String> problems = new ArrayList<>();

	public Checks range(String path, double value, double min, double max) {
		if (!(value >= min && value <= max)) {
			this.problems.add(path + ": must be between " + format(min) + " and " + format(max) + ", got " + format(value));
		}

		return this;
	}

	public Checks positive(String path, double value) {
		if (!(value > 0)) {
			this.problems.add(path + ": must be greater than 0, got " + format(value));
		}

		return this;
	}

	public Checks notNegative(String path, double value) {
		if (!(value >= 0)) {
			this.problems.add(path + ": must not be negative, got " + format(value));
		}

		return this;
	}

	/** {@code value} must not exceed the value of another field. */
	public Checks atMost(String path, double value, String limitPath, double limit) {
		if (value > limit) {
			this.problems.add(path + ": must not be greater than " + limitPath + " (" + format(limit) + "), got " + format(value));
		}

		return this;
	}

	/** {@code value} must be strictly below the value of another field. */
	public Checks lessThan(String path, double value, String limitPath, double limit) {
		if (!(value < limit)) {
			this.problems.add(path + ": must be less than " + limitPath + " (" + format(limit) + "), got " + format(value));
		}

		return this;
	}

	/** Records a problem with the field at {@code path} unless {@code ok}. */
	public Checks require(boolean ok, String path, String message) {
		if (!ok) {
			this.problems.add(path + ": " + message);
		}

		return this;
	}

	public Checks problem(String path, String message) {
		this.problems.add(path + ": " + message);
		return this;
	}

	/** Adds problems found by another check, each prefixed with {@code path}. */
	public Checks nested(String path, List<String> nested) {
		for (String problem : nested) {
			this.problems.add(path + "." + problem);
		}

		return this;
	}

	public boolean isEmpty() {
		return this.problems.isEmpty();
	}

	public List<String> problems() {
		return List.copyOf(this.problems);
	}

	/** Formats 6.0 as "6" and 0.35 as "0.35". */
	public static String format(double value) {
		if (value == Math.rint(value) && Math.abs(value) < 1.0e15) {
			return Long.toString((long) value);
		}

		return Double.toString(value);
	}
}
