import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import jdk.jfr.consumer.RecordedClass;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedMethod;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;

/**
 * v0.6.3 (Issue #24, «займись плотно оптимизацией»): what a Java Flight Recording of a test run says about the mod — run
 * by CI after the server GameTests, the night runs and the client test, with the JDK alone (a single source file):
 *
 * <pre>
 *     java tools/ci/JfrReport.java build/run/gameTest/polnoch.jfr [--thread "Server thread"]... [--top 25]
 * </pre>
 *
 * <ul>
 *     <li>For each thread asked for (the busiest threads of the mod when none is): its samples; the methods of the mod on
 *     its stack most often (inclusive: a method anywhere in the stack counts once a sample); where the mod's time goes
 *     (the first frame of the mod from the top of the stack, with the method of the game or the JDK it was in when that
 *     is not the mod's own); the methods that ran.</li>
 *     <li>The slow ticks of the rounds ({@code polnoch.SlowTick}, marked by the mod's TickBudget: a playing tick of 10 ms
 *     or more): which part of the round took the most of them, the pauses of the garbage collector that fell into them,
 *     and what the server thread did in them — the samples of its stack inside the ticks; then the slowest ticks one by
 *     one.</li>
 *     <li>The memory the mod's code allocates (the samples of the allocations, weighted, by the first frame of the mod)
 *     and the pauses of the garbage collector.</li>
 * </ul>
 *
 * A frame is the mod's when its class is in {@code dev.polnoch} or it is a mixin handler of the mod ({@code polnoch$} in
 * the method's name). The sampling misses short spikes one by one: the slow ticks gather them.
 */
public final class JfrReport {
	private static final String MOD = "dev.polnoch.";
	private static final int SLOWEST_SHOWN = 12;

	private JfrReport() {
	}

	/** The samples of one thread, or of the slow ticks. */
	private static final class Samples {
		long samples;
		long modSamples;
		final Map<String, Long> inclusive = new HashMap<>();
		final Map<String, Long> first = new HashMap<>();
		final Map<String, Map<String, Long>> firstIn = new HashMap<>();
		final Map<String, Long> innermost = new HashMap<>();
	}

	/** A slow tick: its span on its thread, and the samples of that thread inside it. */
	private static final class Window {
		long start;
		long end;
		long thread;
		String round;
		long tick;
		String parts;
		String work;
		long gcNanos;
		int samples;
		final Map<String, Long> sites = new HashMap<>();
		/** What the thread waited for in the tick: class loading, locks, parking, files, native code; nanoseconds by kind. */
		final Map<String, Long> waits = new HashMap<>();
		/** The classes loaded in the tick, by package. */
		final Map<String, Long> classes = new HashMap<>();

		double millis() {
			return (this.end - this.start) / 1.0e6;
		}
	}

	/** A pause of the garbage collector. */
	private record Pause(long start, long end) {
	}

	/** Something a thread waited for: a class loaded, a lock, a park, a file, a native call (an instant for a native sample). */
	private record Wait(long thread, long start, long end, String kind, String what) {
	}

	/** The events of the waits, by their kind as the report names it. */
	private static final Map<String, String> WAITS = Map.of(
			"jdk.ClassLoad", "class loading",
			"jdk.JavaMonitorEnter", "a lock",
			"jdk.ThreadPark", "parked",
			"jdk.ThreadSleep", "sleeping",
			"jdk.FileRead", "file reads",
			"jdk.FileWrite", "file writes",
			"jdk.FileForce", "file sync",
			"jdk.NativeMethodSample", "native code");

	public static void main(String[] args) throws IOException {
		if (args.length == 0) {
			System.err.println("usage: java tools/ci/JfrReport.java FILE.jfr [--thread NAME]... [--top N]");
			System.exit(2);
		}

		Path file = Path.of(args[0]);
		List<String> threads = new ArrayList<>();
		int top = 25;

		for (int i = 1; i < args.length; i++) {
			switch (args[i]) {
				case "--thread" -> threads.add(args[++i]);
				case "--top" -> top = Integer.parseInt(args[++i]);
				default -> throw new IllegalArgumentException("unknown argument " + args[i]);
			}
		}

		if (!Files.exists(file)) {
			System.out.println("No recording at " + file + " (the run was not profiled, or did not end).");
			return;
		}

		// The first pass: the slow ticks, the pauses of the collector, what the threads waited for.
		List<Window> windows = new ArrayList<>();
		List<Pause> pauses = new ArrayList<>();
		List<Wait> waits = new ArrayList<>();

		try (RecordingFile recording = new RecordingFile(file)) {
			while (recording.hasMoreEvents()) {
				RecordedEvent event = recording.readEvent();

				switch (event.getEventType().getName()) {
					case "polnoch.SlowTick" -> {
						Window window = new Window();
						window.start = nanos(event.getStartTime());
						window.end = nanos(event.getEndTime());
						window.thread = event.getThread() == null ? -1 : event.getThread().getJavaThreadId();
						window.round = event.getString("round");
						window.tick = event.getLong("tick");
						window.parts = event.getString("parts");
						window.work = event.getString("work");
						windows.add(window);
					}
					case "jdk.GCPhasePause" -> pauses.add(new Pause(nanos(event.getStartTime()), nanos(event.getEndTime())));
					default -> {
						String kind = WAITS.get(event.getEventType().getName());

						if (kind != null) {
							RecordedThread thread = event.getEventType().getName().equals("jdk.NativeMethodSample") ? event.getThread("sampledThread") : event.getThread();

							if (thread != null) {
								waits.add(new Wait(thread.getJavaThreadId(), nanos(event.getStartTime()), nanos(event.getEndTime()), kind, what(event)));
							}
						}
					}
				}
			}
		}

		windows.sort(Comparator.comparingLong(window -> window.start));

		for (Wait wait : waits) {
			Window window = window(windows, wait.thread(), wait.start());

			if (window == null) {
				continue;
			}

			// A native sample stands for the time between samples: counted as one, in the report's sampling of 20 ms at most.
			long nanos = wait.kind().equals("native code") ? 0L : Math.min(window.end, wait.end()) - wait.start();
			window.waits.merge(wait.kind(), Math.max(0L, nanos), Long::sum);

			if (wait.kind().equals("native code") || wait.kind().equals("class loading")) {
				window.classes.merge(wait.kind().equals("native code") ? "native: " + wait.what() : wait.what(), 1L, Long::sum);
			}
		}

		for (Window window : windows) {
			for (Pause pause : pauses) {
				long overlap = Math.min(window.end, pause.end()) - Math.max(window.start, pause.start());

				if (overlap > 0) {
					window.gcNanos += overlap;
				}
			}
		}

		// The second pass: the samples, the allocations, the collections.
		Map<String, Samples> byThread = new LinkedHashMap<>();
		Samples inSlowTicks = new Samples();
		Map<String, Long> allocated = new HashMap<>();
		Map<String, Map<String, Long>> allocatedAs = new HashMap<>();
		long allocatedAll = 0;
		long allocatedMod = 0;
		Map<String, long[]> collections = new LinkedHashMap<>();
		long first = Long.MAX_VALUE;
		long last = Long.MIN_VALUE;

		try (RecordingFile recording = new RecordingFile(file)) {
			while (recording.hasMoreEvents()) {
				RecordedEvent event = recording.readEvent();
				long at = nanos(event.getStartTime());
				first = Math.min(first, at);
				last = Math.max(last, at);

				switch (event.getEventType().getName()) {
					case "jdk.ExecutionSample" -> {
						RecordedThread sampled = event.getThread("sampledThread");
						String name = sampled == null ? "?" : String.valueOf(sampled.getJavaName());
						Samples thread = byThread.computeIfAbsent(name, key -> new Samples());
						RecordedStackTrace stack = event.getStackTrace();
						String site = sample(thread, stack);
						Window window = sampled == null ? null : window(windows, sampled.getJavaThreadId(), at);

						if (window != null) {
							sample(inSlowTicks, stack);
							window.samples++;
							window.sites.merge(site == null ? innermost(stack) : site, 1L, Long::sum);
						}
					}
					case "jdk.ObjectAllocationSample" -> {
						long weight = event.getLong("weight");
						allocatedAll += weight;
						RecordedStackTrace stack = event.getStackTrace();
						String site = stack == null ? null : firstModFrame(stack.getFrames());

						if (site != null) {
							allocatedMod += weight;
							allocated.merge(site, weight, Long::sum);
							RecordedClass type = event.getClass("objectClass");
							allocatedAs.computeIfAbsent(site, key -> new HashMap<>()).merge(type == null ? "?" : simple(type.getName()), weight, Long::sum);
						}
					}
					case "jdk.GarbageCollection" -> {
						long[] totals = collections.computeIfAbsent(String.valueOf(event.getString("name")), key -> new long[3]);
						totals[0]++;
						totals[1] += event.getDuration("sumOfPauses").toNanos();
						totals[2] = Math.max(totals[2], event.getDuration("longestPause").toNanos());
					}
					default -> {
					}
				}
			}
		}

		double seconds = Math.max(0.001, (last - first) / 1.0e9);
		System.out.printf(Locale.ROOT, "== JFR profile: %s, %.0f s ==%n", file.getFileName(), seconds);
		long total = byThread.values().stream().mapToLong(thread -> thread.samples).sum();
		System.out.printf(Locale.ROOT, "Execution samples: %d. The threads with the most:%n", total);
		byThread.entrySet().stream().sorted(Comparator.comparingLong((Map.Entry<String, Samples> entry) -> entry.getValue().samples).reversed()).limit(10)
				.forEach(entry -> System.out.printf(Locale.ROOT, "  %7d  %5.1f %%  in the mod %5.1f %% of them  %s%n", entry.getValue().samples,
						100.0 * entry.getValue().samples / Math.max(1, total), 100.0 * entry.getValue().modSamples / Math.max(1, entry.getValue().samples),
						entry.getKey()));

		List<String> shown = new ArrayList<>();

		for (String wanted : threads) {
			byThread.keySet().stream().filter(name -> name.contains(wanted) && !shown.contains(name)).forEach(shown::add);
		}

		if (threads.isEmpty()) {
			byThread.entrySet().stream().filter(entry -> entry.getValue().modSamples > 0)
					.sorted(Comparator.comparingLong((Map.Entry<String, Samples> entry) -> entry.getValue().modSamples).reversed()).limit(4)
					.forEach(entry -> shown.add(entry.getKey()));
		}

		for (String name : shown) {
			Samples thread = byThread.get(name);
			System.out.printf(Locale.ROOT, "%n-- %s: %d samples, %.1f %% of them in the mod --%n", name, thread.samples, 100.0 * thread.modSamples / Math.max(1, thread.samples));
			describe(thread, top);
		}

		slowTicks(windows, inSlowTicks, top);

		System.out.printf(Locale.ROOT, "%nAllocation (sampled, weighted): %.1f MB/s in all, %.1f MB/s by the mod's code. The mod's sites:%n",
				allocatedAll / 1048576.0 / seconds, allocatedMod / 1048576.0 / seconds);
		allocated.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(top).forEach(entry -> {
			Map<String, Long> types = allocatedAs.get(entry.getKey());
			String what = types.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(3)
					.map(type -> type.getKey() + " " + Math.round(100.0 * type.getValue() / entry.getValue()) + " %").reduce((a, b) -> a + ", " + b).orElse("");
			System.out.printf(Locale.ROOT, "  %8.3f MB/s  %s  (%s)%n", entry.getValue() / 1048576.0 / seconds, strip(entry.getKey()), what);
		});

		System.out.println();
		System.out.println("Garbage collection:");

		if (collections.isEmpty()) {
			System.out.println("  none recorded");
		}

		collections.forEach((name, totals) -> System.out.printf(Locale.ROOT, "  %-28s %6d collections, pauses %8.1f ms in all, the longest %6.1f ms%n", name,
				totals[0], totals[1] / 1.0e6, totals[2] / 1.0e6));
	}

	private static void describe(Samples samples, int top) {
		System.out.println("The mod's methods on the stack (inclusive, % of the samples):");
		print(samples.inclusive, samples.samples, top, null);
		System.out.println("Where the mod's time goes (the first frame of the mod from the top; what it was in below it):");
		print(samples.first, samples.samples, top, samples.firstIn);
		System.out.println("The methods that ran (the top of the stack):");
		print(samples.innermost, samples.samples, Math.min(top, 15), null);
	}

	/** The slow ticks of the rounds: what took them, the collector in them, what the thread did in them. */
	private static void slowTicks(List<Window> windows, Samples samples, int top) {
		System.out.println();

		if (windows.isEmpty()) {
			System.out.println("== Slow ticks of the rounds: none marked (no playing tick of 10 ms or more, or no events of the mod in the recording) ==");
			return;
		}

		double millis = windows.stream().mapToDouble(Window::millis).sum();
		System.out.printf(Locale.ROOT, "== Slow ticks of the rounds (10 ms or more): %d, %.0f ms in all, the slowest %.1f ms ==%n", windows.size(), millis,
				windows.stream().mapToDouble(Window::millis).max().orElse(0.0));
		Map<String, List<Double>> blame = new HashMap<>();

		for (Window window : windows) {
			String part = window.parts == null || window.parts.isBlank() ? "?" : window.parts.split(",")[0].trim();
			int space = part.lastIndexOf(' ');
			String name = space > 0 ? part.substring(0, space) : part;
			double partMillis = 0.0;

			try {
				partMillis = space > 0 ? Double.parseDouble(part.substring(space + 1)) : 0.0;
			} catch (NumberFormatException ignored) {
				// Not a number: the part counts without its time.
			}

			blame.computeIfAbsent(name, key -> new ArrayList<>()).add(partMillis);
		}

		System.out.print("The part that took the most of each:");
		blame.entrySet().stream().sorted(Comparator.comparingInt((Map.Entry<String, List<Double>> entry) -> entry.getValue().size()).reversed())
				.forEach(entry -> System.out.printf(Locale.ROOT, " %s %d (up to %.1f ms);", entry.getKey(), entry.getValue().size(),
						entry.getValue().stream().mapToDouble(Double::doubleValue).max().orElse(0.0)));
		System.out.println();
		long withGc = windows.stream().filter(window -> window.gcNanos > 0).count();
		System.out.printf(Locale.ROOT, "Pauses of the garbage collector in them: in %d of the ticks, %.1f ms in all%n", withGc,
				windows.stream().mapToLong(window -> window.gcNanos).sum() / 1.0e6);
		Map<String, Long> waited = new HashMap<>();
		Map<String, Long> loaded = new HashMap<>();

		for (Window window : windows) {
			window.waits.forEach((kind, nanos) -> waited.merge(kind, nanos, Long::sum));
			window.classes.forEach((what, count) -> loaded.merge(what, count, Long::sum));
		}

		if (!waited.isEmpty()) {
			System.out.println("What the thread waited for in them: " + waited.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
					.map(entry -> String.format(Locale.ROOT, "%s %.1f ms", entry.getKey(), entry.getValue() / 1.0e6)).reduce((a, b) -> a + ", " + b).orElse(""));
			System.out.println("The classes loaded and the native code met in them (by package): "
					+ loaded.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(12)
							.map(entry -> entry.getKey() + " " + entry.getValue()).reduce((a, b) -> a + ", " + b).orElse("none"));
		}

		System.out.printf(Locale.ROOT, "Samples of the ticking thread in them: %d, %.1f %% of them in the mod%n", samples.samples,
				100.0 * samples.modSamples / Math.max(1, samples.samples));
		describe(samples, top);
		System.out.printf(Locale.ROOT, "The slowest %d:%n", Math.min(SLOWEST_SHOWN, windows.size()));
		windows.stream().sorted(Comparator.comparingDouble(Window::millis).reversed()).limit(SLOWEST_SHOWN).forEach(window -> {
			String sites = window.sites.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(4)
					.map(site -> strip(site.getKey()) + " " + site.getValue()).reduce((a, b) -> a + ", " + b).orElse("none");
			String waits = window.waits.entrySet().stream().filter(entry -> entry.getValue() > 0 || entry.getKey().equals("native code"))
					.sorted(Map.Entry.<String, Long>comparingByValue().reversed())
					.map(entry -> entry.getKey().equals("native code") ? "native code" : String.format(Locale.ROOT, "%s %.1f ms", entry.getKey(), entry.getValue() / 1.0e6))
					.reduce((a, b) -> a + ", " + b).map(text -> "; waited: " + text).orElse("");
			String classes = window.classes.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(3)
					.map(entry -> entry.getKey() + " " + entry.getValue()).reduce((a, b) -> a + ", " + b).map(text -> " (" + text + ")").orElse("");
			System.out.printf(Locale.ROOT, "  %7.1f ms  %s tick %d: %s%s%s; samples: %s%s%s%n", window.millis(), window.round, window.tick, window.parts,
					window.work == null || window.work.isBlank() ? "" : "; " + window.work,
					window.gcNanos > 0 ? String.format(Locale.ROOT, "; GC %.1f ms", window.gcNanos / 1.0e6) : "", sites, waits, classes);
		});
	}

	/** The slow tick of a thread a moment falls in, or {@code null}. */
	private static Window window(List<Window> windows, long thread, long at) {
		int low = 0;
		int high = windows.size() - 1;
		int found = -1;

		while (low <= high) {
			int middle = (low + high) >>> 1;

			if (windows.get(middle).start <= at) {
				found = middle;
				low = middle + 1;
			} else {
				high = middle - 1;
			}
		}

		// Ticks of different rounds do not overlap (one server thread): the latest that began is the one.
		for (int i = found; i >= 0 && i >= found - 4; i--) {
			Window window = windows.get(i);

			if (window.thread == thread && at <= window.end) {
				return window;
			}
		}

		return null;
	}

	/** What a wait was for: the package of the class loaded, the class of the lock, the file, the native method. */
	private static String what(RecordedEvent event) {
		try {
			switch (event.getEventType().getName()) {
				case "jdk.ClassLoad" -> {
					RecordedClass loaded = event.getClass("loadedClass");
					String name = loaded == null ? "?" : loaded.getName();
					int dot = name.lastIndexOf('.');
					return dot > 0 ? name.substring(0, dot) : name;
				}
				case "jdk.JavaMonitorEnter" -> {
					RecordedClass monitor = event.getClass("monitorClass");
					return monitor == null ? "?" : simple(monitor.getName());
				}
				case "jdk.FileRead", "jdk.FileWrite", "jdk.FileForce" -> {
					return String.valueOf(event.getString("path"));
				}
				case "jdk.NativeMethodSample" -> {
					RecordedStackTrace stack = event.getStackTrace();
					return stack == null || stack.getFrames().isEmpty() ? "?" : shortName(name(stack.getFrames().getFirst().getMethod()));
				}
				default -> {
					return "";
				}
			}
		} catch (IllegalArgumentException | NullPointerException e) {
			return "?";
		}
	}

	private static long nanos(Instant instant) {
		return instant.getEpochSecond() * 1_000_000_000L + instant.getNano();
	}

	/**
	 * Adds one sample: the mod's methods in it, the first of them from the top (with what it was in), the method that ran.
	 * Returns the first frame of the mod, {@code null} when the sample has none.
	 */
	private static String sample(Samples samples, RecordedStackTrace stack) {
		samples.samples++;

		if (stack == null) {
			return null;
		}

		Set<String> seen = new HashSet<>();
		String firstMod = null;
		String below = null;
		String innermost = null;

		for (RecordedFrame frame : stack.getFrames()) {
			if (!frame.isJavaFrame()) {
				continue;
			}

			String method = name(frame.getMethod());

			if (method == null) {
				continue;
			}

			if (innermost == null) {
				innermost = method;
			}

			if (isMod(method)) {
				seen.add(method);

				if (firstMod == null) {
					firstMod = method;
				}
			} else if (firstMod == null && below == null) {
				// The innermost frame that is not the mod's: what the mod called that took the time.
				below = method;
			}
		}

		if (innermost != null) {
			samples.innermost.merge(innermost, 1L, Long::sum);
		}

		if (firstMod == null) {
			return null;
		}

		samples.modSamples++;

		for (String method : seen) {
			samples.inclusive.merge(method, 1L, Long::sum);
		}

		samples.first.merge(firstMod, 1L, Long::sum);

		if (below != null) {
			samples.firstIn.computeIfAbsent(firstMod, key -> new HashMap<>()).merge(below, 1L, Long::sum);
		}

		return firstMod;
	}

	private static String innermost(RecordedStackTrace stack) {
		if (stack != null) {
			for (RecordedFrame frame : stack.getFrames()) {
				if (frame.isJavaFrame() && frame.getMethod() != null) {
					return name(frame.getMethod());
				}
			}
		}

		return "?";
	}

	private static String firstModFrame(List<RecordedFrame> frames) {
		for (RecordedFrame frame : frames) {
			if (frame.isJavaFrame()) {
				String method = name(frame.getMethod());

				if (method != null && isMod(method)) {
					return method;
				}
			}
		}

		return null;
	}

	private static boolean isMod(String method) {
		return method.startsWith(MOD) || method.contains("polnoch$");
	}

	/** {@code package.Class.method}, without the hidden classes of lambdas ({@code Class$$Lambda/0x…}). */
	private static String name(RecordedMethod method) {
		if (method == null || method.getType() == null) {
			return null;
		}

		String type = method.getType().getName();
		int lambda = type.indexOf("$$Lambda");

		if (lambda >= 0) {
			type = type.substring(0, lambda);
		}

		return type + "." + method.getName();
	}

	/** A type as Java writes it: {@code double[]}, {@code Vec3}, {@code Object[]}. */
	private static String simple(String type) {
		int dims = 0;

		while (dims < type.length() && type.charAt(dims) == '[') {
			dims++;
		}

		String base = type.substring(dims);

		if (dims > 0) {
			base = switch (base) {
				case "Z" -> "boolean";
				case "B" -> "byte";
				case "C" -> "char";
				case "S" -> "short";
				case "I" -> "int";
				case "J" -> "long";
				case "F" -> "float";
				case "D" -> "double";
				default -> base.startsWith("L") && base.endsWith(";") ? base.substring(1, base.length() - 1) : base;
			};
		}

		int dot = base.lastIndexOf('.');
		return (dot >= 0 ? base.substring(dot + 1) : base) + "[]".repeat(dims);
	}

	private static void print(Map<String, Long> counts, long samples, int top, Map<String, Map<String, Long>> within) {
		counts.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(top).forEach(entry -> {
			String note = "";

			if (within != null && within.containsKey(entry.getKey())) {
				note = within.get(entry.getKey()).entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(2)
						.map(inner -> shortName(inner.getKey()) + " " + Math.round(100.0 * inner.getValue() / entry.getValue()) + " %")
						.reduce((a, b) -> a + ", " + b).map(text -> "  <- in " + text).orElse("");
			}

			System.out.printf(Locale.ROOT, "  %5.1f %%  %6d  %s%s%n", 100.0 * entry.getValue() / Math.max(1, samples), entry.getValue(), strip(entry.getKey()), note);
		});
	}

	/** The mod's methods without {@code dev.polnoch.}. */
	private static String strip(String method) {
		return method.startsWith(MOD) ? method.substring(MOD.length()) : method;
	}

	/** The class (without its package) and the method. */
	private static String shortName(String method) {
		int dot = method.lastIndexOf('.', method.lastIndexOf('.') - 1);
		return dot >= 0 ? method.substring(dot + 1) : method;
	}
}
