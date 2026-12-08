package dev.polnoch.interaction;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import dev.polnoch.objective.UseResult;

/**
 * One thing a player can do with what they aim at: open a door, pick up a fuse, help a teammate up. The same
 * description serves blocks and entities. An interaction is either instant (it happens on the click) or held: the
 * player holds the use button for {@link #holdTicks()} ticks while a progress ring fills; a short click can do
 * something else ({@link #tap}). Damage, walking away and the target changing interrupt a hold.
 *
 * <p>Built with {@link #instant} or {@link #hold}; the {@link InteractionManager} runs the lifecycle.
 */
public final class Interaction {
	private final Component hint;
	private final Component label;
	private final int holdTicks;
	private final Function<ServerPlayer, UseResult> instant;
	private final Consumer<ServerPlayer> tap;
	private final Consumer<ServerPlayer> complete;
	private final BiConsumer<ServerPlayer, Double> progress;
	private final BiConsumer<ServerPlayer, Double> cancel;
	private final Predicate<ServerPlayer> valid;
	private final Predicate<ServerPlayer> finished;
	private final double range;
	private final Object key;

	private Interaction(Builder builder) {
		this.hint = builder.hint;
		this.label = builder.label;
		this.holdTicks = builder.holdTicks;
		this.instant = builder.instant;
		this.tap = builder.tap;
		this.complete = builder.complete;
		this.progress = builder.progress;
		this.cancel = builder.cancel;
		this.valid = builder.valid;
		this.finished = builder.finished;
		this.range = builder.range;
		this.key = builder.key;
	}

	/** Happens at once on the click; {@code action} says whether the block still does its own thing. */
	public static Builder instant(Object key, Component hint, Function<ServerPlayer, UseResult> action) {
		Builder builder = new Builder(key, hint);
		builder.instant = action;
		return builder;
	}

	/** Happens after holding the button for {@code ticks}; {@code label} is shown next to the ring. */
	public static Builder hold(Object key, Component hint, Component label, int ticks, Consumer<ServerPlayer> complete) {
		Builder builder = new Builder(key, hint);
		builder.label = label;
		builder.holdTicks = Math.max(1, ticks);
		builder.complete = complete;
		return builder;
	}

	/** What the player sees under the crosshair: "[ПКМ] open the door". */
	public Component hint() {
		return this.hint;
	}

	/** What the player sees next to the ring while holding. */
	public Component label() {
		return this.label;
	}

	public boolean isInstant() {
		return this.instant != null;
	}

	public int holdTicks() {
		return this.holdTicks;
	}

	public boolean hasTap() {
		return this.tap != null;
	}

	/**
	 * Identifies what this interaction does (the door at a position, reviving a player): a new interaction for the same
	 * target with the same key continues a hold instead of starting over.
	 */
	public Object key() {
		return this.key;
	}

	/** Farthest the player's eyes may be from the target while holding. */
	public double range() {
		return this.range;
	}

	UseResult runInstant(ServerPlayer player) {
		return this.instant.apply(player);
	}

	void runTap(ServerPlayer player) {
		this.tap.accept(player);
	}

	void runComplete(ServerPlayer player) {
		this.complete.accept(player);
	}

	void runProgress(ServerPlayer player, double fraction) {
		if (this.progress != null) {
			this.progress.accept(player, fraction);
		}
	}

	void runCancel(ServerPlayer player, double fraction) {
		if (this.cancel != null) {
			this.cancel.accept(player, fraction);
		}
	}

	boolean stillValid(ServerPlayer player) {
		return this.valid == null || this.valid.test(player);
	}

	/** Whether the hold is over before its time, done (stage 15: a winch turned by two is turned). */
	boolean finished(ServerPlayer player) {
		return this.finished != null && this.finished.test(player);
	}

	public static final class Builder {
		private final Object key;
		private final Component hint;
		private Component label = Component.empty();
		private int holdTicks;
		private Function<ServerPlayer, UseResult> instant;
		private Consumer<ServerPlayer> tap;
		private Consumer<ServerPlayer> complete;
		private BiConsumer<ServerPlayer, Double> progress;
		private BiConsumer<ServerPlayer, Double> cancel;
		private Predicate<ServerPlayer> valid;
		private Predicate<ServerPlayer> finished;
		private double range = 6.0;

		private Builder(Object key, Component hint) {
			this.key = key;
			this.hint = hint;
		}

		/** A short click (released within {@link InteractionManager#TAP_TICKS} ticks) does this instead of the hold. */
		public Builder tap(Consumer<ServerPlayer> action) {
			this.tap = action;
			return this;
		}

		/** Called every tick of the hold with the share done (0–1). */
		public Builder progress(BiConsumer<ServerPlayer, Double> action) {
			this.progress = action;
			return this;
		}

		/** Called when the hold stops before the end (released or interrupted), with the share done. */
		public Builder cancel(BiConsumer<ServerPlayer, Double> action) {
			this.cancel = action;
			return this;
		}

		/** Checked every tick of the hold; when it fails, the hold is interrupted. */
		public Builder valid(Predicate<ServerPlayer> check) {
			this.valid = check;
			return this;
		}

		/**
		 * Checked every tick of the hold; when it holds, the hold ends as done (its action runs) — for a hold whose end
		 * is not its own (stage 15: the lift's winch is done when the team has turned it, whoever held longer).
		 */
		public Builder finishWhen(Predicate<ServerPlayer> check) {
			this.finished = check;
			return this;
		}

		public Builder range(double blocks) {
			this.range = blocks;
			return this;
		}

		public Interaction build() {
			return new Interaction(this);
		}

		public Optional<Interaction> optional() {
			return Optional.of(build());
		}
	}
}
