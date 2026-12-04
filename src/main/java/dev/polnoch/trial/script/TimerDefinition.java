package dev.polnoch.trial.script;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * A named timer. It fires a {@code timer_fired} event after {@code seconds}; actions start and stop it.
 *
 * @param id        id unique within the trial
 * @param seconds   delay
 * @param repeat    start again after firing
 * @param autostart start when the round starts playing
 */
public record TimerDefinition(String id, double seconds, boolean repeat, boolean autostart) {
	public static final Codec<TimerDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<TimerDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("id", Codec.STRING).forGetter(TimerDefinition::id),
			PolnochCodecs.field("seconds", Codec.DOUBLE).forGetter(TimerDefinition::seconds),
			PolnochCodecs.optional("repeat", Codec.BOOL, false).forGetter(TimerDefinition::repeat),
			PolnochCodecs.optional("autostart", Codec.BOOL, false).forGetter(TimerDefinition::autostart)
	).apply(instance, TimerDefinition::new)));

	/** Delay in ticks, at least one. */
	public int ticks() {
		return Math.max(1, (int) Math.round(this.seconds * 20));
	}

	public void validate(String path, Checks checks) {
		checks.require(this.seconds > 0 && this.seconds <= 3600, path + ".seconds", "must be between 0 and 3600 (exclusive of 0), got " + Checks.format(this.seconds));
	}
}
