package dev.polnoch.sound;

import java.util.Locale;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.registry.PolnochSounds;
import dev.polnoch.stealth.Surface;

/**
 * The sounds of the mod by name (stage 10): one constant per event of the catalog ({@link SoundCatalog},
 * {@code tools/sound_designs.py}, {@code tools/sound_music.py} and the carriers of {@code tools/voice_lines.py}). The
 * game's own sounds are not used: every sound of a round is made for it out of recordings of real things, at the
 * loudness of its kind, and heard as far as its catalog entry says. The list below is written by hand and checked
 * against the catalog both ways: by {@code tools/gen_sounds.py --check} and by a test
 * ({@code SoundGameTests.catalogIsRegistered}).
 *
 * <p>A sound of the world is played at its designed loudness (volume 1) with the pitch a little different every time
 * ({@link #play}): its files already differ, the pitch keeps two of the same from sounding stamped.
 */
public final class Sfx {
	/** How much the pitch of a sound of the world wanders around 1. */
	public static final float PITCH_SPREAD = 0.05F;

	/** What marks a line of text of the script ({@link SoundCatalog.Line#sound}): nobody speaks in the mod. */
	public static final SoundEvent AIR_ANNOUNCER = PolnochSounds.require("air.announcer");
	/** Stage 17: the Librarian is about to say something (a breath through her teeth, a page put down). */
	public static final SoundEvent AIR_LIBRARIAN = PolnochSounds.require("air.librarian");
	public static final SoundEvent AIR_PA = PolnochSounds.require("air.pa");
	public static final SoundEvent AIR_POLYGON = PolnochSounds.require("air.polygon");
	public static final SoundEvent AIR_SHELEST = PolnochSounds.require("air.shelest");
	/** Stage 16: the Stoker is about to say something (a breath through a scorched throat, his poker on the floor). */
	public static final SoundEvent AIR_STOKER = PolnochSounds.require("air.stoker");

	public static final SoundEvent ALARM_BELL = PolnochSounds.require("alarm.bell");

	public static final SoundEvent AMB_BOOM = PolnochSounds.require("amb.boom");
	public static final SoundEvent AMB_BUZZ = PolnochSounds.require("amb.buzz");
	public static final SoundEvent AMB_CREAK = PolnochSounds.require("amb.creak");
	public static final SoundEvent AMB_DARK = PolnochSounds.require("amb.dark");
	public static final SoundEvent AMB_DRIP = PolnochSounds.require("amb.drip");
	public static final SoundEvent AMB_LIT = PolnochSounds.require("amb.lit");
	/** Stage 17: the archive's own — pages turned a hall away, something carried past in the tubes of the post. */
	public static final SoundEvent AMB_PAGES = PolnochSounds.require("amb.pages");
	public static final SoundEvent AMB_PHONE = PolnochSounds.require("amb.phone");
	public static final SoundEvent AMB_PIPE_GROAN = PolnochSounds.require("amb.pipe_groan");
	public static final SoundEvent AMB_PIPE_TICK = PolnochSounds.require("amb.pipe_tick");
	public static final SoundEvent AMB_SCRAPE = PolnochSounds.require("amb.scrape");
	public static final SoundEvent AMB_STATIC = PolnochSounds.require("amb.static");
	public static final SoundEvent AMB_TUBE = PolnochSounds.require("amb.tube");
	public static final SoundEvent AMB_VENT = PolnochSounds.require("amb.vent");
	public static final SoundEvent AMB_WIND = PolnochSounds.require("amb.wind");

	/** Stage 17, «Архив «Тишина»»: the archive's sounds ({@code tools/sound_designs.py}, «the archive»). */
	public static final SoundEvent ARCHIVE_BOARD = PolnochSounds.require("archive.board");
	public static final SoundEvent ARCHIVE_BOARD_SOFT = PolnochSounds.require("archive.board_soft");
	public static final SoundEvent ARCHIVE_BOOK = PolnochSounds.require("archive.book");
	public static final SoundEvent ARCHIVE_BOOK_DROP = PolnochSounds.require("archive.book_drop");
	public static final SoundEvent ARCHIVE_CAPSULE = PolnochSounds.require("archive.capsule");
	public static final SoundEvent ARCHIVE_CASE = PolnochSounds.require("archive.case");
	public static final SoundEvent ARCHIVE_DRAWER = PolnochSounds.require("archive.drawer");
	public static final SoundEvent ARCHIVE_DRAWER_SHUT = PolnochSounds.require("archive.drawer_shut");
	public static final SoundEvent ARCHIVE_LAMP = PolnochSounds.require("archive.lamp");
	public static final SoundEvent ARCHIVE_PAGE = PolnochSounds.require("archive.page");
	public static final SoundEvent ARCHIVE_POST_READY = PolnochSounds.require("archive.post_ready");
	public static final SoundEvent ARCHIVE_RACK_CREAK = PolnochSounds.require("archive.rack_creak");
	public static final SoundEvent ARCHIVE_RACK_FALL = PolnochSounds.require("archive.rack_fall");
	public static final SoundEvent ARCHIVE_RAIL = PolnochSounds.require("archive.rail");
	public static final SoundEvent ARCHIVE_RAIL_STOP = PolnochSounds.require("archive.rail_stop");
	public static final SoundEvent ARCHIVE_WHEEL = PolnochSounds.require("archive.wheel");

	public static final SoundEvent BEARTRAP_OPEN = PolnochSounds.require("beartrap.open");
	public static final SoundEvent BEARTRAP_SNAP = PolnochSounds.require("beartrap.snap");
	/** v0.5.1: the jaws of a trap worked apart by hand (the trapped player alone). */
	public static final SoundEvent BEARTRAP_STRUGGLE = PolnochSounds.require("beartrap.struggle");

	public static final SoundEvent BELL_RING = PolnochSounds.require("bell.ring");

	public static final SoundEvent BODY_DOWN = PolnochSounds.require("body.down");
	public static final SoundEvent BODY_LAND = PolnochSounds.require("body.land");
	public static final SoundEvent BODY_REVIVE = PolnochSounds.require("body.revive");
	public static final SoundEvent BODY_SLIDE = PolnochSounds.require("body.slide");
	public static final SoundEvent BODY_VAULT = PolnochSounds.require("body.vault");

	public static final SoundEvent BOTTLE_SMASH = PolnochSounds.require("bottle.smash");

	public static final SoundEvent BREAKER_DEAD = PolnochSounds.require("breaker.dead");
	public static final SoundEvent BREAKER_DOWN = PolnochSounds.require("breaker.down");
	public static final SoundEvent BREAKER_UP = PolnochSounds.require("breaker.up");

	public static final SoundEvent BREATH_BAD = PolnochSounds.require("breath.bad");
	public static final SoundEvent BREATH_GASP = PolnochSounds.require("breath.gasp");
	public static final SoundEvent BREATH_HIDING = PolnochSounds.require("breath.hiding");
	public static final SoundEvent BREATH_HOLD = PolnochSounds.require("breath.hold");
	public static final SoundEvent BREATH_OUT = PolnochSounds.require("breath.out");
	public static final SoundEvent BREATH_WOUNDED = PolnochSounds.require("breath.wounded");

	public static final SoundEvent BRICK_BREAK = PolnochSounds.require("brick.break");
	public static final SoundEvent BRICK_HIT = PolnochSounds.require("brick.hit");

	public static final SoundEvent BROADCAST_LULL = PolnochSounds.require("broadcast.lull");
	public static final SoundEvent BROADCAST_PEAK = PolnochSounds.require("broadcast.peak");

	public static final SoundEvent CAMERA_ALERT = PolnochSounds.require("camera.alert");
	public static final SoundEvent CAMERA_OFF = PolnochSounds.require("camera.off");

	public static final SoundEvent CARRY_LIFT = PolnochSounds.require("carry.lift");
	public static final SoundEvent CARRY_PUT = PolnochSounds.require("carry.put");

	public static final SoundEvent COT_CREAK = PolnochSounds.require("cot.creak");

	public static final SoundEvent CRANK_TURN = PolnochSounds.require("crank.turn");

	public static final SoundEvent CRATE_BURST = PolnochSounds.require("crate.burst");
	public static final SoundEvent CRATE_CLOSE = PolnochSounds.require("crate.close");
	public static final SoundEvent CRATE_OPEN = PolnochSounds.require("crate.open");

	/** v0.6.5: a curtain or a sheet pushed aside by someone going through it. */
	public static final SoundEvent CURTAIN_RUSTLE = PolnochSounds.require("curtain.rustle");

	public static final SoundEvent DOLL_SCREAM = PolnochSounds.require("doll.scream");

	public static final SoundEvent DOOR_AJAR = PolnochSounds.require("door.ajar");
	public static final SoundEvent DOOR_BASH = PolnochSounds.require("door.bash");
	public static final SoundEvent DOOR_BOARD_CREAK = PolnochSounds.require("door.board_creak");
	public static final SoundEvent DOOR_BREAK = PolnochSounds.require("door.break");
	public static final SoundEvent DOOR_CLOSE = PolnochSounds.require("door.close");
	public static final SoundEvent DOOR_KEYCARD = PolnochSounds.require("door.keycard");
	public static final SoundEvent DOOR_LOCKED = PolnochSounds.require("door.locked");
	public static final SoundEvent DOOR_OPEN = PolnochSounds.require("door.open");
	public static final SoundEvent DOOR_SLAM = PolnochSounds.require("door.slam");
	public static final SoundEvent DOOR_UNBOARD = PolnochSounds.require("door.unboard");

	public static final SoundEvent ENEMY_BONES = PolnochSounds.require("enemy.bones");
	public static final SoundEvent ENEMY_CLANG = PolnochSounds.require("enemy.clang");
	public static final SoundEvent ENEMY_CLOTH = PolnochSounds.require("enemy.cloth");
	public static final SoundEvent ENEMY_CREAK = PolnochSounds.require("enemy.creak");
	public static final SoundEvent ENEMY_GRAB = PolnochSounds.require("enemy.grab");
	public static final SoundEvent ENEMY_GROWL = PolnochSounds.require("enemy.growl");
	public static final SoundEvent ENEMY_HISS = PolnochSounds.require("enemy.hiss");
	public static final SoundEvent ENEMY_HIT = PolnochSounds.require("enemy.hit");
	public static final SoundEvent ENEMY_PAW = PolnochSounds.require("enemy.paw");
	public static final SoundEvent ENEMY_SHEET = PolnochSounds.require("enemy.sheet");
	public static final SoundEvent ENEMY_SKITTER = PolnochSounds.require("enemy.skitter");
	public static final SoundEvent ENEMY_SNIFF = PolnochSounds.require("enemy.sniff");
	public static final SoundEvent ENEMY_STEP = PolnochSounds.require("enemy.step");
	public static final SoundEvent ENEMY_STEP_BOOT = PolnochSounds.require("enemy.step_boot");
	public static final SoundEvent ENEMY_STEP_HEAVY = PolnochSounds.require("enemy.step_heavy");
	public static final SoundEvent ENEMY_STEP_IRON = PolnochSounds.require("enemy.step_iron");
	public static final SoundEvent ENEMY_STEP_SOFT = PolnochSounds.require("enemy.step_soft");
	public static final SoundEvent ENEMY_STUN = PolnochSounds.require("enemy.stun");
	public static final SoundEvent ENEMY_SWISH = PolnochSounds.require("enemy.swish");
	public static final SoundEvent ENEMY_THROW = PolnochSounds.require("enemy.throw");
	public static final SoundEvent ENEMY_WINDUP = PolnochSounds.require("enemy.windup");

	public static final SoundEvent FIRECRACKER_BANG = PolnochSounds.require("firecracker.bang");

	/** Stage 16, «Цех «Ржавчина»»: the plant's sounds ({@code tools/sound_designs.py}, «the foundry»). */
	public static final SoundEvent FOUNDRY_BELT = PolnochSounds.require("foundry.belt");
	public static final SoundEvent FOUNDRY_BUCKET = PolnochSounds.require("foundry.bucket");
	public static final SoundEvent FOUNDRY_BURN = PolnochSounds.require("foundry.burn");
	public static final SoundEvent FOUNDRY_COAL = PolnochSounds.require("foundry.coal");
	public static final SoundEvent FOUNDRY_CRANE = PolnochSounds.require("foundry.crane");
	public static final SoundEvent FOUNDRY_FIRE = PolnochSounds.require("foundry.fire");
	public static final SoundEvent FOUNDRY_FLASK = PolnochSounds.require("foundry.flask");
	public static final SoundEvent FOUNDRY_HOOK = PolnochSounds.require("foundry.hook");
	public static final SoundEvent FOUNDRY_PIPE = PolnochSounds.require("foundry.pipe");
	public static final SoundEvent FOUNDRY_POUR = PolnochSounds.require("foundry.pour");
	public static final SoundEvent FOUNDRY_ROAR = PolnochSounds.require("foundry.roar");
	public static final SoundEvent FOUNDRY_SHOVEL = PolnochSounds.require("foundry.shovel");
	public static final SoundEvent FOUNDRY_SIGNAL = PolnochSounds.require("foundry.signal");
	public static final SoundEvent FOUNDRY_SPLASH = PolnochSounds.require("foundry.splash");
	public static final SoundEvent FOUNDRY_STEAM = PolnochSounds.require("foundry.steam");
	public static final SoundEvent FOUNDRY_VALVE = PolnochSounds.require("foundry.valve");
	public static final SoundEvent FOUNDRY_WHISTLE = PolnochSounds.require("foundry.whistle");

	public static final SoundEvent GAS_HISS = PolnochSounds.require("gas.hiss");

	public static final SoundEvent GATE_CLOSE = PolnochSounds.require("gate.close");
	public static final SoundEvent GATE_OPEN = PolnochSounds.require("gate.open");

	public static final SoundEvent GURNEY_CRASH = PolnochSounds.require("gurney.crash");
	public static final SoundEvent GURNEY_ROLL = PolnochSounds.require("gurney.roll");
	public static final SoundEvent GURNEY_SHOVE = PolnochSounds.require("gurney.shove");
	public static final SoundEvent GURNEY_STUCK = PolnochSounds.require("gurney.stuck");

	public static final SoundEvent HEART_BEAT = PolnochSounds.require("heart.beat");

	public static final SoundEvent ITEM_PICKUP = PolnochSounds.require("item.pickup");
	public static final SoundEvent ITEM_TOSS = PolnochSounds.require("item.toss");

	public static final SoundEvent IV_STAND_CRASH = PolnochSounds.require("iv_stand.crash");

	public static final SoundEvent KEYPAD_FAIL = PolnochSounds.require("keypad.fail");
	public static final SoundEvent KEYPAD_OK = PolnochSounds.require("keypad.ok");
	public static final SoundEvent KEYPAD_PRESS = PolnochSounds.require("keypad.press");

	public static final SoundEvent LAMP_FLICKER = PolnochSounds.require("lamp.flicker");

	/** v0.6.1: the cabin passes a floor (its shoes over the sill of a landing, the lock of the landing's doors). */
	public static final SoundEvent LIFT_PASS = PolnochSounds.require("lift.pass");
	public static final SoundEvent LIFT_START = PolnochSounds.require("lift.start");
	public static final SoundEvent LIFT_STOP = PolnochSounds.require("lift.stop");

	public static final SoundEvent LISTENER_CLICK = PolnochSounds.require("listener.click");

	/** v0.6.1: the brake of the lift's winch let off (the script of the hospital plays it at the lever). */
	public static final SoundEvent WINCH_BRAKE = PolnochSounds.require("winch.brake");
	/** v0.6.1: the hand wheel goes onto the shaft of the lift's winch. */
	public static final SoundEvent WINCH_MOUNT = PolnochSounds.require("winch.mount");

	public static final SoundEvent LOCKER_BURST = PolnochSounds.require("locker.burst");
	public static final SoundEvent LOCKER_CLOSE = PolnochSounds.require("locker.close");
	public static final SoundEvent LOCKER_OPEN = PolnochSounds.require("locker.open");
	public static final SoundEvent LOCKER_RATTLE = PolnochSounds.require("locker.rattle");
	public static final SoundEvent LOCKER_SMASH = PolnochSounds.require("locker.smash");

	public static final SoundEvent LOCKPICK_BREAK = PolnochSounds.require("lockpick.break");
	public static final SoundEvent LOCKPICK_MISS = PolnochSounds.require("lockpick.miss");
	public static final SoundEvent LOCKPICK_OPEN = PolnochSounds.require("lockpick.open");
	public static final SoundEvent LOCKPICK_PIN = PolnochSounds.require("lockpick.pin");

	public static final SoundEvent LOOT_LOCKED = PolnochSounds.require("loot.locked");
	public static final SoundEvent LOOT_OPEN = PolnochSounds.require("loot.open");
	public static final SoundEvent LOOT_RUMMAGE = PolnochSounds.require("loot.rummage");

	public static final SoundEvent MODULE_CRICKET = PolnochSounds.require("module.cricket");
	public static final SoundEvent MODULE_ECHO = PolnochSounds.require("module.echo");
	public static final SoundEvent MODULE_FOG = PolnochSounds.require("module.fog");
	public static final SoundEvent MODULE_SNARE_SET = PolnochSounds.require("module.snare_set");
	public static final SoundEvent MODULE_SNARE_SNAP = PolnochSounds.require("module.snare_snap");
	public static final SoundEvent MODULE_SPARK = PolnochSounds.require("module.spark");
	public static final SoundEvent MODULE_VIGOR = PolnochSounds.require("module.vigor");

	public static final SoundEvent MUSIC_CALM = PolnochSounds.require("music.calm");
	public static final SoundEvent MUSIC_CHASE = PolnochSounds.require("music.chase");
	public static final SoundEvent MUSIC_DOWNED = PolnochSounds.require("music.downed");
	public static final SoundEvent MUSIC_HIDING = PolnochSounds.require("music.hiding");
	/** Stage 17: the Librarian's theme, played by the script of «Архив «Тишина»». */
	public static final SoundEvent MUSIC_LIBRARIAN = PolnochSounds.require("music.librarian");
	public static final SoundEvent MUSIC_SEARCH = PolnochSounds.require("music.search");
	/** Stage 16: the Stoker's theme, played by the script of «Цех «Ржавчина»». */
	public static final SoundEvent MUSIC_STOKER = PolnochSounds.require("music.stoker");
	public static final SoundEvent MUSIC_TENSION = PolnochSounds.require("music.tension");

	public static final SoundEvent NV_DEAD = PolnochSounds.require("nv.dead");
	public static final SoundEvent NV_HUM = PolnochSounds.require("nv.hum");
	public static final SoundEvent NV_LOW = PolnochSounds.require("nv.low");
	public static final SoundEvent NV_OFF = PolnochSounds.require("nv.off");
	public static final SoundEvent NV_ON = PolnochSounds.require("nv.on");

	public static final SoundEvent PA_CHIME = PolnochSounds.require("pa.chime");

	/** v0.6.4: the telephone of a post (a trap of the hospital) rings — near and hard. */
	public static final SoundEvent PHONE_RING = PolnochSounds.require("phone.ring");

	public static final SoundEvent POWER_OFF = PolnochSounds.require("power.off");
	public static final SoundEvent POWER_ON = PolnochSounds.require("power.on");

	/** v0.6.4: the relay of a motion sensor, its lamp coming on or going out. */
	public static final SoundEvent SENSOR_CLICK = PolnochSounds.require("sensor.click");

	public static final SoundEvent SHOCKER_ZAP = PolnochSounds.require("shocker.zap");

	/** v0.6.4: a door spring stretched as its door opens — it will slam it. */
	public static final SoundEvent SPRING_CREAK = PolnochSounds.require("spring.creak");

	public static final SoundEvent STEP_CARPET = PolnochSounds.require("step.carpet");
	public static final SoundEvent STEP_GLASS = PolnochSounds.require("step.glass");
	/** Stage 23: the floors of the Institute (played by {@link #step}, by the surface's name). */
	public static final SoundEvent STEP_LINOLEUM = PolnochSounds.require("step.linoleum");
	public static final SoundEvent STEP_METAL = PolnochSounds.require("step.metal");
	public static final SoundEvent STEP_PLAIN = PolnochSounds.require("step.plain");
	public static final SoundEvent STEP_SHARDS = PolnochSounds.require("step.shards");
	public static final SoundEvent STEP_TILE = PolnochSounds.require("step.tile");
	public static final SoundEvent STEP_WATER = PolnochSounds.require("step.water");

	public static final SoundEvent STINGER_CLEAR = PolnochSounds.require("stinger.clear");
	public static final SoundEvent STINGER_DOWN = PolnochSounds.require("stinger.down");
	public static final SoundEvent STINGER_GRAB = PolnochSounds.require("stinger.grab");
	public static final SoundEvent STINGER_HEARD = PolnochSounds.require("stinger.heard");
	public static final SoundEvent STINGER_LOSE = PolnochSounds.require("stinger.lose");
	public static final SoundEvent STINGER_LOST = PolnochSounds.require("stinger.lost");
	public static final SoundEvent STINGER_REVIVE = PolnochSounds.require("stinger.revive");
	public static final SoundEvent STINGER_SPOTTED = PolnochSounds.require("stinger.spotted");
	public static final SoundEvent STINGER_STAGE = PolnochSounds.require("stinger.stage");
	public static final SoundEvent STINGER_TASK = PolnochSounds.require("stinger.task");
	public static final SoundEvent STINGER_TEAMMATE_DOWN = PolnochSounds.require("stinger.teammate_down");
	public static final SoundEvent STINGER_WIN = PolnochSounds.require("stinger.win");

	public static final SoundEvent TASK_COLLECT = PolnochSounds.require("task.collect");
	public static final SoundEvent TASK_DELIVER = PolnochSounds.require("task.deliver");

	public static final SoundEvent THROW_SWING = PolnochSounds.require("throw.swing");

	public static final SoundEvent TRAP_DISARM = PolnochSounds.require("trap.disarm");

	/** v0.6.4: a tray of instruments off the edge of a gurney. */
	public static final SoundEvent TRAY_CLATTER = PolnochSounds.require("tray.clatter");

	public static final SoundEvent TRIPWIRE_CLATTER = PolnochSounds.require("tripwire.clatter");
	public static final SoundEvent TRIPWIRE_CUT = PolnochSounds.require("tripwire.cut");

	public static final SoundEvent UI_MIC = PolnochSounds.require("ui.mic");
	public static final SoundEvent UI_PING = PolnochSounds.require("ui.ping");
	public static final SoundEvent UI_STAMP = PolnochSounds.require("ui.stamp");

	public static final SoundEvent USE_ANTIDOTE = PolnochSounds.require("use.antidote");
	public static final SoundEvent USE_BANDAGE = PolnochSounds.require("use.bandage");
	public static final SoundEvent USE_BANDAGE_DONE = PolnochSounds.require("use.bandage_done");
	public static final SoundEvent USE_BATTERY = PolnochSounds.require("use.battery");
	public static final SoundEvent USE_BATTERY_DONE = PolnochSounds.require("use.battery_done");
	public static final SoundEvent USE_SYRINGE = PolnochSounds.require("use.syringe");

	public static final SoundEvent WHISPERER_STEAL = PolnochSounds.require("whisperer.steal");

	private Sfx() {
	}

	/** How a player moves, for the sound of a footstep. */
	public enum Gait {
		SNEAK,
		WALK,
		RUN;

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	/** The catalog's name of a floor ({@code step.<name>}). */
	public static String surfaceName(Surface surface) {
		return surface == Surface.BROKEN_GLASS ? "shards" : surface.id();
	}

	/** A footstep on {@code surface}: the quieter the gait, the nearer it is heard ({@code step.metal.run}). */
	public static SoundEvent step(Surface surface, Gait gait) {
		return PolnochSounds.require("step." + surfaceName(surface) + "." + gait.id());
	}

	/** A sound of the world at a block, for everyone near. */
	public static void play(Level level, BlockPos pos, SoundEvent sound, SoundSource source) {
		play(level, Vec3.atCenterOf(pos), sound, source, 1.0F);
	}

	/** A sound of the world at a point, for everyone near. */
	public static void play(Level level, Vec3 at, SoundEvent sound, SoundSource source) {
		play(level, at, sound, source, 1.0F);
	}

	/** A sound of the world at a point, quieter than designed ({@code volume} below 1). */
	public static void play(Level level, Vec3 at, SoundEvent sound, SoundSource source, float volume) {
		level.playSound(null, at.x, at.y, at.z, sound, source, volume, pitch(level));
	}

	/** A pitch near 1. */
	public static float pitch(Level level) {
		return 1.0F - PITCH_SPREAD + level.getRandom().nextFloat() * 2.0F * PITCH_SPREAD;
	}
}
