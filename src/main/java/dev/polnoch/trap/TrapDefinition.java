package dev.polnoch.trap;

import java.util.List;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * The numbers of a kind of trap (stage 7): content type {@code trap}, files {@code data/<ns>/polnoch/trap/<kind>.json}
 * (docs/BIBLE.md, «Числа ловушек»). Which fields a kind needs:
 *
 * <ul>
 * <li>{@code bear_trap}: {@code noise} (the snap), {@code damage_percent}, {@code hold_seconds} (a teammate opens it),
 *     {@code lockpick_seconds} (the trapped player picks it open alone); v0.5.1 — {@code self_release_seconds} (the trapped
 *     player works the jaws apart alone, with bare hands), {@code struggle_noise} (the rattle of that, every half second)
 *     and {@code hands_seconds} (an armed trap sprung by hand, the hands key: quiet and slow); v0.6.5 —
 *     {@code enemy_seconds} (how long its jaws hold an enemy that steps in);</li>
 * <li>{@code gas}: {@code noise} (the hiss), {@code range} (how close sets it off), {@code radius} (of the cloud),
 *     {@code seconds} (how long the cloud hangs), {@code cloud_seconds} (how long it clouds whoever is in it),
 *     {@code hold_seconds} (turning the valve shut before it goes); v0.6.5 — {@code enemy_seconds} (how long an enemy
 *     that breathed it goes slowly after its last breath);</li>
 * <li>{@code doll}: {@code noise} (the scream), {@code range} (walking up), {@code crouch_range} (crouching up),
 *     {@code cooldown_seconds} (between screams), {@code hold_seconds} (silencing it);</li>
 * <li>{@code bell}: {@code noise} (the ring), {@code hold_seconds} (taking it down);</li>
 * <li>{@code firecracker}: {@code noise} (the bang), {@code stun_seconds} (the one who set it off — v0.6.5: an enemy
 *     too), {@code hold_seconds} (cutting the wire);</li>
 * <li>v0.6.4, the hospital's own — {@code tray}: {@code noise} (the clatter), {@code hands_seconds} (the tray taken off
 *     the gurney by hand, the hands key);</li>
 * <li>{@code spring_door}: {@code noise} (the slam), {@code seconds} (how long the door stands open before it slams),
 *     {@code hold_seconds} (unhooking the spring);</li>
 * <li>{@code motion_sensor}: {@code range} (moving in front of it), {@code crouch_range} (creeping), {@code seconds} (the
 *     lamp burns this long after the last movement it saw), {@code radius} (how far the lamp lights), {@code hold_seconds}
 *     (cutting its wire);</li>
 * <li>{@code phone}: {@code noise} (each ring), {@code range} (walking up), {@code crouch_range} (creeping up),
 *     {@code seconds} (how long it rings), {@code radius} (how far away an orderly still hears the call and comes),
 *     {@code cooldown_seconds} (before it can ring again), {@code hold_seconds} (the receiver taken off the hook: it rings
 *     no more);</li>
 * <li>{@code doll_locker}: {@code noise} (the scream), {@code cooldown_seconds} (between screams), {@code hands_seconds}
 *     (the doll taken out of the locker by hand, the hands key);</li>
 * <li>stage 17, the archive's own — {@code noise_book}: {@code noise} (the bang), {@code hold_seconds} (the clapper eased
 *     out).</li>
 * </ul>
 * A field the kind does not use is an error, as is a missing one it needs.
 */
public record TrapDefinition(TrapKind kind, Optional<Double> noise, Optional<Double> range, Optional<Double> crouchRange, Optional<Double> radius,
		Optional<Double> damagePercent, Optional<Double> holdSeconds, Optional<Double> lockpickSeconds, Optional<Double> seconds,
		Optional<Double> cloudSeconds, Optional<Double> stunSeconds, Optional<Double> cooldownSeconds, Optional<Double> selfReleaseSeconds,
		Optional<Double> struggleNoise, Optional<Double> handsSeconds, Optional<Double> enemySeconds) {
	public static final Codec<TrapDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<TrapDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("kind", TrapKind.CODEC).forGetter(TrapDefinition::kind),
			PolnochCodecs.optional("noise", Codec.DOUBLE).forGetter(TrapDefinition::noise),
			PolnochCodecs.optional("range", Codec.DOUBLE).forGetter(TrapDefinition::range),
			PolnochCodecs.optional("crouch_range", Codec.DOUBLE).forGetter(TrapDefinition::crouchRange),
			PolnochCodecs.optional("radius", Codec.DOUBLE).forGetter(TrapDefinition::radius),
			PolnochCodecs.optional("damage_percent", Codec.DOUBLE).forGetter(TrapDefinition::damagePercent),
			PolnochCodecs.optional("hold_seconds", Codec.DOUBLE).forGetter(TrapDefinition::holdSeconds),
			PolnochCodecs.optional("lockpick_seconds", Codec.DOUBLE).forGetter(TrapDefinition::lockpickSeconds),
			PolnochCodecs.optional("seconds", Codec.DOUBLE).forGetter(TrapDefinition::seconds),
			PolnochCodecs.optional("cloud_seconds", Codec.DOUBLE).forGetter(TrapDefinition::cloudSeconds),
			PolnochCodecs.optional("stun_seconds", Codec.DOUBLE).forGetter(TrapDefinition::stunSeconds),
			PolnochCodecs.optional("cooldown_seconds", Codec.DOUBLE).forGetter(TrapDefinition::cooldownSeconds),
			PolnochCodecs.optional("self_release_seconds", Codec.DOUBLE).forGetter(TrapDefinition::selfReleaseSeconds),
			PolnochCodecs.optional("struggle_noise", Codec.DOUBLE).forGetter(TrapDefinition::struggleNoise),
			PolnochCodecs.optional("hands_seconds", Codec.DOUBLE).forGetter(TrapDefinition::handsSeconds),
			PolnochCodecs.optional("enemy_seconds", Codec.DOUBLE).forGetter(TrapDefinition::enemySeconds)
	).apply(instance, TrapDefinition::new)));

	/** Rules a codec cannot express: the fields of the kind, and their ranges. */
	public List<String> validate() {
		Checks checks = new Checks();
		List<String> needed = switch (this.kind) {
			case BEAR_TRAP -> List.of("noise", "damage_percent", "hold_seconds", "lockpick_seconds", "self_release_seconds", "struggle_noise", "hands_seconds",
					"enemy_seconds");
			case GAS -> List.of("noise", "range", "radius", "seconds", "cloud_seconds", "hold_seconds", "enemy_seconds");
			case DOLL -> List.of("noise", "range", "crouch_range", "cooldown_seconds", "hold_seconds");
			case BELL -> List.of("noise", "hold_seconds");
			case FIRECRACKER -> List.of("noise", "stun_seconds", "hold_seconds");
			case TRAY -> List.of("noise", "hands_seconds");
			case SPRING_DOOR -> List.of("noise", "seconds", "hold_seconds");
			case MOTION_SENSOR -> List.of("range", "crouch_range", "seconds", "radius", "hold_seconds");
			case PHONE -> List.of("noise", "range", "crouch_range", "seconds", "radius", "cooldown_seconds", "hold_seconds");
			case DOLL_LOCKER -> List.of("noise", "cooldown_seconds", "hands_seconds");
			case NOISE_BOOK -> List.of("noise", "hold_seconds");
		};
		field(checks, needed, "noise", this.noise, 0, 128);
		field(checks, needed, "range", this.range, 0.5, 16);
		field(checks, needed, "crouch_range", this.crouchRange, 0, 16);
		// The phone's radius is how far away its call reaches an orderly, not a cloud: it may be the size of a floor.
		field(checks, needed, "radius", this.radius, 0.5, this.kind == TrapKind.PHONE ? 128 : 16);
		field(checks, needed, "damage_percent", this.damagePercent, 0, 100);
		field(checks, needed, "hold_seconds", this.holdSeconds, 0.1, 30);
		field(checks, needed, "lockpick_seconds", this.lockpickSeconds, 0.1, 30);
		field(checks, needed, "seconds", this.seconds, 0.5, 120);
		field(checks, needed, "cloud_seconds", this.cloudSeconds, 0.5, 120);
		field(checks, needed, "stun_seconds", this.stunSeconds, 0.1, 30);
		field(checks, needed, "cooldown_seconds", this.cooldownSeconds, 0.5, 600);
		field(checks, needed, "self_release_seconds", this.selfReleaseSeconds, 0.1, 60);
		field(checks, needed, "struggle_noise", this.struggleNoise, 0, 128);
		field(checks, needed, "hands_seconds", this.handsSeconds, 0.1, 60);
		field(checks, needed, "enemy_seconds", this.enemySeconds, 0.5, 60);
		this.crouchRange.ifPresent(crouch -> this.range.ifPresent(walk -> checks.atMost("crouch_range", crouch, "range", walk)));
		return checks.problems();
	}

	private void field(Checks checks, List<String> needed, String name, Optional<Double> value, double min, double max) {
		if (needed.contains(name)) {
			checks.require(value.isPresent(), name, "a " + this.kind.id() + " needs " + name);
		} else if (value.isPresent()) {
			checks.problem(name, "is not used by a " + this.kind.id());
		}

		value.ifPresent(number -> checks.range(name, number, min, max));
	}

	public double noiseRadius() {
		return this.noise.orElse(0.0);
	}

	public int holdTicks() {
		return ticks(this.holdSeconds.orElse(2.0));
	}

	public int lockpickTicks() {
		return ticks(this.lockpickSeconds.orElse(5.0));
	}

	/** v0.5.1: the trapped player alone, bare hands. */
	public int selfReleaseTicks() {
		return ticks(this.selfReleaseSeconds.orElse(9.0));
	}

	/** v0.5.1: the rattle of the jaws worked apart, every half second (0 — quiet). */
	public double struggleRadius() {
		return this.struggleNoise.orElse(0.0);
	}

	/** v0.5.1: an armed trap sprung by hand (the hands key). */
	public int handsTicks() {
		return ticks(this.handsSeconds.orElse(6.0));
	}

	public int stunTicks() {
		return ticks(this.stunSeconds.orElse(3.0));
	}

	/** v0.6.5: a bear trap holds an enemy this long; an enemy that breathed gas goes slowly this long after. */
	public int enemyTicks() {
		return ticks(this.enemySeconds.orElse(6.0));
	}

	public int cooldownTicks() {
		return ticks(this.cooldownSeconds.orElse(15.0));
	}

	public int cloudTicks() {
		return ticks(this.seconds.orElse(10.0));
	}

	/** v0.6.4: {@code seconds} of a spring door, a motion sensor or a phone (what it means — in the kind's line above). */
	public int durationTicks() {
		return ticks(this.seconds.orElse(3.0));
	}

	private static int ticks(double seconds) {
		return Math.max(1, (int) Math.round(seconds * 20));
	}
}
