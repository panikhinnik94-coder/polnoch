"""Animations of the enemies (stage 8), in the Bedrock format Blockbench reads (entitylib.Animation).

Every animation is named after what the game plays it for (docs/architecture/enemies.md, «Анимации»):

    idle, walk, run          the body: standing, walking, running (walk and run go by distance walked, in blocks)
    search, listen, alert    looking around a place, freezing to listen, stopping at a glimpse
    attack, grab, throw      the swing before a hit or a grab, holding a grabbed player, throwing them
    open, scream, stun       opening a locker or a door and looking in, the alarm shout, stunned
    pull, smash, steal ...   a player pulled out of a hiding spot; the brute smashing a locker; the whisperer's theft
    hush, scatter            the Librarian's (stage 17): a finger to her lips; a book laid on the floor

Nothing here should look wooden (docs/ART.md, «Движение»). A gait is built from its phases — the heel strikes, the body
sinks onto that leg, rises as the other leg passes and pushes off — with the hips bobbing, the shoulders turning against
the hips, the arms swinging a little after the legs and the coat a little after the hips. An idle is several slow
cycles of different lengths laid over one another, so the loop never shows, with a sudden twitch in it. A blow has a
wind-up, a fast strike, an overshoot and a slower return. The game blends from one animation to the next and gives
every enemy its own phase.

Rotations are degrees as the game turns model parts: +x swings a hanging limb back and tips a head down, +z lifts the
right arm out sideways (the left arm goes out with -z). Positions are pixels, y up.
"""

from __future__ import annotations

import math
from dataclasses import dataclass
from typing import Callable

import numpy as np

from entitylib import Animation, Model, locate, pose_at

# Sound events the animations play. Until stage 10 each pointed at a sound of the game; now tools/gen_sounds.py makes
# them (tools/sound_designs.py, «Enemies: what their animations sound like») and checks that it has every name here.
SOUNDS = ("enemy.step", "enemy.step_heavy", "enemy.step_iron", "enemy.step_soft", "enemy.step_boot", "enemy.skitter", "enemy.paw",
          "enemy.creak", "enemy.bones", "enemy.clang", "enemy.swish", "enemy.cloth", "enemy.sniff", "enemy.growl", "enemy.hiss")


def sound_ids() -> set[str]:
    return {f"polnoch:{name}" for name in SOUNDS}


TAU = 2.0 * math.pi


def wave(phase: float, cycles: float = 1.0, shift: float = 0.0) -> float:
    """cos of the phase (0..1 of the loop), ``cycles`` times a loop, shifted by ``shift`` of a cycle."""
    return math.cos(TAU * (phase * cycles - shift))


def bump(phase: float, at: float, width: float) -> float:
    """A smooth bump 0..1 around ``at`` (periodic), ``width`` wide (a fraction of the cycle)."""
    d = (phase - at + 0.5) % 1.0 - 0.5
    return math.exp(-(d / width) ** 2)


def periodic(a: Animation, bone: str, target: str, fn: Callable[[float], tuple[float, float, float]], steps: int = 16) -> None:
    """A looping channel sampled from a function of the phase (0..1), smooth keys over the animation's length."""
    keys = []
    for i in range(steps + 1):
        phase = i / steps
        value = fn(phase % 1.0)
        keys.append((round(phase * a.length, 4), tuple(round(v, 3) for v in value), "catmullrom"))
    a.channel(bone, target, keys)


@dataclass
class Style:
    """How a humanoid moves. Angles in degrees, bob in pixels, strides in blocks a cycle (two steps)."""
    walk_stride: float = 1.9
    run_stride: float = 2.8
    leg_front: float = 24.0
    leg_back: float = 18.0
    knee: float = 34.0
    arm: float = 9.0
    arm_out: float = 3.0
    arm_lag: float = 0.07
    run_front: float = 44.0
    run_back: float = 30.0
    run_knee: float = 70.0
    run_arm: float = 30.0
    lean_walk: float = 3.0
    lean_run: float = 16.0
    twist: float = 4.0
    bob: float = 0.55
    run_bob: float = 1.2
    coat: float = 5.0
    head_tilt: float = 0.0
    step: str = "polnoch:enemy.step"
    slow: float = 1.0
    hold_right: tuple[float, float] | None = None
    twitch: float = 1.0
    jerky: bool = False
    glide: bool = False
    drag_foot: float = 0.0  # one leg stiff and dragged: a limp (the listener)


def present(m: Model, a: Animation) -> Animation:
    """Drops the channels of bones the model does not have (one generic set fits every humanoid)."""
    a.bones = {bone: channels for bone, channels in a.bones.items() if bone in m.bones}
    return a


def arm_rest(s: Style, side: str, x: float = 0.0, z: float = 0.0) -> tuple[float, float, float]:
    if side == "right" and s.hold_right is not None:
        return s.hold_right[0], 0.0, s.hold_right[1]
    sign = 1 if side == "right" else -1
    return x, 0.0, sign * (s.arm_out + z)


# --- Humanoids -------------------------------------------------------------------------------------------------------

def humanoid_set(m: Model, s: Style) -> list[Animation]:
    h = hold(m, s)
    out = [idle(s), gait(s, run=False), gait(s, run=True), search(s), listen(s), alert(s), attack(s), grab(s, h), throw(s, h), pull(s, h),
           open_(s), scream(s), stun(s)]
    return [present(m, a) for a in out]


# --- Holding a player ------------------------------------------------------------------------------------------------

# A held player, where the server puts them (Enemies.HOLD_DISTANCE, 0.8 blocks in front): the holder's hands grip their
# upper arms (pixels: out to each side, up from the floor, forward of the holder's centre) and their eyes look out from
# 1.62 blocks up. The holder's face is kept FACE_AT pixels in front of its centre, the body moving back for it no more
# than SHIFT_MAX: the held player sees the whole face from three quarters of a block, not a wall of texture at their nose
# (with the face at their eyes the camera was in the head).
GRIP = (6.0, 20.0, 11.5)
HELD_EYES = (26.0, 12.8)
FACE_AT = 1.0
SHIFT_MAX = 6.0
HOLD_LEAN = -6.0


@dataclass
class Hold:
    """How a humanoid holds a grabbed player — the base of «grab», the start of «throw», the end of «pull»: the body moved
    back (pixels), the torso leaned back, the head looking the held player in the eyes, the hands on their upper arms."""
    shift: float
    lean: float
    head: tuple[float, float, float]
    arms: dict[str, tuple[float, float, float]]
    forearms: dict[str, tuple[float, float, float]]


def _face(m: Model) -> tuple[float, float, float]:
    """The middle of the face: the front of the largest cube of the head (model space)."""
    big = max(m.bones["head"].cubes, key=lambda c: c.size[0] * c.size[1] * c.size[2])
    return big.origin[0] + big.size[0] / 2, big.origin[1] + big.size[1] / 2, big.origin[2]


def _fingertips(m: Model, side: str) -> tuple[float, float, float]:
    """The end of a hand: the bottom of the lowest cube of the forearm (model space)."""
    low = min(m.bones[f"{side}_forearm"].cubes, key=lambda c: c.origin[1])
    return low.origin[0] + low.size[0] / 2, low.origin[1], low.origin[2] + low.size[2] / 2


def hold(m: Model, s: Style) -> Hold:
    """The hold of this body, worked out from its model: how far back it stands, where its head looks, and the angles
    that put its hands on the held player's arms (a search over the shoulder and the elbow)."""
    lean = HOLD_LEAN
    pose: dict = {"torso": {"rotation": (lean, 0.0, 0.0)}}
    face_point = _face(m)
    face = locate(m, pose, "head", face_point)
    shift = min(SHIFT_MAX, max(0.0, face[2] - FACE_AT))
    pose["body"] = {"position": (0.0, 0.0, shift)}
    face = locate(m, pose, "head", face_point)
    pitch = math.degrees(math.atan2(face[1] - HELD_EYES[0], HELD_EYES[1] - face[2]))
    head = (round(float(max(-20.0, min(30.0, pitch))), 1), 0.0, 14.0)
    arms: dict[str, tuple[float, float, float]] = {}
    forearms: dict[str, tuple[float, float, float]] = {}
    for side, sign in (("right", -1.0), ("left", 1.0)):
        if side == "right" and s.hold_right is not None:
            continue
        tip = _fingertips(m, side)
        target = np.array([sign * GRIP[0], GRIP[1], GRIP[2]])

        def miss(x1: float, y1: float, x2: float) -> float:
            trial = dict(pose)
            trial[f"{side}_arm"] = {"rotation": (x1, y1, 0.0)}
            trial[f"{side}_forearm"] = {"rotation": (x2, 0.0, 0.0)}
            return float(np.linalg.norm(locate(m, trial, f"{side}_forearm", tip) - target)) + 0.004 * abs(x2) + 0.01 * abs(y1)

        best = min(((miss(x1, y1, x2), x1, y1, x2) for x1 in range(-120, 1, 10) for x2 in range(-120, 1, 10)
                    for y1 in range(-30, 31, 10)))
        _, x1, y1, x2 = best
        for step in (5.0, 2.0, 1.0):
            improved = True
            while improved:
                improved = False
                for dx1, dy1, dx2 in ((step, 0, 0), (-step, 0, 0), (0, step, 0), (0, -step, 0), (0, 0, step), (0, 0, -step)):
                    trial = miss(x1 + dx1, y1 + dy1, x2 + dx2)
                    if trial < best[0] - 1e-6:
                        best = (trial, x1 + dx1, y1 + dy1, x2 + dx2)
                        _, x1, y1, x2 = best
                        improved = True
        arms[side] = (float(x1), float(y1), 0.0)
        forearms[side] = (float(x2), 0.0, 0.0)
    return Hold(round(float(shift), 2), lean, head, arms, forearms)


def _plus(base: tuple[float, float, float], delta: tuple[float, float, float]) -> tuple[float, float, float]:
    return tuple(round(b + d, 2) for b, d in zip(base, delta))  # type: ignore[return-value]


def idle(s: Style) -> Animation:
    """Standing: breath every three seconds, a slow sway every six, the head wandering on its own cycle — and once a loop
    a sudden jerk of the head to one side, held, then slowly back (the orderly's mannequins; ``twitch`` scales it)."""
    a = Animation("idle", 6.0, loop=True)

    def jerk(phase: float) -> float:
        # 0 most of the loop; snaps to 1 at 0.68 in a twentieth of a second, holds, eases back by 0.82.
        if 0.680 <= phase < 0.690:
            return (phase - 0.680) / 0.010
        if 0.690 <= phase < 0.735:
            return 1.0
        if 0.735 <= phase < 0.82:
            u = (phase - 0.735) / 0.085
            return 1.0 - u * u * (3 - 2 * u)
        return 0.0

    periodic(a, "torso", "rotation", lambda p: (s.lean_walk * 0.3 + 1.2 + 1.2 * wave(p, 2, 0.1), 0.8 * wave(p, 1, 0.3), 0.7 * wave(p, 1, 0.55)), 24)
    periodic(a, "body", "position", lambda p: (0.0, -0.18 - 0.18 * wave(p, 2, 0.1), 0.0), 12)
    head = lambda p: (2.0 + 1.5 * wave(p, 2, 0.35) + 3.0 * s.twitch * jerk(p), 3.0 * wave(p, 1, 0.2) - 14.0 * s.twitch * jerk(p),  # noqa: E731
                      s.head_tilt + 2.0 * wave(p, 1, 0.7) + 11.0 * s.twitch * jerk(p))
    # Smooth keys every sixteenth of the loop, and close keys round the jerk so it snaps (linear) instead of drifting.
    phases = sorted({i / 16 for i in range(17)} | {0.672, 0.680, 0.690, 0.735, 0.76, 0.785, 0.80, 0.82})
    a.channel("head", "rotation", [(round(p * a.length, 4), tuple(round(v, 3) for v in head(p % 1.0 if p < 1 else 0.0)),
                                    "linear" if 0.67 <= p < 0.69 else "catmullrom") for p in phases])
    for side, sign in (("right", 1), ("left", -1)):
        rest = arm_rest(s, side)
        shift = 0.0 if side == "right" else 0.37
        periodic(a, f"{side}_arm", "rotation", lambda p, rest=rest, sign=sign, shift=shift: (
            rest[0] - 1.0 - 1.0 * wave(p, 2, 0.1 + shift), rest[1], rest[2] + sign * (0.8 + 0.8 * wave(p, 2, 0.15 + shift))), 16)
        periodic(a, f"{side}_forearm", "rotation", lambda p, shift=shift: (-5 - 2 * wave(p, 2, 0.2 + shift), 0, 0), 12)
    periodic(a, "coat", "rotation", lambda p: (0.6 + 0.6 * wave(p, 2, 0.2), 0, 0.5 * wave(p, 1, 0.6)), 12)
    return a


def gait(s: Style, run: bool) -> Animation:
    """Walking or running, by distance: phase 0 is the right heel striking the floor, 0.5 the left one."""
    length = s.run_stride if run else s.walk_stride
    a = Animation("run" if run else "walk", length, loop=True, distance=True)
    front = s.run_front if run else s.leg_front
    back = s.run_back if run else s.leg_back
    knee = s.run_knee if run else s.knee
    bob = s.run_bob if run else s.bob
    lean = s.lean_run if run else s.lean_walk
    arm = s.run_arm if run else s.arm
    twist = s.twist * (1.6 if run else 1.0)

    if s.glide:
        # No feet: the hem sways and flutters, the body floats up and down a little, the arms hang and trail.
        periodic(a, "coat", "rotation", lambda p: ((10 if run else 3) + (4 if run else 2.5) * wave(p, 2, 0.15), 0, 2.0 * wave(p, 1, 0.2)))
        periodic(a, "body", "position", lambda p: (0, -0.35 - 0.35 * wave(p, 2, 0.1), 0), 12)
        periodic(a, "torso", "rotation", lambda p: (lean + 1.0 * wave(p, 2, 0.2), 2.0 * wave(p, 1, 0.1), 1.5 * wave(p, 1, 0.3)))
        for side, shift in (("right", 0.0), ("left", 0.5)):
            rest = arm_rest(s, side, x=-25 if run else 0)
            amount = arm * 0.4 if run else arm
            periodic(a, f"{side}_arm", "rotation", lambda p, rest=rest, shift=shift, amount=amount: (rest[0] + amount * wave(p, 1, shift + 0.15),
                                                                                                    rest[1], rest[2]))
        periodic(a, "head", "rotation", lambda p: (4 - 2 * wave(p, 2, 0.25), -1.5 * wave(p, 1, 0.1), s.head_tilt))
        a.sound(0.0, s.step).sound(round(length / 2, 4), s.step)
        return a

    def thigh(p: float) -> float:
        return -(front + back) / 2 * math.cos(TAU * p) - (front - back) / 2

    def shin(p: float) -> float:
        absorb = (6 if not run else 12) * bump(p, 0.08, 0.06)
        swing = knee * bump(p, 0.72 if not run else 0.68, 0.13 if not run else 0.16)
        return 3 + absorb + swing

    for side, shift in (("right", 0.0), ("left", 0.5)):
        stiff = s.drag_foot if side == "left" else 0.0
        periodic(a, f"{side}_leg", "rotation", lambda p, shift=shift, stiff=stiff: (thigh((p - shift) % 1.0) * (1 - stiff * 0.5), 0, 0), 16)
        periodic(a, f"{side}_shin", "rotation", lambda p, shift=shift, stiff=stiff: (shin((p - shift) % 1.0) * (1 - stiff), 0, 0), 24)
        rest = arm_rest(s, side, x=-26 if run else 0)
        out = 1.5 if side == "right" else -1.5
        if side == "right" and s.hold_right is not None:
            periodic(a, "right_arm", "rotation", lambda p, rest=rest: (rest[0] + 2 * wave(p, 2, 0.2), rest[1], rest[2]), 8)
        else:
            periodic(a, f"{side}_arm", "rotation", lambda p, rest=rest, shift=shift, out=out: (
                rest[0] + arm * wave(p, 1, shift + s.arm_lag), rest[1], rest[2] + out * (1 - wave(p, 2, shift + 0.1)) * 0.5), 16)
        periodic(a, f"{side}_forearm", "rotation", lambda p, shift=shift: (
            (-48 if run else -6) - (14 if run else 6) * (0.5 - 0.5 * wave(p, 1, shift + s.arm_lag + 0.5)), 0, 0), 16)
    # The body sinks onto each striking leg and rises as the other passes; the hips roll, the shoulders turn against them.
    periodic(a, "body", "position", lambda p: (0, -bob * wave(p, 2, 0.1) - (0.4 if run else 0.1) * bob, 0), 16)
    periodic(a, "body", "rotation", lambda p: (0, -twist * 0.6 * wave(p, 1, 0.0), (1.2 if run else 1.6) * wave(p, 1, 0.1)), 16)
    periodic(a, "torso", "rotation", lambda p: (lean + (2.5 if run else 1.0) * wave(p, 2, 0.15), twist * wave(p, 1, 0.0),
                                                -(1.0 if run else 1.4) * wave(p, 1, 0.1)), 16)
    periodic(a, "head", "rotation", lambda p: ((-lean * 0.6 if run else 2.0) - (2.0 if run else 1.2) * wave(p, 2, 0.25),
                                               -twist * 0.7 * wave(p, 1, 0.0), s.head_tilt - 1.0 * wave(p, 1, 0.12)), 16)
    periodic(a, "coat", "rotation", lambda p: ((6 if run else 1.5) + s.coat * 0.5 * wave(p, 2, 0.22), 0, s.coat * 0.6 * wave(p, 1, 0.2)), 16)
    a.sound(0.0, s.step).sound(round(length / 2, 4), s.step)
    return a


def search(s: Style) -> Animation:
    """Looking around a place: the body bends and turns slowly from side to side, a hand half raised; it stops dead for a
    moment at each end, as if it heard something (the head turns itself, by the brain)."""
    a = Animation("search", 3.2, loop=True)
    a.rot("torso", (0, (10, -14, 0)), (0.55, (12, -16, -1)), (1.6, (12, 14, 1)), (2.15, (13, 16, 1)), (3.2, (10, -14, 0)))
    a.rot("head", (0, (8, -12, 0)), (0.55, (12, -14, -4)), (0.75, (12, -14, -4)), (1.6, (9, 12, 2)), (2.15, (13, 14, 5)), (2.35, (13, 14, 5)),
          (3.2, (8, -12, 0)))
    if s.hold_right is None:
        a.rot("right_arm", (0, (-24, 0, 8)), (1.6, (-34, 4, 12)), (3.2, (-24, 0, 8)))
        a.rot("right_forearm", (0, (-28, 0, 0)), (1.6, (-40, 0, 0)), (3.2, (-28, 0, 0)))
    a.rot("left_arm", (0, (6, 0, -6)), (1.6, (2, 0, -4)), (3.2, (6, 0, -6)))
    a.rot("left_forearm", (0, (-8, 0, 0)), (1.6, (-14, 0, 0)), (3.2, (-8, 0, 0)))
    a.sound(0.5, "polnoch:enemy.cloth").sound(2.1, "polnoch:enemy.cloth")
    return a


def listen(s: Style) -> Animation:
    """Frozen, listening: the head cocked hard to one side, the arms a little lifted, the fingers spread; nothing moves
    but the head, in small sharp jerks, as if following a sound."""
    a = Animation("listen", 2.4, loop=True)
    snap = "linear" if s.jerky else "catmullrom"
    a.rot("head", (0, (-6, 6, 26), snap), (0.62, (-6, 6, 26), "linear"), (0.66, (-3, 16, 31), snap), (1.38, (-3, 16, 31), "linear"),
          (1.42, (-9, 0, 22), snap), (1.95, (-9, 0, 22), "linear"), (2.0, (-6, 6, 26), snap), (2.4, (-6, 6, 26)))
    a.rot("torso", (0, (8, 2, -4)), (1.2, (9, 4, -5)), (2.4, (8, 2, -4)))
    if s.hold_right is None:
        a.rot("right_arm", (0, (-18, 0, 20)), (2.4, (-18, 0, 20)))
        a.rot("right_forearm", (0, (-32, 0, 0)), (2.4, (-32, 0, 0)))
    a.rot("left_arm", (0, (-22, 0, -24)), (2.4, (-22, 0, -24)))
    a.rot("left_forearm", (0, (-28, 0, 0)), (2.4, (-28, 0, 0)))
    a.pos("body", (0, (0, -0.6, 0)), (2.4, (0, -0.6, 0)))
    a.rot("right_shin", (0, (10, 0, 0)), (2.4, (10, 0, 0)))
    a.rot("left_shin", (0, (10, 0, 0)), (2.4, (10, 0, 0)))
    a.rot("right_leg", (0, (-5, 0, 0)), (2.4, (-5, 0, 0)))
    a.rot("left_leg", (0, (-5, 0, 0)), (2.4, (-5, 0, 0)))
    a.sound(0.64, "polnoch:enemy.creak")
    return a


def alert(s: Style) -> Animation:
    """Stopped short by a glimpse or a noise: a jolt, the shoulders up, the head jutting forward, then held."""
    a = Animation("alert", 0.6, loop="hold_on_last_frame")
    a.rot("torso", (0, (0, 0, 0)), (0.12, (-4, 0, 0)), (0.3, (9, 0, 0)), (0.6, (7, 0, 0)))
    a.rot("head", (0, (0, 0, 0)), (0.12, (-16, 0, 0)), (0.3, (-10, 0, 0)), (0.6, (-8, 0, 0)))
    if s.hold_right is None:
        a.rot("right_arm", (0, arm_rest(s, "right")), (0.12, (-10, 0, 14)), (0.6, (-16, 0, 10)))
        a.rot("right_forearm", (0, (0, 0, 0)), (0.6, (-18, 0, 0)))
    a.rot("left_arm", (0, arm_rest(s, "left")), (0.12, (-10, 0, -14)), (0.6, (-16, 0, -10)))
    a.rot("left_forearm", (0, (0, 0, 0)), (0.6, (-18, 0, 0)))
    a.pos("body", (0, (0, 0, 0)), (0.12, (0, 0.4, 0)), (0.6, (0, -0.4, 0)))
    return a


def attack(s: Style) -> Animation:
    """The swing before a hit or a grab: a slow wind-up — both arms up and back, the body coiled — then a lunge with both
    hands at the player that lands at about 0.35 s (the orderly's windup), overshoots, and comes back slower."""
    t = s.slow
    k = lambda v: round(v * t, 3)  # noqa: E731
    a = Animation("attack", k(0.85))
    a.rot("right_arm", (0, arm_rest(s, "right")), (k(0.24), (-158, 12, 14)), (k(0.34), (-84, 0, 4)), (k(0.42), (-62, -4, 2)),
          (k(0.6), (-70, 0, 4)), (k(0.85), arm_rest(s, "right")))
    a.rot("right_forearm", (0, (0, 0, 0)), (k(0.24), (-46, 0, 0)), (k(0.34), (-4, 0, 0)), (k(0.6), (-10, 0, 0)), (k(0.85), (0, 0, 0)))
    a.rot("left_arm", (0, arm_rest(s, "left")), (k(0.24), (-66, -6, -12)), (k(0.34), (-88, 0, -6)), (k(0.42), (-70, 4, -4)),
          (k(0.6), (-74, 0, -6)), (k(0.85), arm_rest(s, "left")))
    a.rot("left_forearm", (0, (0, 0, 0)), (k(0.24), (-36, 0, 0)), (k(0.34), (-4, 0, 0)), (k(0.85), (0, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (k(0.24), (-12, 16, 2)), (k(0.34), (24, -10, -2)), (k(0.42), (27, -12, -2)), (k(0.6), (18, -4, 0)),
          (k(0.85), (0, 0, 0)))
    a.rot("head", (0, (0, 0, 0)), (k(0.24), (-12, -8, 0)), (k(0.34), (-16, 6, 0)), (k(0.85), (0, 0, 0)))
    a.pos("body", (0, (0, 0, 0)), (k(0.24), (0, 0.3, 0.8)), (k(0.36), (0, -0.8, -1.6)), (k(0.85), (0, 0, 0)))
    a.rot("right_leg", (0, (0, 0, 0)), (k(0.24), (8, 0, 0)), (k(0.36), (-16, 0, 0)), (k(0.85), (0, 0, 0)))
    a.rot("right_shin", (0, (0, 0, 0)), (k(0.24), (10, 0, 0)), (k(0.36), (16, 0, 0)), (k(0.85), (0, 0, 0)))
    a.rot("left_leg", (0, (0, 0, 0)), (k(0.36), (14, 0, 0)), (k(0.85), (0, 0, 0)))
    a.sound(k(0.28), "polnoch:enemy.swish").mark(k(0.34), "strike")
    return a


def grab(s: Style, h: Hold) -> Animation:
    """Holding a grabbed player at arm's length (the hold of the body, see hold()): leaning back, the hands on their
    arms, the head tilted, looking them in the eyes; it shakes them in uneven jerks, and the head comes closer and
    tilts the other way, as if to look at them better."""
    a = Animation("grab", 1.6, loop=True)
    jerks = ((0, (0, 0, 0)), (0.2, (6, 2, 3)), (0.35, (-4, -2, -2)), (0.8, (2, 1, 1)), (0.95, (8, 3, 3)), (1.1, (-3, -2, -2)), (1.6, (0, 0, 0)))
    for side, sign in (("right", 1), ("left", -1)):
        if side not in h.arms:
            continue
        a.rot(f"{side}_arm", *[(t, _plus(h.arms[side], (dx * (1 if side == "right" else 0.7), dy * sign, 0))) for t, (dx, dy, _) in jerks])
        a.rot(f"{side}_forearm", *[(t, _plus(h.forearms[side], (-dz * 2, 0, 0))) for t, (_, _, dz) in jerks])
    a.rot("torso", (0, (h.lean, 0, 0)), (0.2, (h.lean - 2, 3, 2)), (0.35, (h.lean + 1, -2, -2)), (0.95, (h.lean - 3, -3, 2)),
          (1.1, (h.lean + 1, 2, -1)), (1.6, (h.lean, 0, 0)))
    pitch, _, roll = h.head
    a.rot("head", (0, (pitch, 0, roll)), (0.5, (pitch + 4, 8, roll - 6)), (0.62, (pitch + 2, 6, -roll)), (1.0, (pitch + 5, -6, -roll - 4)),
          (1.12, (pitch + 3, -4, roll)), (1.6, (pitch, 0, roll)))
    a.pos("body", (0, (0, -0.4, h.shift)), (0.8, (0, -0.6, h.shift - 0.6)), (1.6, (0, -0.4, h.shift)))
    a.rot("right_leg", (0, (12, 0, 2)), (1.6, (12, 0, 2)))
    a.rot("left_leg", (0, (-8, 0, -2)), (1.6, (-8, 0, -2)))
    a.rot("right_shin", (0, (6, 0, 0)), (1.6, (6, 0, 0)))
    a.rot("left_shin", (0, (10, 0, 0)), (1.6, (10, 0, 0)))
    return a


def throw(s: Style, h: Hold) -> Animation:
    """Throwing the player away: from the hold, a heave to one side, then both arms fling up and across, the body
    following through."""
    t = s.slow
    k = lambda v: round(v * t, 3)  # noqa: E731
    a = Animation("throw", k(0.75))
    flung = {"right": ((-55, 24, 8), (-140, -12, 22), (-150, -16, 26)), "left": ((-58, 24, -2), (-128, -12, -16), (-135, -14, -18))}
    for side in ("right", "left"):
        if side not in h.arms:
            continue
        heave, fling, follow = flung[side]
        a.rot(f"{side}_arm", (0, h.arms[side]), (k(0.2), heave), (k(0.34), fling), (k(0.44), follow), (k(0.75), arm_rest(s, side)))
        a.rot(f"{side}_forearm", (0, h.forearms[side]), (k(0.2), (-40, 0, 0)), (k(0.34), (-4, 0, 0)), (k(0.75), (0, 0, 0)))
    a.rot("torso", (0, (h.lean, 0, 0)), (k(0.2), (10, 30, 0)), (k(0.34), (-8, -32, 0)), (k(0.44), (-6, -36, 0)), (k(0.75), (0, 0, 0)))
    a.rot("head", (0, h.head), (k(0.34), (-12, -12, 0)), (k(0.75), (0, 0, 0)))
    a.pos("body", (0, (0, -0.4, h.shift)), (k(0.2), (0, -1.0, h.shift + 0.5)), (k(0.34), (0, 0.3, -0.8)), (k(0.75), (0, 0, 0)))
    for leg, start in (("right", (12, 0, 2)), ("left", (-8, 0, -2))):
        a.rot(f"{leg}_leg", (0, start), (k(0.34), (0, 0, 0)), (k(0.75), (0, 0, 0)))
    a.sound(k(0.28), "polnoch:enemy.swish").mark(k(0.3), "strike")
    return a


def pull(s: Style, h: Hold) -> Animation:
    """Pulling someone out of a locker, a crate, from under a bed: a reach in, a yank back with the whole body, and the
    hold (the grab goes on from it)."""
    a = Animation("pull", 0.7)
    reach = {"right": ((-98, 4, -6), (-32, 4, 6), (-28, 4, 6)), "left": ((-98, -4, 6), (-38, -4, -6), (-34, -4, -6))}
    for side in ("right", "left"):
        if side not in h.arms:
            continue
        into, yank, back = reach[side]
        a.rot(f"{side}_arm", (0, into), (0.24, yank), (0.32, back), (0.7, h.arms[side]))
        a.rot(f"{side}_forearm", (0, (-8, 0, 0)), (0.24, (-50, 0, 0)), (0.7, h.forearms[side]))
    a.rot("torso", (0, (26, 0, 0)), (0.24, (-14, 0, 0)), (0.32, (-16, 0, 0)), (0.7, (h.lean, 0, 0)))
    a.rot("head", (0, (14, 0, 0)), (0.24, (-8, 0, 0)), (0.7, h.head))
    a.pos("body", (0, (0, -0.5, -1.2)), (0.24, (0, 0, 1.2)), (0.7, (0, -0.4, h.shift)))
    a.rot("right_leg", (0, (-14, 0, 0)), (0.24, (12, 0, 0)), (0.7, (12, 0, 2)))
    a.rot("right_shin", (0, (18, 0, 0)), (0.24, (4, 0, 0)), (0.7, (6, 0, 0)))
    a.rot("left_leg", (0, (0, 0, 0)), (0.24, (-4, 0, 0)), (0.7, (-8, 0, -2)))
    a.rot("left_shin", (0, (0, 0, 0)), (0.7, (10, 0, 0)))
    a.sound(0.2, "polnoch:enemy.cloth").mark(0.24, "strike")
    return a


def open_(s: Style) -> Animation:
    """Opening a locker or a crate (or a door) and looking in: a hand slowly to the handle, the door pulled open, then the
    body leans in — the head goes further, turning a little, and stays so while it looks."""
    a = Animation("open", 1.3, loop="hold_on_last_frame")
    a.rot("right_arm", (0, arm_rest(s, "right")), (0.35, (-76, 0, 0)), (0.48, (-80, 0, 2)), (0.62, (-60, 20, 30)), (0.95, (-52, 12, 26)),
          (1.3, (-54, 12, 26)))
    a.rot("right_forearm", (0, (0, 0, 0)), (0.35, (-22, 0, 0)), (0.62, (-38, 0, 0)), (1.3, (-36, 0, 0)))
    a.rot("left_arm", (0, arm_rest(s, "left")), (0.95, (-22, 0, -6)), (1.3, (-26, 0, -6)))
    a.rot("left_forearm", (0, (0, 0, 0)), (0.95, (-20, 0, 0)), (1.3, (-22, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (0.35, (6, 0, 0)), (0.62, (4, -14, 0)), (0.95, (26, -4, 0)), (1.3, (28, -4, 2)))
    a.rot("head", (0, (0, 0, 0)), (0.62, (2, -10, 0)), (0.95, (18, 2, 8)), (1.3, (22, 4, 12)))
    a.pos("body", (0, (0, 0, 0)), (0.95, (0, -0.6, -0.8)), (1.3, (0, -0.7, -1.0)))
    a.sound(0.55, "polnoch:enemy.creak")
    return a


# The tremor of a held pose: the times (of a scream) and the side each shake goes to.
SHUDDER = ((0.32, 1), (0.42, -1), (0.52, 1), (0.62, -1), (0.72, 1))


def scream(s: Style) -> Animation:
    """The alarm: a hunch and a breath in, then the body arches back with the head thrown back and to one side, as if
    the neck gave, and the arms are flung down and back, spread and rigid, the hands clawed; the whole of it shudders.
    On the way back the head snaps forward first, onto the one it saw. (Arms flung up read as cheering; spread down
    and back they read as a shriek.)"""
    t = s.slow
    k = lambda v: round(v * t, 3)  # noqa: E731
    a = Animation("scream", k(1.2))
    a.rot("head", (0, (0, 0, 0)), (k(0.1), (16, 0, 0)), (k(0.22), (-54, 4, 14)),
          *[(k(at), (-50 - 3 * side, 4 + 6 * side, 14 + 4 * side)) for at, side in SHUDDER],
          (k(0.84), (10, 0, 0)), (k(0.95), (6, 0, 0)), (k(1.2), (0, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (k(0.1), (12, 0, 0)), (k(0.22), (-20, 0, 0)),
          *[(k(at), (-18 - side, 0, 2 * side)) for at, side in SHUDDER], (k(0.86), (3, 0, 0)), (k(1.2), (0, 0, 0)))
    for arm, sign in (("right", 1), ("left", -1)):
        if arm == "right" and s.hold_right is not None:
            continue
        out = 48 if arm == "right" else 38  # not quite symmetric
        a.rot(f"{arm}_arm", (0, arm_rest(s, arm)), (k(0.1), (-18, 0, sign * 3)), (k(0.22), (42, 0, sign * (out + 2))),
              *[(k(at), (40 + 3 * side * sign, 0, sign * (out + 4 * side))) for at, side in SHUDDER], (k(1.2), arm_rest(s, arm)))
        a.rot(f"{arm}_forearm", (0, (0, 0, 0)), (k(0.1), (-34, 0, 0)), (k(0.22), (-36, 0, 0)),
              *[(k(at), (-38 - 8 * side * sign, 0, 0)) for at, side in SHUDDER], (k(1.2), (0, 0, 0)))
    for leg in ("right", "left"):
        a.rot(f"{leg}_leg", (0, (0, 0, 0)), (k(0.1), (-10, 0, 0)), (k(0.22), (4, 0, 0)), (k(0.8), (4, 0, 0)), (k(1.2), (0, 0, 0)))
        a.rot(f"{leg}_shin", (0, (0, 0, 0)), (k(0.1), (18, 0, 0)), (k(0.22), (0, 0, 0)), (k(1.2), (0, 0, 0)))
    a.pos("body", (0, (0, 0, 0)), (k(0.1), (0, -1.0, -0.4)), (k(0.22), (0, 0.8, 0.6)), (k(0.74), (0, 0.6, 0.5)), (k(1.2), (0, 0, 0)))
    a.sound(k(0.16), "polnoch:enemy.creak")
    return a


def stun(s: Style) -> Animation:
    """Stunned: slumped forward, the head hanging and lolling round in a slow circle, the arms limp, the knees giving way
    and catching."""
    a = Animation("stun", 2.2, loop=True)
    periodic(a, "torso", "rotation", lambda p: (24 + 4 * wave(p, 1, 0.0), 3 * wave(p, 1, 0.25), 4 * wave(p, 1, 0.5)), 12)
    periodic(a, "head", "rotation", lambda p: (40 + 8 * wave(p, 1, 0.1), 6 * wave(p, 1, 0.35), 12 * wave(p, 1, 0.6)), 16)
    periodic(a, "right_arm", "rotation", lambda p: (10 + 6 * wave(p, 1, 0.2), 0, 4 + 2 * wave(p, 1, 0.45)), 12)
    periodic(a, "left_arm", "rotation", lambda p: (10 + 6 * wave(p, 1, 0.7), 0, -4 - 2 * wave(p, 1, 0.95)), 12)
    a.rot("right_forearm", (0, (-10, 0, 0)), (2.2, (-10, 0, 0)))
    a.rot("left_forearm", (0, (-10, 0, 0)), (2.2, (-10, 0, 0)))
    periodic(a, "right_leg", "rotation", lambda p: (-14 - 4 * wave(p, 1, 0.0), 0, 0), 12)
    periodic(a, "left_leg", "rotation", lambda p: (-10 - 3 * wave(p, 1, 0.5), 0, 0), 12)
    periodic(a, "right_shin", "rotation", lambda p: (24 + 8 * wave(p, 1, 0.0), 0, 0), 12)
    periodic(a, "left_shin", "rotation", lambda p: (20 + 6 * wave(p, 1, 0.5), 0, 0), 12)
    periodic(a, "body", "position", lambda p: (0, -1.2 - 0.4 * wave(p, 1, 0.0), 0), 12)
    return a


def smash(s: Style) -> Animation:
    """«Громила» smashes a locker or a crate: both fists slowly up over the head, a beat, then down on it with all his weight."""
    a = Animation("smash", 1.0)
    for side, sign in (("right", 1), ("left", -1)):
        a.rot(f"{side}_arm", (0, arm_rest(s, side)), (0.38, (-168, 0, sign * 10)), (0.46, (-172, 0, sign * 12)), (0.56, (-38, 0, sign * 4)),
              (0.64, (-28, 0, sign * 4)), (1.0, arm_rest(s, side)))
        a.rot(f"{side}_forearm", (0, (0, 0, 0)), (0.38, (-34, 0, 0)), (0.56, (0, 0, 0)), (1.0, (0, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (0.38, (-14, 0, 0)), (0.46, (-15, 0, 0)), (0.56, (32, 0, 0)), (0.64, (35, 0, 0)), (1.0, (0, 0, 0)))
    a.rot("head", (0, (0, 0, 0)), (0.38, (-16, 0, 0)), (0.56, (12, 0, 0)), (1.0, (0, 0, 0)))
    a.pos("body", (0, (0, 0, 0)), (0.38, (0, 0.6, 0.4)), (0.56, (0, -1.8, -1.2)), (1.0, (0, 0, 0)))
    for leg in ("right", "left"):
        a.rot(f"{leg}_shin", (0, (0, 0, 0)), (0.56, (20, 0, 0)), (1.0, (0, 0, 0)))
        a.rot(f"{leg}_leg", (0, (0, 0, 0)), (0.56, (-12, 0, 0)), (1.0, (0, 0, 0)))
    a.sound(0.56, "polnoch:enemy.clang").mark(0.56, "strike")
    return a


def steal(s: Style) -> Animation:
    """«Шептун» takes something: a long hand reaching out low and slow, fingers first, then snatched back fast."""
    a = Animation("steal", 1.3)
    a.rot("right_arm", (0, arm_rest(s, "right")), (0.55, (-58, -10, 4)), (0.8, (-64, -12, 4)), (0.9, (14, 0, 4)), (1.3, arm_rest(s, "right")))
    a.rot("right_forearm", (0, (0, 0, 0)), (0.55, (-4, 0, 0)), (0.9, (-70, 0, 0)), (1.3, (0, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (0.55, (20, -6, 0)), (0.8, (24, -8, 0)), (0.9, (8, 0, 0)), (1.3, (0, 0, 0)))
    a.rot("head", (0, (0, 0, 0)), (0.55, (12, -10, 6)), (0.9, (4, 0, 0)), (1.3, (0, 0, 0)))
    a.sound(0.88, "polnoch:enemy.cloth").mark(0.88, "strike")
    return a


# --- «Ползун» -------------------------------------------------------------------------------------------------------

def crawler_set(m: Model) -> list[Animation]:
    """The crawler's own: its limbs are folded high, so a step lifts a limb (z) and swings it forward (y); the diagonal
    pairs move together and the body slinks between them."""
    out = []
    idle_a = Animation("idle", 5.0, loop=True)

    def jerk(p: float) -> float:
        if 0.52 <= p < 0.6:
            return 1.0
        if 0.6 <= p < 0.72:
            return 1.0 - (p - 0.6) / 0.12
        return 0.0

    periodic(idle_a, "body", "position", lambda p: (0, 0.35 * wave(p, 2, 0.0), 0), 12)
    periodic(idle_a, "torso", "rotation", lambda p: (1.5 * wave(p, 2, 0.1), 2 * wave(p, 1, 0.3), 0), 12)
    periodic(idle_a, "head", "rotation", lambda p: (6 * jerk(p) + 2 * wave(p, 1, 0.1), 3 * wave(p, 1, 0.4) + 22 * jerk(p), 14 * jerk(p)), 100)
    periodic(idle_a, "hose", "rotation", lambda p: (5 * wave(p, 2, 0.2), 0, 3 * wave(p, 1, 0.5)), 12)
    for limb, shift in (("right_arm", 0.0), ("left_arm", 0.3), ("right_leg", 0.55), ("left_leg", 0.8)):
        periodic(idle_a, limb, "rotation", lambda p, shift=shift: (0, 2 * wave(p, 1, shift), 2 * wave(p, 2, shift)), 8)
    out.append(idle_a)
    for name, length, lift, swing, bob, slink in (("walk", 1.3, 16, 16, 0.5, 5), ("run", 1.9, 24, 26, 0.9, 9)):
        a = Animation(name, length, loop=True, distance=True)
        for limb, shift, sign in (("right_arm", 0.0, -1), ("left_leg", 0.0, 1), ("left_arm", 0.5, 1), ("right_leg", 0.5, -1)):
            front = 1 if "arm" in limb else -1
            periodic(a, limb, "rotation", lambda p, shift=shift, sign=sign, front=front, swing=swing, lift=lift: (
                0, -front * sign * swing * wave(p, 1, shift), sign * lift * max(0.0, math.sin(TAU * (p - shift)))), 16)
        periodic(a, "body", "position", lambda p, bob=bob: (0, bob * wave(p, 2, 0.1), 0), 16)
        periodic(a, "torso", "rotation", lambda p, slink=slink: (2 * wave(p, 2, 0.2), slink * wave(p, 1, 0.0), 3 * wave(p, 1, 0.25)), 16)
        periodic(a, "head", "rotation", lambda p, slink=slink: (-3 * wave(p, 2, 0.3), -slink * 0.8 * wave(p, 1, 0.05), -4 * wave(p, 1, 0.3)), 16)
        periodic(a, "hose", "rotation", lambda p: (12 * wave(p, 2, 0.35), 0, 8 * wave(p, 1, 0.4)), 16)
        a.sound(0.0, "polnoch:enemy.skitter").sound(round(length * 0.25, 4), "polnoch:enemy.bones")
        a.sound(round(length * 0.5, 4), "polnoch:enemy.skitter")
        out.append(a)
    s = Animation("search", 2.6, loop=True)
    s.rot("head", (0, (0, -40, -10)), (0.5, (4, -44, -12)), (0.7, (4, -44, -12), "linear"), (1.3, (0, 40, 10)), (1.8, (4, 44, 12)),
          (2.0, (4, 44, 12), "linear"), (2.6, (0, -40, -10)))
    s.rot("torso", (0, (0, -10, 0)), (1.3, (0, 10, 0)), (2.6, (0, -10, 0)))
    out.append(s)
    at = Animation("attack", 0.75)
    at.rot("torso", (0, (0, 0, 0)), (0.24, (-28, 0, 0)), (0.36, (12, 0, 0)), (0.44, (14, 0, 0)), (0.75, (0, 0, 0)))
    at.pos("body", (0, (0, 0, 0)), (0.24, (0, 2, 1.5)), (0.36, (0, 0, -3.5)), (0.75, (0, 0, 0)))
    at.rot("right_arm", (0, (0, 0, 0)), (0.24, (0, -32, -34)), (0.36, (0, 22, 12)), (0.75, (0, 0, 0)))
    at.rot("left_arm", (0, (0, 0, 0)), (0.24, (0, 32, 34)), (0.36, (0, -22, -12)), (0.75, (0, 0, 0)))
    at.rot("head", (0, (0, 0, 0)), (0.24, (-14, 0, 0)), (0.36, (10, 0, 0)), (0.75, (0, 0, 0)))
    at.sound(0.26, "polnoch:enemy.hiss").mark(0.36, "strike")
    out.append(at)
    g = Animation("grab", 1.2, loop=True)
    g.rot("right_arm", (0, (0, 30, 20)), (0.4, (0, 35, 25)), (0.6, (0, 28, 18)), (1.2, (0, 30, 20)))
    g.rot("left_arm", (0, (0, -30, -20)), (0.5, (0, -36, -26)), (0.8, (0, -28, -18)), (1.2, (0, -30, -20)))
    g.rot("torso", (0, (-12, 0, 0)), (0.6, (-14, 0, 3)), (1.2, (-12, 0, 0)))
    g.rot("head", (0, (10, 0, 0)), (0.4, (16, 6, 8)), (0.8, (12, -6, -6)), (1.2, (10, 0, 0)))
    out.append(g)
    d = Animation("drag", 1.0, loop=True)
    d.rot("right_arm", (0, (0, 30, 20)), (1.0, (0, 30, 20)))
    d.rot("left_arm", (0, (0, -30, -20)), (1.0, (0, -30, -20)))
    periodic(d, "right_leg", "rotation", lambda p: (0, -22 * wave(p, 1, 0.0), -14 * max(0.0, math.sin(TAU * p))), 16)
    periodic(d, "left_leg", "rotation", lambda p: (0, 22 * wave(p, 1, 0.5), 14 * max(0.0, math.sin(TAU * (p - 0.5)))), 16)
    periodic(d, "torso", "rotation", lambda p: (-10, 6 * wave(p, 1, 0.0), 2 * wave(p, 1, 0.25)), 12)
    periodic(d, "hose", "rotation", lambda p: (14 * wave(p, 2, 0.3), 0, 6 * wave(p, 1, 0.4)), 12)
    d.sound(0.0, "polnoch:enemy.skitter").sound(0.5, "polnoch:enemy.skitter")
    out.append(d)
    am = Animation("ambush", 0.6, loop="hold_on_last_frame")
    for limb, sign in (("right_arm", -1), ("left_arm", 1), ("right_leg", -1), ("left_leg", 1)):
        am.rot(limb, (0, (0, 0, 0)), (0.25, (0, 0, sign * -44)), (0.6, (0, 0, sign * -48)))
    am.rot("head", (0, (0, 0, 0)), (0.25, (-24, 0, 0)), (0.6, (-22, 0, 0)))
    am.rot("hose", (0, (0, 0, 0)), (0.25, (-40, 0, 0)), (0.6, (-30, 0, 0)))
    out.append(am)
    sc = Animation("scream", 1.0)
    sc.rot("torso", (0, (0, 0, 0)), (0.2, (-38, 0, 0)), (0.75, (-34, 0, 0)), (1.0, (0, 0, 0)))
    sc.rot("head", (0, (0, 0, 0)), (0.2, (-28, 0, 0)), (0.32, (-24, 10, 4)), (0.44, (-30, -10, -4)), (0.56, (-24, 8, 3)), (1.0, (0, 0, 0)))
    sc.rot("right_arm", (0, (0, 0, 0)), (0.2, (0, -24, -38)), (0.75, (0, -22, -36)), (1.0, (0, 0, 0)))
    sc.rot("left_arm", (0, (0, 0, 0)), (0.2, (0, 24, 38)), (0.75, (0, 22, 36)), (1.0, (0, 0, 0)))
    sc.sound(0.08, "polnoch:enemy.hiss")
    out.append(sc)
    st = Animation("stun", 1.8, loop=True)
    periodic(st, "body", "position", lambda p: (0, -2.2 - 0.3 * wave(p, 1, 0.0), 0), 8)
    for limb, sign, shift in (("right_arm", -1, 0.0), ("left_arm", 1, 0.25), ("right_leg", -1, 0.5), ("left_leg", 1, 0.75)):
        periodic(st, limb, "rotation", lambda p, sign=sign, shift=shift: (0, 0, sign * (26 + 4 * wave(p, 1, shift))), 8)
    periodic(st, "head", "rotation", lambda p: (24 + 4 * wave(p, 1, 0.1), 0, 12 * wave(p, 1, 0.4)), 12)
    out.append(st)
    return [present(m, a) for a in out]


# --- Собаки Егеря ---------------------------------------------------------------------------------------------------

def hound_set(m: Model) -> list[Animation]:
    out = []
    idle_a = Animation("idle", 4.0, loop=True)
    periodic(idle_a, "body", "position", lambda p: (0, 0.3 * wave(p, 4, 0.0), 0), 16)  # panting
    periodic(idle_a, "jaw", "rotation", lambda p: (9 + 5 * wave(p, 4, 0.1), 0, 0), 16)
    periodic(idle_a, "tail", "rotation", lambda p: (0, 7 * wave(p, 1, 0.2), 0), 12)
    periodic(idle_a, "head", "rotation", lambda p: (4 + 2 * wave(p, 1, 0.6), 10 * wave(p, 1, 0.1), 3 * wave(p, 2, 0.3)), 16)
    out.append(idle_a)
    for name, length, swing, bob, sound in (("walk", 1.5, 26, 0.45, "polnoch:enemy.paw"), ("run", 2.2, 48, 1.3, "polnoch:enemy.paw")):
        a = Animation(name, length, loop=True, distance=True)
        if name == "walk":
            legs = {"front_right_leg": 0.0, "hind_left_leg": 0.05, "front_left_leg": 0.5, "hind_right_leg": 0.55}
        else:
            legs = {"front_right_leg": 0.0, "front_left_leg": 0.1, "hind_right_leg": 0.5, "hind_left_leg": 0.6}
        running = name == "run"
        for leg, shift in legs.items():
            periodic(a, leg, "rotation", lambda p, shift=shift, swing=swing: (-swing * wave(p, 1, shift), 0, 0), 16)
        for shin, leg in (("hind_right_shin", "hind_right_leg"), ("hind_left_shin", "hind_left_leg")):
            periodic(a, shin, "rotation", lambda p, shift=legs[leg]: (28 * bump(p, (shift + 0.7) % 1.0, 0.14), 0, 0), 16)
        periodic(a, "body", "position", lambda p, bob=bob: (0, bob * wave(p, 2, 0.15), 0), 16)
        periodic(a, "body", "rotation", lambda p, running=running: ((3 if running else 1.5) * wave(p, 1, 0.25), 0, 1.5 * wave(p, 1, 0.0)), 16)
        periodic(a, "head", "rotation", lambda p, running=running: ((-10 if running else 2) - 4 * wave(p, 2, 0.3), 0, -2 * wave(p, 1, 0.05)), 16)
        periodic(a, "tail", "rotation", lambda p, running=running: ((-14 if running else 0) + 6 * wave(p, 2, 0.4), 12 * wave(p, 1, 0.3), 0), 16)
        periodic(a, "jaw", "rotation", lambda p, running=running: ((16 if running else 8) + 4 * wave(p, 2, 0.2), 0, 0), 8)
        a.sound(0.0, sound).sound(round(length / 2, 4), sound)
        out.append(a)
    s = Animation("search", 2.0, loop=True)
    s.rot("head", (0, (34, -22, 0)), (0.25, (40, -14, 4)), (0.5, (34, -4, 0)), (1.0, (36, 22, 0)), (1.25, (42, 12, -4)), (1.5, (34, 4, 0)),
          (2.0, (34, -22, 0)))
    s.rot("body", (0, (6, 0, 0)), (2.0, (6, 0, 0)))
    s.rot("tail", (0, (-6, 10, 0)), (1.0, (-6, -10, 0)), (2.0, (-6, 10, 0)))
    s.sound(0.25, "polnoch:enemy.sniff").sound(1.25, "polnoch:enemy.sniff")
    out.append(s)
    li = Animation("listen", 2.2, loop=True)
    li.rot("head", (0, (-14, 0, 14)), (0.9, (-14, 0, 14), "linear"), (0.95, (-16, 8, 20)), (2.2, (-14, 0, 14)))
    li.rot("tail", (0, (-24, 0, 0)), (2.2, (-24, 0, 0)))
    li.rot("jaw", (0, (0, 0, 0)), (2.2, (0, 0, 0)))
    out.append(li)
    al = Animation("alert", 0.5, loop="hold_on_last_frame")
    al.rot("head", (0, (0, 0, 0)), (0.12, (-20, 0, 0)), (0.5, (-16, 0, 0)))
    al.rot("tail", (0, (0, 0, 0)), (0.5, (-34, 0, 0)))
    al.rot("jaw", (0, (8, 0, 0)), (0.5, (0, 0, 0)))
    out.append(al)
    at = Animation("attack", 0.75)
    at.rot("body", (0, (0, 0, 0)), (0.24, (-14, 0, 0)), (0.36, (8, 0, 0)), (0.75, (0, 0, 0)))
    at.pos("body", (0, (0, 0, 0)), (0.24, (0, 1, 2.5)), (0.36, (0, 0, -3.5)), (0.75, (0, 0, 0)))
    at.rot("jaw", (0, (0, 0, 0)), (0.24, (40, 0, 0)), (0.36, (0, 0, 0)), (0.75, (6, 0, 0)))
    at.rot("head", (0, (0, 0, 0)), (0.24, (-18, 0, 0)), (0.36, (12, 0, 0)), (0.75, (0, 0, 0)))
    at.rot("front_right_leg", (0, (0, 0, 0)), (0.24, (-30, 0, 0)), (0.36, (-50, 0, 0)), (0.75, (0, 0, 0)))
    at.rot("front_left_leg", (0, (0, 0, 0)), (0.24, (-30, 0, 0)), (0.36, (-46, 0, 0)), (0.75, (0, 0, 0)))
    at.sound(0.24, "polnoch:enemy.growl").mark(0.36, "strike")
    out.append(at)
    g = Animation("grab", 0.8, loop=True)
    g.rot("head", (0, (12, 0, -16)), (0.2, (16, 6, 12)), (0.4, (12, -4, -14)), (0.6, (14, 6, 16)), (0.8, (12, 0, -16)))
    g.rot("body", (0, (-6, 0, 0)), (0.8, (-6, 0, 0)))
    g.rot("jaw", (0, (2, 0, 0)), (0.8, (2, 0, 0)))
    out.append(g)
    th = Animation("throw", 0.6)
    th.rot("head", (0, (12, 0, -16)), (0.15, (0, -42, 22)), (0.3, (-12, 42, -22)), (0.6, (0, 0, 0)))
    th.rot("jaw", (0, (2, 0, 0)), (0.3, (30, 0, 0)), (0.6, (6, 0, 0)))
    th.mark(0.2, "strike")
    out.append(th)
    sc = Animation("scream", 1.0)
    sc.rot("head", (0, (0, 0, 0)), (0.12, (-32, 0, 0)), (0.26, (-12, 0, 0)), (0.4, (-32, 0, 0)), (0.54, (-12, 0, 0)), (1.0, (0, 0, 0)))
    sc.rot("jaw", (0, (0, 0, 0)), (0.12, (34, 0, 0)), (0.26, (6, 0, 0)), (0.4, (34, 0, 0)), (0.54, (6, 0, 0)), (1.0, (0, 0, 0)))
    sc.rot("body", (0, (0, 0, 0)), (0.12, (-6, 0, 0)), (1.0, (0, 0, 0)))
    sc.sound(0.1, "polnoch:enemy.growl").sound(0.38, "polnoch:enemy.growl")
    out.append(sc)
    st = Animation("stun", 1.8, loop=True)
    periodic(st, "body", "position", lambda p: (0, -3.6 - 0.3 * wave(p, 1, 0.0), 0), 8)
    for leg, x in (("front_right_leg", -62), ("front_left_leg", -58), ("hind_right_leg", 50), ("hind_left_leg", 54)):
        st.rot(leg, (0, (x, 0, 0)), (1.8, (x, 0, 0)))
    periodic(st, "head", "rotation", lambda p: (22 + 4 * wave(p, 1, 0.1), 0, 12 * wave(p, 1, 0.35)), 12)
    periodic(st, "jaw", "rotation", lambda p: (12 + 4 * wave(p, 2, 0.0), 0, 0), 8)
    out.append(st)
    return [present(m, a) for a in out]


# --- The player, in an enemy's hands (BodyAnimations) -------------------------------------------------------------------

def player_set() -> list[Animation]:
    """Poses of a player's model on top of the game's own while an enemy holds them; they run on the clock of the enemy's
    animation, so the two move together: «grabbed» with its «grab», «pulled_out» with its «pull», «thrown» with its
    «throw», «dragged» with the crawler's «drag»."""
    out = []
    g = Animation("grabbed", 1.6, loop=True)
    g.rot("right_arm", (0, (-70, 0, 10)), (0.2, (-98, 0, 18)), (0.42, (-64, 0, 8)), (0.6, (-92, 0, 16)), (0.95, (-60, 0, 6)), (1.15, (-96, 0, 18)),
          (1.6, (-70, 0, 10)))
    g.rot("left_arm", (0, (-94, 0, -16)), (0.25, (-62, 0, -8)), (0.5, (-96, 0, -18)), (0.8, (-66, 0, -10)), (1.05, (-92, 0, -16)),
          (1.3, (-64, 0, -8)), (1.6, (-94, 0, -16)))
    g.rot("body", (0, (-8, 10, 0)), (0.5, (-10, -8, 2)), (1.0, (-8, 12, -2)), (1.6, (-8, 10, 0)))
    g.rot("head", (0, (-20, 12, 0)), (0.5, (-16, -10, 4)), (1.0, (-22, 14, -4)), (1.6, (-20, 12, 0)))
    g.rot("right_leg", (0, (-14, 0, 2)), (0.4, (12, 0, 2)), (0.8, (-16, 0, 2)), (1.2, (10, 0, 2)), (1.6, (-14, 0, 2)))
    g.rot("left_leg", (0, (12, 0, -2)), (0.4, (-14, 0, -2)), (0.8, (10, 0, -2)), (1.2, (-16, 0, -2)), (1.6, (12, 0, -2)))
    out.append(g)
    p = Animation("pulled_out", 0.7)
    p.rot("body", (0, (26, 0, 0)), (0.24, (34, 0, 0)), (0.7, (-8, 0, 0)))
    p.rot("head", (0, (22, 0, 0)), (0.24, (30, 0, 0)), (0.7, (-16, 0, 0)))
    p.rot("right_arm", (0, (40, 0, 20)), (0.24, (-150, 0, 32)), (0.7, (-78, 0, 12)))
    p.rot("left_arm", (0, (40, 0, -20)), (0.24, (-140, 0, -32)), (0.7, (-86, 0, -14)))
    p.rot("right_leg", (0, (-30, 0, 0)), (0.24, (22, 0, 0)), (0.7, (-10, 0, 0)))
    p.rot("left_leg", (0, (12, 0, 0)), (0.24, (-26, 0, 0)), (0.7, (8, 0, 0)))
    p.mark(0.24, "strike")
    out.append(p)
    t = Animation("thrown", 0.75)
    t.rot("body", (0, (-8, 0, 0)), (0.34, (-22, 0, 12)), (0.75, (0, 0, 0)))
    t.rot("head", (0, (-20, 0, 0)), (0.34, (-32, 0, 0)), (0.75, (0, 0, 0)))
    t.rot("right_arm", (0, (-70, 0, 10)), (0.34, (-170, 0, 42)), (0.75, (0, 0, 0)))
    t.rot("left_arm", (0, (-94, 0, -16)), (0.34, (-160, 0, -42)), (0.75, (0, 0, 0)))
    t.rot("right_leg", (0, (-14, 0, 0)), (0.34, (-42, 0, 12)), (0.75, (0, 0, 0)))
    t.rot("left_leg", (0, (12, 0, 0)), (0.34, (-30, 0, -12)), (0.75, (0, 0, 0)))
    t.mark(0.34, "strike")
    out.append(t)
    d = Animation("dragged", 1.0, loop=True)
    d.rot("body", (0, (-24, 0, 0)), (0.5, (-26, 0, 3)), (1.0, (-24, 0, 0)))
    d.rot("head", (0, (-10, 0, 0)), (0.5, (-14, 8, 0)), (1.0, (-10, 0, 0)))
    d.rot("right_arm", (0, (-140, 0, 20)), (0.5, (-110, 0, 10)), (1.0, (-140, 0, 20)))
    d.rot("left_arm", (0, (-110, 0, -10)), (0.5, (-140, 0, -20)), (1.0, (-110, 0, -10)))
    d.rot("right_leg", (0, (-36, 0, 4)), (0.5, (-30, 0, 4)), (1.0, (-36, 0, 4)))
    d.rot("left_leg", (0, (-30, 0, -4)), (0.5, (-36, 0, -4)), (1.0, (-30, 0, -4)))
    out.append(d)
    return out


# --- The sets of every body ------------------------------------------------------------------------------------------

STYLES = {
    "orderly": Style(head_tilt=4.0, arm_out=6.0),
    "brute": Style(walk_stride=2.3, run_stride=3.1, leg_front=20, leg_back=16, knee=26, arm=13, arm_out=5, run_front=32, run_back=24,
                   run_knee=46, run_arm=22, lean_walk=7, lean_run=20, twist=7, bob=1.0, run_bob=1.8, coat=3, step="polnoch:enemy.step_heavy",
                   slow=1.15, twitch=0.0),
    "listener": Style(walk_stride=1.6, run_stride=2.9, leg_front=22, leg_back=16, knee=36, arm=4, arm_out=6, run_front=46, run_back=30,
                      run_knee=76, run_arm=32, lean_walk=9, lean_run=24, twist=2, bob=0.45, run_bob=1.3, coat=6, head_tilt=16.0,
                      step="polnoch:enemy.step_soft", jerky=True, twitch=0.6, drag_foot=0.5),
    "whisperer": Style(walk_stride=1.8, run_stride=2.6, arm=5, arm_out=2, lean_walk=4, lean_run=18, step="polnoch:enemy.step_soft",
                       glide=True, twitch=0.8, head_tilt=-6.0),
    "shelest": Style(walk_stride=2.0, run_stride=2.9, leg_front=20, leg_back=16, arm=6, lean_walk=2, lean_run=14, hold_right=(-32.0, 8.0),
                     slow=1.2, twitch=0.4, step="polnoch:enemy.step"),
    "stoker": Style(walk_stride=2.5, run_stride=3.3, leg_front=18, leg_back=14, knee=22, arm=10, arm_out=4, run_front=28, run_back=22,
                    run_knee=40, run_arm=16, lean_walk=7, lean_run=16, twist=6, bob=1.1, run_bob=1.8, coat=3, step="polnoch:enemy.step_iron",
                    slow=1.3, twitch=0.0),
    "librarian": Style(walk_stride=1.3, run_stride=1.9, leg_front=14, leg_back=12, knee=20, arm=3, arm_out=4, run_front=20, run_back=16,
                       run_knee=34, lean_walk=4, lean_run=15, bob=0.3, run_bob=0.7, twist=2, step="polnoch:enemy.step_soft", twitch=1.0,
                       head_tilt=-5.0),
    "machinist": Style(walk_stride=2.0, run_stride=2.9, arm=12, arm_out=4, lean_walk=2, lean_run=14, step="polnoch:enemy.step_boot", twitch=0.0),
    "huntsman": Style(walk_stride=2.1, run_stride=3.0, arm=10, arm_out=3, lean_walk=4, lean_run=16, step="polnoch:enemy.step_boot", twitch=0.3),
}


# --- «Библиотекарша» (stage 17) ---------------------------------------------------------------------------------------

def reach(m: Model, pose: dict, side: str, marks: list[tuple[str, tuple[float, float, float], np.ndarray]], start=(-70.0, 0.0, 0.0, -90.0),
          ) -> tuple[tuple[float, float, float], tuple[float, float, float]]:
    """The angles of an arm that put points of it where they are wanted: ``marks`` are (bone, point of the model, target in
    the pose's space); a descent over the shoulder (x, y, z) and the elbow (x) from a few starts. Returns the rotations of
    the arm and the forearm."""
    def miss(v: tuple[float, ...]) -> float:
        trial = dict(pose)
        trial[f"{side}_arm"] = {"rotation": (v[0], v[1], v[2])}
        trial[f"{side}_forearm"] = {"rotation": (v[3], 0.0, 0.0)}
        far = sum(float(np.linalg.norm(locate(m, trial, bone, point) - target)) for bone, point, target in marks)
        return far + 0.002 * sum(abs(a) for a in v)

    best = None
    for first in (start, (-40.0, -20.0, 10.0, -60.0), (-100.0, 20.0, -20.0, -30.0), (-20.0, 0.0, 20.0, -110.0)):
        value = [float(a) for a in first]
        score = miss(tuple(value))
        for step in (24.0, 12.0, 6.0, 3.0, 1.0):
            improved = True
            while improved:
                improved = False
                for i in range(4):
                    for delta in (step, -step):
                        trial = list(value)
                        trial[i] += delta
                        # An elbow bends one way, a shoulder has its limits.
                        if not -140.0 <= trial[3] <= 0.0 or not -170.0 <= trial[0] <= 60.0 or abs(trial[1]) > 80.0 or abs(trial[2]) > 80.0:
                            continue
                        s = miss(tuple(trial))
                        if s < score - 1e-6:
                            value, score, improved = trial, s, True
        if best is None or score < best[0]:
            best = (score, value)
    _, v = best
    return (round(v[0], 1), round(v[1], 1), round(v[2], 1)), (round(v[3], 1), 0.0, 0.0)


FINGER_TIP = (-3.5, 5.6, -0.5)
FINGER_ROOT = (-3.5, 9.0, -0.5)
LIPS = (0.0, 27.4, -3.6)


def hush(m: Model, s: Style) -> Animation:
    """«Тс-с-с»: the long finger goes up to her lips and stays there, upright across them; the head comes down and forward
    over it, tilted, and turns a little from side to side, as if she looked each of them in the face."""
    a = Animation("hush", 1.9)
    torso, head = (9.0, -4.0, 0.0), (12.0, 0.0, 9.0)
    pose = {"torso": {"rotation": torso}, "head": {"rotation": head}}
    tip = locate(m, pose, "head", (LIPS[0], LIPS[1] + 1.9, LIPS[2]))
    root = locate(m, pose, "head", (LIPS[0], LIPS[1] - 1.5, LIPS[2] - 0.4))
    arm, fore = reach(m, pose, "right", [("finger", FINGER_TIP, tip), ("finger", FINGER_ROOT, root)])
    rest = arm_rest(s, "right")
    a.rot("right_arm", (0, rest), (0.16, _plus(arm, (24, 0, 8))), (0.32, _plus(arm, (-3, 0, 0))), (0.42, arm), (1.4, _plus(arm, (1, 0, 0))), (1.9, rest))
    a.rot("right_forearm", (0, (-6, 0, 0)), (0.16, _plus(fore, (30, 0, 0))), (0.32, _plus(fore, (-4, 0, 0))), (0.42, fore), (1.4, fore), (1.9, (-6, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (0.32, torso), (1.4, (10, 5, 0)), (1.9, (0, 0, 0)))
    a.rot("head", (0, (0, 0, 0)), (0.32, head), (0.8, (12, -9, 7)), (1.15, (13, 8, 10)), (1.4, head), (1.9, (0, 0, 0)))
    a.rot("left_arm", (0, arm_rest(s, "left")), (0.4, (6, 0, -8)), (1.4, (6, 0, -8)), (1.9, arm_rest(s, "left")))
    a.sound(0.06, "polnoch:enemy.cloth").mark(0.36, "strike")
    return a


def scatter(m: Model, s: Style) -> Animation:
    """She lays a book on the floor: the hand to the bundle, a book out of it; bent double, the knees giving, she sets it
    down flat, without a sound (``strike``: it lies there) — the fingers stay on it a moment, then she straightens up,
    the head last, listening."""
    a = Animation("scatter", 1.6)
    # The bundle is brought forward for the hand that takes a book from it.
    near = {"torso": {"rotation": (16.0, 10.0, 0.0)}, "left_arm": {"rotation": (-34.0, 0.0, 6.0)}, "left_forearm": {"rotation": (-46.0, 0.0, 0.0)}}
    take_arm, take_fore = reach(m, near, "right", [("right_forearm", (-4.0, 9.0, 0.0), np.array([2.2, 13.0, 9.0]))])
    low = {"body": {"position": (0.0, -3.2, 1.6)}, "torso": {"rotation": (64.0, -8.0, 0.0)}}
    lay_arm, lay_fore = reach(m, low, "right", [("right_forearm", (-4.0, 9.0, 0.0), np.array([-3.0, 2.0, 13.0]))])
    rest = arm_rest(s, "right")
    a.rot("right_arm", (0, rest), (0.24, take_arm), (0.34, take_arm), (0.74, lay_arm), (0.98, lay_arm), (1.6, rest))
    a.rot("right_forearm", (0, (-6, 0, 0)), (0.24, take_fore), (0.34, take_fore), (0.74, lay_fore), (0.98, lay_fore), (1.6, (-6, 0, 0)))
    a.rot("left_arm", (0, arm_rest(s, "left")), (0.24, (-34, 0, 6)), (0.34, (-34, 0, 6)), (0.74, (18, 0, -14)), (0.98, (18, 0, -14)),
          (1.6, arm_rest(s, "left")))
    a.rot("left_forearm", (0, (-6, 0, 0)), (0.24, (-46, 0, 0)), (0.34, (-46, 0, 0)), (0.74, (-20, 0, 0)), (1.6, (-6, 0, 0)))
    a.rot("torso", (0, (0, 0, 0)), (0.24, (16, 10, 0)), (0.34, (18, 10, 0)), (0.74, (64, -8, 0)), (0.98, (62, -8, 0)), (1.6, (0, 0, 0)))
    a.rot("head", (0, (0, 0, 0)), (0.24, (18, 14, 0)), (0.74, (-28, 0, 14)), (0.98, (-30, 4, 20)), (1.35, (-6, 6, 22)), (1.6, (0, 0, 0)))
    a.pos("body", (0, (0, 0, 0)), (0.3, (0, -0.3, 0.2)), (0.74, (0, -3.2, 1.6)), (0.98, (0, -3.2, 1.6)), (1.6, (0, 0, 0)))
    for leg, x in (("right", -26), ("left", -20)):
        a.rot(f"{leg}_leg", (0, (0, 0, 0)), (0.3, (0, 0, 0)), (0.74, (x, 0, 0)), (0.98, (x, 0, 0)), (1.6, (0, 0, 0)))
        a.rot(f"{leg}_shin", (0, (0, 0, 0)), (0.3, (0, 0, 0)), (0.74, (-1.7 * x, 0, 0)), (0.98, (-1.7 * x, 0, 0)), (1.6, (0, 0, 0)))
    a.rot("coat", (0, (0, 0, 0)), (0.74, (8, 0, 0)), (0.98, (8, 0, 0)), (1.6, (0, 0, 0)))
    # The book: out of the bundle at the grasp, gone at the strike — from then on it is the round's block on the floor.
    a.scale("loose_book", (0, (0, 0, 0), "step"), (0.3, (1, 1, 1), "step"), (0.8, (0, 0, 0), "step"), (1.6, (0, 0, 0), "step"))
    level = [(t, (-_tilt(a, "right", t), 0.0, 0.0)) for t in (0.0, 0.3, 0.45, 0.6, 0.74, 0.98, 1.6)]
    a.rot("loose_book", *level)
    a.sound(0.28, "polnoch:enemy.cloth").mark(0.8, "strike")
    return a


def _tilt(a: Animation, side: str, time: float) -> float:
    """How far the end of an arm is tipped forward or back at a moment of a clip, degrees (torso, shoulder and elbow)."""
    pose = pose_at(a, time)
    return sum(pose.get(bone, {}).get("rotation", (0.0, 0.0, 0.0))[0] for bone in ("body", "torso", f"{side}_arm", f"{side}_forearm"))


def librarian_set(m: Model, s: Style) -> list[Animation]:
    """The humanoid set as a blind woman moves through her own stacks. Walking, her right hand goes before her, the long
    finger feeling the air; running, both arms are stretched out; searching, the hand goes along the spines and the ear,
    not the face, turns to the place. The heavy hem follows the skirt late, the bundle of books hangs plumb whatever the
    arm does."""
    out = humanoid_set(m, s)
    by_name = {a.name: a for a in out}

    walk = by_name["walk"]
    periodic(walk, "right_arm", "rotation", lambda p: (-34 + 3 * wave(p, 2, 0.2), -10 + 9 * wave(p, 1, 0.1), 5), 16)
    periodic(walk, "right_forearm", "rotation", lambda p: (-46 - 5 * wave(p, 2, 0.45), 0, 0), 16)
    periodic(walk, "head", "rotation", lambda p: (9 - 1.0 * wave(p, 2, 0.25), -4 * wave(p, 1, 0.1), s.head_tilt + 5 - 2.0 * wave(p, 1, 0.12)), 16)
    run = by_name["run"]
    periodic(run, "right_arm", "rotation", lambda p: (-92 + 7 * wave(p, 1, 0.1), -8 + 8 * wave(p, 1, 0.3), 8), 16)
    periodic(run, "right_forearm", "rotation", lambda p: (-16 - 8 * wave(p, 1, 0.35), 0, 0), 16)
    periodic(run, "left_arm", "rotation", lambda p: (-66 + 8 * wave(p, 1, 0.6), 6, -10), 16)
    periodic(run, "left_forearm", "rotation", lambda p: (-24 - 8 * wave(p, 1, 0.85), 0, 0), 16)

    look = by_name["search"]
    look.rot("right_arm", (0, (-86, -34, 4)), (0.7, (-92, -14, 4)), (1.5, (-88, 26, 8)), (1.9, (-84, 30, 8)), (3.2, (-86, -34, 4)))
    look.rot("right_forearm", (0, (-14, 0, 0)), (0.35, (-22, 0, 0)), (0.7, (-12, 0, 0)), (1.05, (-22, 0, 0)), (1.5, (-12, 0, 0)), (2.4, (-24, 0, 0)),
             (3.2, (-14, 0, 0)))
    look.rot("head", (0, (6, 30, 18)), (0.7, (4, 26, 20)), (1.5, (8, -20, -14)), (1.9, (10, -28, -20)), (2.3, (10, -28, -20)), (3.2, (6, 30, 18)))
    look.sounds = []
    look.sound(0.7, "polnoch:enemy.cloth").sound(2.3, "polnoch:enemy.cloth")

    out += [hush(m, s), scatter(m, s)]
    for a in out:
        times = sorted({0.0, a.length} | {k.time for channels in a.bones.values() for keys in channels.values() for k in keys})
        if a.loop is True:
            times = [a.length * i / 16 for i in range(17)]
        # The hem comes after the skirt: a loop later by a tenth of it, a one-off move by the hem's weight.
        late = 0.1 * a.length if a.loop is True else 0.08
        hem = []
        for t in times:
            before = pose_at(a, (t - late) % a.length if a.loop is True else max(0.0, t - late)).get("coat", {}).get("rotation", (0.0, 0.0, 0.0))
            legs = [pose_at(a, t).get(f"{leg}_leg", {}).get("rotation", (0.0, 0.0, 0.0))[0] for leg in ("right", "left")]
            hem.append((t, tuple(round(v, 2) for v in (before[0] * 0.9 + 0.25 * sum(legs), before[1], before[2] * 1.4))))
        a.rot("hem", *hem)
        hang = []
        for t in times:
            pose = pose_at(a, t)
            sway = math.sin(TAU * t / a.length * 2.0) * 3.0 if a.loop is True else 0.0
            roll = sum(pose.get(bone, {}).get("rotation", (0.0, 0.0, 0.0))[2] for bone in ("torso", "left_arm"))
            hang.append((t, (round(-0.94 * _tilt(a, "left", t) + sway, 2), 0.0, round(-0.9 * roll, 2))))
        a.rot("books", *hang)
        if a.name != "scatter":
            a.scale("loose_book", (0, (0, 0, 0)), (a.length, (0, 0, 0)))
    return [present(m, a) for a in out]


def animations_of(set_name: str, model: Model) -> list[Animation]:
    if set_name == "crawler":
        return crawler_set(model)
    if set_name == "hound":
        return hound_set(model)
    if set_name == "librarian":
        return librarian_set(model, STYLES[set_name])
    style = STYLES[set_name]
    out = humanoid_set(model, style)
    if set_name == "brute":
        out.append(present(model, smash(style)))
    if set_name == "whisperer":
        out.append(present(model, steal(style)))
    return out
