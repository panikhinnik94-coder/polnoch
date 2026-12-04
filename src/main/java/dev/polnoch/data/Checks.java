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
