package dev.polnoch.client.enemy;

import java.util.Locale;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;

import dev.polnoch.enemy.EnemyActivity;
import dev.polnoch.enemy.EnemyEntity;
import dev.polnoch.enemy.EnemyGesture;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.enemy.model.Clip;

/**
 * Plays the animations of one enemy on a client (stage 8), from what its brain does (the synced state, activity and
 * gestures of {@link EnemyEntity}) and how it moves. Nothing here is wooden on purpose (docs/ART.md, «Движение»):
 *
 * <ul>
 * <li><b>Walking goes by distance.</b> Standing, walking and running blend by speed; the walk and the run share one
 *     phase that advances with the distance covered, by the length of a stride — the feet never slide, a body that
 *     slows down takes shorter steps, and the steps sound when a foot comes down (the sound keyframes of the clip).</li>
 * <li><b>Every change is a blend.</b> A new base animation (searching, listening, holding someone, stunned ...) fades in
 *     over a quarter of a second from the pose the body had; a gesture (a blow, the shout, a throw) is laid over the
 *     base only where it moves something, and fades out as it ends. Its legs (and its shift of the whole body) count only
 *     as much as the body stands: a blow while running keeps the legs running and the body bobbing.</li>
 * <li><b>A blow lands with the hit.</b> The swing is stretched to the windup the server sent, so its {@code strike}
 *     comes at the moment the hit lands; after it the clip plays at its own speed.</li>
 * <li><b>Nobody moves in step.</b> The idle of every enemy starts at its own point of the loop.</li>
 * <li><b>The body follows the mind.</b> The head turns where the enemy looks, the shoulders take a share of it; the body
 *     leans into a turn the faster it runs.</li>
 * </ul>
 *
 * <p>The client ticks it ({@link EnemyAnimations}) — choices, the phase of the walk, the sounds — and the renderer
 * samples it every frame between two ticks ({@link #sample}).
 */
final class EnemyAnimator {
	/** Speeds, blocks a tick: the walk starts at the first, is full at the second; the run takes over between the others. */
	private static final float WALK_FROM = 0.006F;
	private static final float WALK_FULL = 0.03F;
	private static final float RUN_FROM = 0.15F;
	private static final float RUN_FULL = 0.2F;
	/** Moving at all (a base animation of a standing body gives way to the walk). */
	private static final float MOVING = 0.02F;
	/** How long a new base animation fades in, ticks. */
	private static final float FADE = 5.0F;
	private static final float FADE_STUN = 2.5F;
	/** Degrees of lean per degree a tick of turning and block a tick of speed; the most it leans. */
	private static final float LEAN = 2.3F;
	private static final float LEAN_MAX = 14.0F;
	/** The share of a look the shoulders take (yaw, pitch); the head takes the rest. */
	private static final float TORSO_YAW = 0.3F;
	private static final float TORSO_PITCH = 0.25F;
	private static final float HEAD_LIMIT = 80.0F;
	/** A gesture fades in this fast and out over the last part of its clip, seconds. */
	private static final float GESTURE_IN = 0.06F;
	private static final float GESTURE_OUT = 0.2F;
	/** «Шептун»'s snatch starts this long before its strike, seconds: the hand darts out and back. */
	private static final float STEAL_LEAD = 0.25F;

	private final EnemyEntity entity;
	private final SetIndex index;
	private final SetIndex.Indexed idle;
	private final SetIndex.Indexed walk;
	private final SetIndex.Indexed run;
	private final float idleOffset;
	private final Pose result;
	private final Pose scratch;
	private final Pose layer;
	private final Pose gait;
	private final Pose frozen;

	private boolean placed;
	private double lastX;
	private double lastY;
	private double lastZ;
	private float lastYaw;
	private float speed;
	private float speedO;
	private float phase;
	private float phaseO;
	private float yawRate;
	private float yawRateO;

	private Source base;
	private Source previous;

	private EnemyGesture gesture;
	private SetIndex.Indexed gestureClip;
	private float gestureStart;
	private float gestureWindup;
	private float gestureOffset;
	private float gestureCancel = -1.0F;
	/** Ticks a cancelled gesture takes to fade out. */
	private float gestureCancelFade = 2.0F;
	private int action;

	private String show = "";
	private SetIndex.Indexed showClip;
	private float showTime = -1.0F;

	/** What a base animation is: the walk (by speed) or a clip, from when, how it fades in, how much the head looks around. */
	private static final class Source {
		final SetIndex.Indexed clip;
		final boolean loop;
		final boolean frozen;
		final float start;
		final float fade;
		final float look;

		Source(SetIndex.Indexed clip, boolean loop, boolean frozen, float start, float fade, float look) {
			this.clip = clip;
			this.loop = loop;
			this.frozen = frozen;
			this.start = start;
			this.fade = fade;
			this.look = look;
		}

		boolean walks() {
			return this.clip == null && !this.frozen;
		}

		boolean same(SetIndex.Indexed other, boolean otherLoop) {
			return !this.frozen && this.clip == other && (other == null || this.loop == otherLoop);
		}
	}

	EnemyAnimator(EnemyEntity entity, SetIndex index) {
		this.entity = entity;
		this.index = index;
		this.idle = index.pick("idle");
		this.walk = index.pick("walk");
		this.run = index.pick("run", "walk");
		int bones = index.size();
		this.result = new Pose(bones);
		this.scratch = new Pose(bones);
		this.layer = new Pose(bones);
		this.gait = new Pose(bones);
		this.frozen = new Pose(bones);
		// The idle of every enemy starts at its own point of the loop (the golden ratio spreads the ids).
		float idleLength = this.idle == null ? 1.0F : Math.max(0.05F, this.idle.clip().length());
		this.idleOffset = (entity.getId() * 0.618034F % 1.0F) * idleLength;
		this.base = new Source(null, true, false, entity.tickCount, FADE, 1.0F);
		// A gesture sent before this client saw the enemy is not played.
		this.action = entity.action();
	}

	EnemyEntity entity() {
		return this.entity;
	}

	SetIndex index() {
		return this.index;
	}

	// --- Every tick ---------------------------------------------------------------------------------------------

	void tick(Minecraft client) {
		float now = this.entity.tickCount;
		updateShow();
		EnemyState state = this.entity.animationState();
		EnemyActivity activity = this.entity.animationActivity();
		float phaseBefore = this.phase;
		move();

		// Gestures.
		int sent = this.entity.action();

		if (sent != this.action) {
			this.action = sent;
			startGesture(EnemyGesture.byOrdinal(sent >> 8 & 0xFF), sent & 0xFF, now);
		}

		if (this.gestureClip != null) {
			boolean stopped = activity == EnemyActivity.STUNNED || activity == EnemyActivity.TRAPPED;
			// The swing that grabbed gives way to the hold: its follow-through would lean the face into the held player's.
			boolean caught = this.gesture == EnemyGesture.ATTACK && (activity == EnemyActivity.GRAB || activity == EnemyActivity.DRAG);

			if ((stopped || caught) && this.gestureCancel < 0.0F) {
				this.gestureCancel = now;
				this.gestureCancelFade = stopped ? 2.0F : 4.0F;
			}

			if (gestureLocal(now) >= this.gestureClip.clip().length() || this.gestureCancel >= 0.0F && now - this.gestureCancel >= this.gestureCancelFade) {
				this.gestureClip = null;
				this.gesture = null;
			}
		}

		// The base animation.
		boolean moving = this.speed > MOVING;
		choose(state, activity, moving, now);

		if (client.level != null && this.show.isEmpty()) {
			sounds(client, now, phaseBefore);
		}
	}

	/** The pose held for the turntable or {@code /polnoch enemy pose}: "clip" or "clip@seconds". */
	private void updateShow() {
		String wanted = this.entity.show();

		if (wanted.equals(this.show)) {
			return;
		}

		this.show = wanted;
		this.showClip = null;
		this.showTime = -1.0F;

		if (wanted.isEmpty()) {
			return;
		}

		int at = wanted.indexOf('@');
		this.showClip = this.index.pick(at < 0 ? wanted : wanted.substring(0, at));

		if (at >= 0) {
			try {
				this.showTime = Float.parseFloat(wanted.substring(at + 1));
			} catch (NumberFormatException e) {
				this.showTime = 0.0F;
			}
		}
	}

	/** Speed, the phase of the walk and the rate of turning, from how far the body went since the last tick. */
	private void move() {
		double x = this.entity.getX();
		double y = this.entity.getY();
		double z = this.entity.getZ();
		float yaw = this.entity.yBodyRot;
		double distance = 0.0;

		if (this.placed) {
			double dx = x - this.lastX;
			double dy = this.entity.isNoGravity() ? y - this.lastY : 0.0;
			double dz = z - this.lastZ;
			distance = Math.sqrt(dx * dx + dy * dy + dz * dz);

			if (distance > 2.0) {
				// Teleported: no stride covers that.
				distance = 0.0;
			}
		} else {
			this.lastYaw = yaw;
		}

		this.placed = true;
		this.lastX = x;
		this.lastY = y;
		this.lastZ = z;
		this.speedO = this.speed;
		this.speed += ((float) distance - this.speed) * 0.4F;
		this.phaseO = this.phase;
		float runWeight = weight(this.speed, RUN_FROM, RUN_FULL);
		float walkStride = this.walk == null ? 2.0F : Math.max(0.2F, this.walk.clip().length());
		float runStride = this.run == null ? walkStride : Math.max(0.2F, this.run.clip().length());
		this.phase += (float) distance / Mth.lerp(runWeight, walkStride, runStride);

		if (this.phase > 4096.0F) {
			this.phase -= 4096.0F;
			this.phaseO -= 4096.0F;
		}

		this.yawRateO = this.yawRate;
		this.yawRate += (Mth.wrapDegrees(yaw - this.lastYaw) - this.yawRate) * 0.3F;
		this.lastYaw = yaw;
	}

	private void startGesture(EnemyGesture started, int ticks, float now) {
		SetIndex.Indexed clip = this.index.pick(started.clip());

		if (clip == null) {
			return;
		}

		this.gesture = started;
		this.gestureClip = clip;
		this.gestureStart = now;
		this.gestureCancel = -1.0F;
		this.gestureWindup = started == EnemyGesture.ATTACK ? ticks / 20.0F : 0.0F;
		this.gestureOffset = started == EnemyGesture.STEAL
				? Math.max(0.0F, clip.clip().marker(Clip.STRIKE, clip.clip().length() * 0.5F) - STEAL_LEAD) : 0.0F;
	}

	/**
	 * The base animation for what the brain does: a clip of the activity, else of the state, else the walk. A new one
	 * fades in from the pose the body has.
	 */
	private void choose(EnemyState state, EnemyActivity activity, boolean moving, float now) {
		SetIndex.Indexed clip = null;
		boolean loop = false;
		float look = 1.0F;
		float fade = FADE;

		switch (activity) {
			case STUNNED, TRAPPED -> {
				clip = this.index.pick("stun");
				look = 0.0F;
				fade = FADE_STUN;
			}
			case GRAB -> {
				clip = this.index.pick("grab");
				look = 0.5F;
			}
			case DRAG -> {
				clip = this.index.pick("drag", "grab");
				look = 0.4F;
			}
			case CHECK_SPOT -> clip = this.index.pick("smash") != null ? this.index.pick("alert") : this.index.pick("open");
			case OPEN_DOOR, SWITCH -> clip = this.index.pick("open");
			case BREAK_DOOR -> {
				clip = this.index.pick("smash", "attack");
				loop = true;
			}
			case LISTEN -> clip = this.index.pick("listen");
			case LOOK_AROUND -> clip = moving ? null : this.index.pick("search");
			default -> {
			}
		}

		if (clip == null && !moving) {
			if (state == EnemyState.LISTEN) {
				clip = this.index.pick("listen");
			} else if (state == EnemyState.ALERT) {
				clip = this.index.pick("alert");
			}
		}

		if (clip == null && state == EnemyState.AMBUSH) {
			clip = this.index.pick("ambush");
		}

		if (clip != null && clip.clip().loop() == Clip.Loop.LOOP) {
			loop = true;
		}

		if (this.base.same(clip, loop)) {
			return;
		}

		if (this.previous != null && now - this.base.start < this.base.fade) {
			// Changed again before the last change faded in: start from the pose it has now.
			this.frozen.copy(this.result);
			this.previous = new Source(null, false, true, this.base.start, this.base.fade, this.base.look);
		} else {
			this.previous = this.base;
		}

		this.base = new Source(clip, loop, false, now, fade, look);
	}

	// --- Sounds ------------------------------------------------------------------------------------------------

	private void sounds(Minecraft client, float now, float phaseBefore) {
		if (this.base.walks()) {
			float walkWeight = weight(this.speed, WALK_FROM, WALK_FULL);
			SetIndex.Indexed stepping = weight(this.speed, RUN_FROM, RUN_FULL) >= 0.5F ? this.run : this.walk;

			if (stepping != null && walkWeight >= 0.5F) {
				float length = stepping.clip().length();
				keys(client, stepping.clip(), phaseBefore * length, this.phase * length, true, Math.min(1.0F, walkWeight));
			}
		} else if (!this.base.frozen && this.base.clip != null) {
			float before = (now - 1.0F - this.base.start) / 20.0F;
			float after = (now - this.base.start) / 20.0F;
			keys(client, this.base.clip.clip(), before, after, this.base.loop, 1.0F);
		}

		if (this.gestureClip != null && this.gestureCancel < 0.0F) {
			float before = now - 1.0F < this.gestureStart ? -1.0F : gestureLocal(now - 1.0F);
			keys(client, this.gestureClip.clip(), before, gestureLocal(now), false, 1.0F);
		}
	}

	/** Plays the sound keyframes of {@code clip} between two of its times (unwrapped: a loop may go round in between). */
	private void keys(Minecraft client, Clip clip, float from, float to, boolean loop, float volume) {
		if (clip.sounds().isEmpty() || to <= from) {
			return;
		}

		float length = clip.length();

		if (loop && length > 0.0F) {
			int first = (int) Math.floor(from / length);
			int last = (int) Math.floor(to / length);

			for (int cycle = first; cycle <= last && cycle - first < 4; cycle++) {
				for (Clip.SoundKey key : clip.sounds()) {
					float at = key.time() + cycle * length;

					if (at > from && at <= to) {
						play(client, key, volume);
					}
				}
			}

			return;
		}

		for (Clip.SoundKey key : clip.sounds()) {
			if (key.time() > from && key.time() <= to) {
				play(client, key, volume);
			}
		}
	}

	private void play(Minecraft client, Clip.SoundKey key, float volume) {
		BuiltInRegistries.SOUND_EVENT.getOptional(key.sound()).ifPresent(sound -> {
			float pitch = 0.94F + this.entity.getRandom().nextFloat() * 0.12F;
			client.level.playLocalSound(this.entity.getX(), this.entity.getY(), this.entity.getZ(), sound, SoundSource.HOSTILE, volume, pitch, false);
		});
	}

	// --- Every frame -------------------------------------------------------------------------------------------

	/**
	 * The pose between the last tick and the next ({@code partial} 0–1) into {@code state}; {@code state.yRot} and
	 * {@code state.xRot} must hold where the head looks (the renderer's own extraction does it).
	 */
	void sample(float partial, EnemyRenderState state, boolean upsideDown) {
		float now = this.entity.tickCount + partial;

		if (this.showClip != null) {
			Clip clip = this.showClip.clip();
			this.result.reset();
			this.result.sample(this.showClip, this.showTime >= 0.0F ? Math.min(this.showTime, clip.length()) : looped(clip, now / 20.0F));
			this.result.writeTo(state);
			return;
		}

		float speedNow = Mth.lerp(partial, this.speedO, this.speed);
		float phaseNow = Mth.lerp(partial, this.phaseO, this.phase);
		sampleSource(this.base, now, speedNow, phaseNow, this.result);
		float look = this.base.look;
		float lean = this.base.walks() ? 1.0F : 0.0F;
		float stride = this.base.walks() ? weight(speedNow, WALK_FROM, WALK_FULL) : 0.0F;

		if (this.previous != null && now - this.base.start < this.base.fade) {
			float fade = smooth((now - this.base.start) / this.base.fade);
			sampleSource(this.previous, now, speedNow, phaseNow, this.scratch);
			this.scratch.blend(this.result, fade);
			this.result.copy(this.scratch);
			look = Mth.lerp(fade, this.previous.look, look);
			lean = Mth.lerp(fade, this.previous.walks() ? 1.0F : 0.0F, lean);
			stride = Mth.lerp(fade, this.previous.walks() ? weight(speedNow, WALK_FROM, WALK_FULL) : 0.0F, stride);
		}

		if (this.gestureClip != null) {
			float weight = gestureWeight(now);

			if (weight > 0.0F) {
				this.layer.reset();
				this.layer.sample(this.gestureClip, Math.min(gestureLocal(now), this.gestureClip.clip().length()));
				this.result.overlay(this.layer, weight, this.index.legs, this.index.body, stride);

				if (this.gesture == EnemyGesture.SCREAM || this.gesture == EnemyGesture.THROW) {
					look *= 1.0F - weight;
				}
			}
		}

		if (this.index.body >= 0 && lean > 0.0F) {
			float turning = Mth.lerp(partial, this.yawRateO, this.yawRate);
			this.result.rotation[this.index.body * 3 + 2] += Mth.clamp(-turning * speedNow * LEAN, -LEAN_MAX, LEAN_MAX) * lean;
		}

		if (this.index.head >= 0 && look > 0.0F) {
			float yaw = Mth.clamp(Mth.wrapDegrees(state.yRot), -HEAD_LIMIT, HEAD_LIMIT) * look;
			float pitch = state.xRot * look;

			if (upsideDown) {
				yaw = -yaw;
				pitch = -pitch;
			}

			float headYaw = yaw;
			float headPitch = pitch;

			if (this.index.torso >= 0) {
				this.result.rotation[this.index.torso * 3] += pitch * TORSO_PITCH;
				this.result.rotation[this.index.torso * 3 + 1] += yaw * TORSO_YAW;
				headYaw = yaw * (1.0F - TORSO_YAW);
				headPitch = pitch * (1.0F - TORSO_PITCH);
			}

			this.result.rotation[this.index.head * 3] += headPitch;
			this.result.rotation[this.index.head * 3 + 1] += headYaw;
		}

		this.result.writeTo(state);
	}

	private void sampleSource(Source source, float now, float speedNow, float phaseNow, Pose out) {
		if (source.frozen) {
			out.copy(this.frozen);
			return;
		}

		if (source.clip == null) {
			walking(now, speedNow, phaseNow, out);
			return;
		}

		out.reset();
		Clip clip = source.clip.clip();
		float time = (now - source.start) / 20.0F;
		out.sample(source.clip, source.loop ? looped(clip, time) : clip.localTime(time));
	}

	/** Standing, walking and running blended by speed; the walk and the run at the same phase of their strides. */
	private void walking(float now, float speedNow, float phaseNow, Pose out) {
		out.reset();

		if (this.idle != null) {
			out.sample(this.idle, looped(this.idle.clip(), now / 20.0F + this.idleOffset));
		}

		float walkWeight = weight(speedNow, WALK_FROM, WALK_FULL);

		if (walkWeight <= 0.0F || this.walk == null) {
			return;
		}

		this.gait.reset();
		this.gait.sample(this.walk, looped(this.walk.clip(), phaseNow * this.walk.clip().length()));
		float runWeight = weight(speedNow, RUN_FROM, RUN_FULL);

		if (runWeight > 0.0F && this.run != null && this.run != this.walk) {
			this.layer.reset();
			this.layer.sample(this.run, looped(this.run.clip(), phaseNow * this.run.clip().length()));
			this.gait.blend(this.layer, runWeight);
		}

		out.blend(this.gait, walkWeight);
	}

	// --- Gestures ----------------------------------------------------------------------------------------------

	/** Where the gesture's clip is at {@code now}: a blow stretched to its windup, a snatch started ahead. */
	private float gestureLocal(float now) {
		float time = (now - this.gestureStart) / 20.0F;

		if (this.gestureWindup > 0.0F) {
			Clip clip = this.gestureClip.clip();
			float strike = clip.marker(Clip.STRIKE, clip.length() * 0.4F);
			// The swing may be slowed or hurried, but not beyond what still reads as the same swing.
			float rate = Mth.clamp(strike / this.gestureWindup, 0.35F, 2.5F);
			float windup = strike / rate;
			return time < windup ? time * rate : strike + (time - windup);
		}

		return time + this.gestureOffset;
	}

	private float gestureWeight(float now) {
		float time = (now - this.gestureStart) / 20.0F;
		float local = gestureLocal(now);
		float weight = Math.min(1.0F, time / GESTURE_IN);
		weight = Math.min(weight, (this.gestureClip.clip().length() - local) / GESTURE_OUT);

		if (this.gestureCancel >= 0.0F) {
			weight = Math.min(weight, 1.0F - (now - this.gestureCancel) / this.gestureCancelFade);
		}

		return smooth(weight);
	}

	// --- For the player in its hands (BodyAnimations) ---------------------------------------------------------------

	/** Seconds since {@code wanted} started, if it plays now; else −1. */
	float gestureSeconds(EnemyGesture wanted, float partial) {
		if (this.gesture != wanted || this.gestureClip == null || this.gestureCancel >= 0.0F) {
			return -1.0F;
		}

		return (this.entity.tickCount + partial - this.gestureStart) / 20.0F;
	}

	/** When the gesture's clip lands ({@code strike}), seconds; −1 when it does not play. */
	float gestureStrike(EnemyGesture wanted) {
		if (this.gesture != wanted || this.gestureClip == null) {
			return -1.0F;
		}

		Clip clip = this.gestureClip.clip();
		return clip.marker(Clip.STRIKE, clip.length() * 0.4F) - this.gestureOffset;
	}

	/** Seconds the base animation has played, if it is one of {@code clips}; else −1. */
	float baseSeconds(float partial, String... clips) {
		if (this.base.clip == null || this.base.frozen) {
			return -1.0F;
		}

		for (String clip : clips) {
			if (this.base.clip.clip().name().equals(clip)) {
				return (this.entity.tickCount + partial - this.base.start) / 20.0F;
			}
		}

		return -1.0F;
	}

	/** What it plays, for the debug log of the client test. */
	String describe() {
		return String.format(Locale.ROOT, "%s base=%s gesture=%s speed=%.3f show=%s", BuiltInRegistries.ENTITY_TYPE.getKey(this.entity.getType()).getPath(),
				this.base.frozen ? "(blend)" : this.base.clip == null ? "walk" : this.base.clip.clip().name(),
				this.gestureClip == null ? "-" : this.gestureClip.clip().name(), this.speed, this.show);
	}

	// --- Helpers -----------------------------------------------------------------------------------------------

	private static float looped(Clip clip, float time) {
		float length = clip.length();

		if (length <= 0.0F) {
			return 0.0F;
		}

		float wrapped = time % length;
		return wrapped < 0.0F ? wrapped + length : wrapped;
	}

	/** 0 below {@code from}, 1 above {@code full}, smooth between. */
	private static float weight(float value, float from, float full) {
		return smooth((value - from) / (full - from));
	}

	private static float smooth(float t) {
		float x = Mth.clamp(t, 0.0F, 1.0F);
		return x * x * (3.0F - 2.0F * x);
	}
}
