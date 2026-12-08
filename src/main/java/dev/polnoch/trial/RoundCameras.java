package dev.polnoch.trial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.camera.CameraBlock;
import dev.polnoch.camera.CameraPanelBlock;
import dev.polnoch.entity.CameraEye;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.MapObject;
import dev.polnoch.net.OperatorPayload;
import dev.polnoch.net.PolnochNetwork;
import dev.polnoch.registry.PolnochBlocks;
import dev.polnoch.registry.PolnochEntities;
import dev.polnoch.stealth.Senses;
import dev.polnoch.trial.script.EventKind;
import dev.polnoch.trial.script.TrialEvent;

/**
 * The surveillance cameras of a round (stage 7) and the players who watch them.
 *
 * <ul>
 * <li>The map's package names them ({@code cameras}: {@code id}, {@code pos} of the camera block, {@code yaw} and
 *     {@code pitch} it looks at, {@code fov} of its cone, {@code range}, {@code sweep} — how far it turns to each side, in
 *     degrees, over {@value #SWEEP_TICKS} ticks — {@code panel}, the object of its fuse panel, and {@code name}, a lang key
 *     for the operators). A camera without a block where it should hang is left out.</li>
 * <li>A camera sees a player in play who is in its cone and its range, as far as the player can be seen at all (the
 *     light, crouching — {@link Senses#sight}), in a line of sight. Seen for {@value #DETECT_TICKS} ticks in all, it
 *     raises the alarm: a buzz, and the {@value #CALLED} nearest calm enemies within {@value #CALL_RADIUS} blocks come to
 *     where the player was ({@code Enemies.cameraAlarm}); it counts as being spotted. Then it rests for
 *     {@value #ALARM_REST_TICKS} ticks. Unseen, the meter runs down at half the speed.</li>
 * <li>A fuse panel ({@code polnoch:camera_panel}): a hold of {@value #PANEL_HOLD_TICKS} ticks knocks its fuse out; every
 *     camera of the panel goes dark for the rest of the round ({@link EventKind#CAMERA_OFF}).</li>
 * <li>Operators: a player who dropped out (and still watches the round) switches through the cameras that have power —
 *     the module key for the next, the night vision key for the one before — and sees through the camera's eye
 *     ({@link CameraEye}); marks they put go to the team as from the camera. A camera that goes dark takes them to the next
 *     one, or back to a teammate when none is left.</li>
 * </ul>
 */
public final class RoundCameras {
	/** A sweeping camera turns from one side to the other and back in this many ticks. */
	static final int SWEEP_TICKS = 160;
	/** How long (in ticks seen, all told) a camera needs to raise the alarm. */
	static final int DETECT_TICKS = 24;
	/** After an alarm a camera rests this long. */
	static final int ALARM_REST_TICKS = 200;
	/** Enemies within this many blocks of the camera hear its alarm... */
	static final double CALL_RADIUS = 32.0;
	/** ...and this many of the nearest come. */
	static final int CALLED = 2;
	/** Knocking a fuse out of a panel takes this long. */
	static final int PANEL_HOLD_TICKS = 30;
	/** How far in front of the middle of the camera block its eye is (past the lens, which ends 0.375 out). */
	static final double EYE_OUT = 0.6;
	/** Defaults of the package's fields. */
	static final double DEFAULT_FOV = 70.0;
	static final double DEFAULT_RANGE = 16.0;

	private final Round round;
	private final List<Camera> cameras = new ArrayList<>();
	/** Panels by their object id. */
	private final Map<String, Panel> panels = new LinkedHashMap<>();
	/** The players who watch a camera now → the camera. */
	private final Map<UUID, Camera> operators = new HashMap<>();
	private int alarms;

	RoundCameras(Round round) {
		this.round = round;
	}

	// --- Setting up -----------------------------------------------------------------------------------------

	/** Reads the cameras of the map and puts their eyes up. Called once, when the map stands. */
	void setUp() {
		JsonObject meta = this.round.map().meta();

		if (meta == null || !meta.has("cameras") || !meta.get("cameras").isJsonArray()) {
			return;
		}

		ServerLevel level = this.round.level();
		JsonArray list = meta.getAsJsonArray("cameras");

		for (JsonElement element : list) {
			JsonObject entry = element.getAsJsonObject();
			JsonArray at = entry.getAsJsonArray("pos");
			BlockPos pos = this.round.toWorld(new BlockPos(at.get(0).getAsInt(), at.get(1).getAsInt(), at.get(2).getAsInt()));
			BlockState state = level.getBlockState(pos);
			String id = entry.get("id").getAsString();

			if (!state.is(PolnochBlocks.CAMERA)) {
				Polnoch.LOGGER.warn("Round #{}: camera {} has no camera block at {}; left out", this.round.id(), id, pos.toShortString());
				continue;
			}

			Direction facing = state.getValue(CameraBlock.FACING);
			float yaw = entry.has("yaw") ? entry.get("yaw").getAsFloat() : facing.toYRot();
			float pitch = entry.has("pitch") ? entry.get("pitch").getAsFloat() : 25.0F;
			double fov = entry.has("fov") ? entry.get("fov").getAsDouble() : DEFAULT_FOV;
			double range = entry.has("range") ? entry.get("range").getAsDouble() : DEFAULT_RANGE;
			double sweep = entry.has("sweep") ? entry.get("sweep").getAsDouble() : 0.0;
			String name = entry.has("name") ? entry.get("name").getAsString() : "";
			Optional<String> panel = entry.has("panel") ? Optional.of(entry.get("panel").getAsString()) : Optional.empty();
			// The eye hangs just in front of the lens: from inside the housing, its own faces showed at the edge of the
			// operator's picture whenever the camera turned to a side.
			Vec3 eye = Vec3.atCenterOf(pos).add(facing.getStepX() * EYE_OUT, 0.06, facing.getStepZ() * EYE_OUT);
			Camera camera = new Camera(this.cameras.size(), id, pos, eye, yaw, pitch, fov, range, sweep, name, panel);
			panel.ifPresent(panelId -> this.round.map().object(panelId).map(MapObject::pos).map(this.round::toWorld)
					.ifPresent(panelPos -> this.panels.computeIfAbsent(panelId, key -> new Panel(key, panelPos)).cameras.add(camera)));
			CameraEye lens = new CameraEye(PolnochEntities.CAMERA_EYE, level);
			lens.snapTo(eye.x, eye.y - 0.1, eye.z, yaw, pitch);
			camera.eye = level.addFreshEntity(lens) ? lens : null;

			level.setBlock(pos, state.setValue(CameraBlock.POWERED, true), Block.UPDATE_CLIENTS);
			this.cameras.add(camera);
		}

		for (Panel panel : this.panels.values()) {
			BlockState state = level.getBlockState(panel.pos);

			if (state.is(PolnochBlocks.CAMERA_PANEL)) {
				level.setBlock(panel.pos, state.setValue(CameraPanelBlock.FUSE, true), Block.UPDATE_CLIENTS);
			}
		}

		if (!this.cameras.isEmpty()) {
			Polnoch.LOGGER.info("Round #{}: {} camera(s), {} panel(s)", this.round.id(), this.cameras.size(), this.panels.size());
		}
	}

	// --- Every tick -------------------------------------------------------------------------------------------

	void tick() {
		if (this.cameras.isEmpty()) {
			return;
		}

		int now = this.round.playTicks();

		for (Camera camera : this.cameras) {
			if (!camera.powered) {
				continue;
			}

			camera.turn(now);

			if (camera.eye != null) {
				camera.eye.snapTo(camera.eyePos.x, camera.eyePos.y - 0.1, camera.eyePos.z, camera.yaw, camera.pitch);
				camera.eye.setYHeadRot(camera.yaw);
			}

			if (now % 2 == 0 && now >= camera.restUntil) {
				watch(camera, now);
			}
		}

		if (now % 10 == 0) {
			keepOperators();
		}
	}

	/** The meter of every player in play: up while the camera sees them, down while it does not. */
	private void watch(Camera camera, int now) {
		ServerPlayer spotted = null;

		for (ServerPlayer player : this.round.playersInPlay()) {
			UUID id = player.getUUID();
			int meter = camera.meters.getOrDefault(id, 0);
			meter = sees(camera, player) ? meter + 2 : Math.max(0, meter - 1);
			camera.meters.put(id, meter);

			if (meter >= DETECT_TICKS && spotted == null) {
				spotted = player;
			}
		}

		if (spotted != null) {
			alarm(camera, spotted, now);
		}
	}

	/** Whether the camera sees the player now: in its cone, its range and the player's visibility, in a line of sight. */
	public boolean sees(Camera camera, ServerPlayer player) {
		Optional<Senses.Sighting> sighting = this.round.senses().sight(camera.eyePos, player);

		if (sighting.isEmpty() || !this.round.onFeet(player.getUUID())) {
			return false;
		}

		Vec3 target = player.getBoundingBox().getCenter();
		Vec3 to = target.subtract(camera.eyePos);
		double distance = to.length();

		if (distance > Math.min(camera.range, sighting.get().range()) || distance < 0.01) {
			return false;
		}

		Vec3 look = Vec3.directionFromRotation(camera.pitch, camera.yaw);

		if (look.dot(to.scale(1.0 / distance)) < Math.cos(Math.toRadians(camera.fov / 2.0))) {
			return false;
		}

		return sighting.get().lineOfSight();
	}

	private void alarm(Camera camera, ServerPlayer player, int now) {
		camera.restUntil = now + ALARM_REST_TICKS;
		camera.meters.clear();
		this.alarms++;
		ServerLevel level = this.round.level();
		level.playSound(null, camera.pos, SoundEvents.TRIAL_SPAWNER_DETECT_PLAYER, SoundSource.BLOCKS, 1.6F, 0.7F);
		level.playSound(null, camera.pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.8F, 1.8F);
		level.sendParticles(ParticleTypes.ELECTRIC_SPARK, camera.eyePos.x, camera.eyePos.y, camera.eyePos.z, 6, 0.1, 0.1, 0.1, 0.02);
		this.round.enemies().cameraAlarm(camera.eyePos, player, CALL_RADIUS, CALLED);
		this.round.actionBar(player, Component.translatable("message.polnoch.camera.spotted"));
		Polnoch.LOGGER.info("Round #{}: camera {} raised the alarm on {}", this.round.id(), camera.id, player.getName().getString());
	}

	// --- Fuse panels ----------------------------------------------------------------------------------------------

	/** Knocking the fuse out of the panel a player looks at. Empty when the block is not a panel of this round with a fuse. */
	Optional<Interaction> interaction(ServerPlayer player, BlockPos pos) {
		Panel panel = null;

		for (Panel candidate : this.panels.values()) {
			if (candidate.pos.equals(pos)) {
				panel = candidate;
			}
		}

		if (panel == null || !panel.fuse) {
			return Optional.empty();
		}

		Panel chosen = panel;
		return Interaction.hold("camera_panel:" + pos.asLong(), Component.translatable("hud.polnoch.hint.camera_panel"),
						Component.translatable("hud.polnoch.action.camera_panel"), PANEL_HOLD_TICKS, holder -> knockOut(holder, chosen))
				.valid(holder -> chosen.fuse)
				.optional();
	}

	/** The fuse of a panel is out: its cameras go dark, their operators move on. */
	public void knockOut(ServerPlayer player, Panel panel) {
		if (!panel.fuse) {
			return;
		}

		panel.fuse = false;
		ServerLevel level = this.round.level();
		BlockState state = level.getBlockState(panel.pos);

		if (state.is(PolnochBlocks.CAMERA_PANEL)) {
			level.setBlock(panel.pos, state.setValue(CameraPanelBlock.FUSE, false), Block.UPDATE_CLIENTS);
		}

		level.playSound(null, panel.pos, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 1.0F, 0.6F);
		level.playSound(null, panel.pos, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.7F, 1.6F);
		Vec3 at = Vec3.atCenterOf(panel.pos);
		level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 10, 0.2, 0.2, 0.2, 0.05);

		for (Camera camera : panel.cameras) {
			camera.powered = false;
			camera.meters.clear();
			BlockState block = level.getBlockState(camera.pos);

			if (block.is(PolnochBlocks.CAMERA)) {
				level.setBlock(camera.pos, block.setValue(CameraBlock.POWERED, false), Block.UPDATE_CLIENTS);
			}
		}

		this.round.actionBar(player, Component.translatable("message.polnoch.camera.fuse_out", panel.cameras.size()));
		this.round.post(new TrialEvent(EventKind.CAMERA_OFF, panel.id, Optional.of(player.getUUID()), Optional.of(at), -1));
		Polnoch.LOGGER.info("Round #{}: {} knocked the fuse out of panel {} ({} camera(s) dark)", this.round.id(), player.getName().getString(), panel.id,
				panel.cameras.size());
		keepOperators();
	}

	// --- Operators --------------------------------------------------------------------------------------------------

	/**
	 * The camera keys of a player who watches the round (the module key: the next camera, the night vision key: the one
	 * before). False when the player cannot watch cameras now: in play, outside, or no camera has power.
	 */
	boolean key(ServerPlayer player, int step) {
		Optional<Participant> participant = this.round.participant(player.getUUID());

		if (participant.isEmpty() || participant.get().role().inPlay() || !participant.get().inside() || player.level() != this.round.level()) {
			return false;
		}

		List<Camera> live = powered();

		if (live.isEmpty()) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.camera.none"));
			return false;
		}

		Camera current = this.operators.get(player.getUUID());
		int index = current == null ? (step > 0 ? 0 : live.size() - 1) : Math.floorMod(live.indexOf(current) + step, live.size());

		if (current != null && !live.contains(current)) {
			index = 0;
		}

		watch(player, participant.get(), live.get(index));
		return true;
	}

	private void watch(ServerPlayer player, Participant participant, Camera camera) {
		if (camera.eye == null) {
			return;
		}

		this.operators.put(player.getUUID(), camera);
		participant.setWatching(null);
		participant.setFreeCamera(false);
		player.setCamera(camera.eye);
		send(player);
	}

	/** Operators on a camera that went dark move to the next one; those who left the camera are forgotten. */
	private void keepOperators() {
		if (this.operators.isEmpty()) {
			return;
		}

		List<Camera> live = powered();

		for (Map.Entry<UUID, Camera> entry : List.copyOf(this.operators.entrySet())) {
			Optional<ServerPlayer> player = this.round.player(entry.getKey());
			Optional<Participant> participant = this.round.participant(entry.getKey());

			if (player.isEmpty() || participant.isEmpty() || participant.get().role().inPlay() || !participant.get().inside()
					|| player.get().getCamera() != entry.getValue().eye) {
				stopOperating(entry.getKey(), player);
				continue;
			}

			if (!entry.getValue().powered) {
				if (live.isEmpty()) {
					player.get().sendOverlayMessage(Component.translatable("message.polnoch.camera.all_dark"));
					stopOperating(entry.getKey(), player);
					player.get().setCamera(player.get());
				} else {
					player.get().sendOverlayMessage(Component.translatable("message.polnoch.camera.went_dark"));
					watch(player.get(), participant.get(), live.getFirst());
				}
			}
		}
	}

	private void stopOperating(UUID id, Optional<ServerPlayer> player) {
		this.operators.remove(id);
		player.ifPresent(viewer -> PolnochNetwork.send(viewer, OperatorPayload.HIDDEN));
	}

	private void send(ServerPlayer player) {
		Camera camera = this.operators.get(player.getUUID());

		if (camera == null) {
			PolnochNetwork.send(player, OperatorPayload.HIDDEN);
			return;
		}

		List<Camera> live = powered();
		PolnochNetwork.send(player, new OperatorPayload(true, live.indexOf(camera) + 1, live.size(), camera.id, camera.name));
	}

	private List<Camera> powered() {
		return this.cameras.stream().filter(camera -> camera.powered && camera.eye != null).toList();
	}

	/** Whether the player watches a camera of this round now. */
	public boolean operating(UUID player) {
		return this.operators.containsKey(player);
	}

	/** Where an operator looks from (their camera's eye), for their marks. */
	public Optional<Vec3> viewpoint(UUID player) {
		return watched(player).map(camera -> camera.eyePos);
	}

	/** The camera an operator watches. */
	public Optional<Camera> watched(UUID player) {
		return Optional.ofNullable(this.operators.get(player));
	}

	/** Whether the entity is the eye of a camera of this round (a player watching it stays on it). */
	public boolean isEye(Entity entity) {
		return entity instanceof CameraEye && this.cameras.stream().anyMatch(camera -> camera.eye == entity);
	}

	/** Takes the eyes down (the instance is wiped with the map); operators see through their own eyes again. */
	void clear() {
		for (UUID id : List.copyOf(this.operators.keySet())) {
			Optional<ServerPlayer> player = this.round.player(id);
			stopOperating(id, player);
			player.ifPresent(viewer -> viewer.setCamera(viewer));
		}

		for (Camera camera : this.cameras) {
			if (camera.eye != null) {
				camera.eye.discard();
			}
		}
	}

	// --- What tests read --------------------------------------------------------------------------------------------

	public List<Camera> cameras() {
		return List.copyOf(this.cameras);
	}

	public Optional<Camera> camera(String id) {
		return this.cameras.stream().filter(camera -> camera.id.equals(id)).findFirst();
	}

	public Optional<Panel> panel(String id) {
		return Optional.ofNullable(this.panels.get(id));
	}

	/** Alarms the cameras raised in the round. */
	public int alarms() {
		return this.alarms;
	}

	/** A camera of the round, in the world. */
	public static final class Camera {
		private final int index;
		private final String id;
		private final BlockPos pos;
		private final Vec3 eyePos;
		private final float baseYaw;
		private final float basePitch;
		private final double fov;
		private final double range;
		private final double sweep;
		private final String name;
		private final Optional<String> panel;
		private final Map<UUID, Integer> meters = new HashMap<>();
		private CameraEye eye;
		private boolean powered = true;
		private float yaw;
		private float pitch;
		private int restUntil;

		private Camera(int index, String id, BlockPos pos, Vec3 eyePos, float yaw, float pitch, double fov, double range, double sweep, String name,
				Optional<String> panel) {
			this.index = index;
			this.id = id;
			this.pos = pos;
			this.eyePos = eyePos;
			this.baseYaw = yaw;
			this.basePitch = pitch;
			this.yaw = yaw;
			this.pitch = pitch;
			this.fov = fov;
			this.range = range;
			this.sweep = sweep;
			this.name = name;
			this.panel = panel;
		}

		/** A sweeping camera turns slowly from side to side; the phase differs between the cameras of a map. */
		private void turn(int now) {
			if (this.sweep <= 0.0) {
				return;
			}

			float phase = (now + this.index * 37) % SWEEP_TICKS / (float) SWEEP_TICKS;
			this.yaw = this.baseYaw + (float) this.sweep * Mth.sin(phase * Mth.TWO_PI);
		}

		public String id() {
			return this.id;
		}

		public BlockPos pos() {
			return this.pos;
		}

		public Vec3 eyePos() {
			return this.eyePos;
		}

		public float yaw() {
			return this.yaw;
		}

		public float pitch() {
			return this.pitch;
		}

		public boolean powered() {
			return this.powered;
		}

		public Optional<String> panel() {
			return this.panel;
		}

		public Optional<CameraEye> eye() {
			return Optional.ofNullable(this.eye);
		}

		/**
		 * Where the camera is in its sweep: −1 and 1 at its two ends (where it turns back, hardly moving), 0 in the middle;
		 * 0 for a camera that does not sweep.
		 */
		public double sweepPosition() {
			return this.sweep <= 0.0 ? 0.0 : Mth.clamp((this.yaw - this.baseYaw) / this.sweep, -1.0, 1.0);
		}

		/** How long (ticks) the camera has seen the player, all told, since its last alarm. */
		public int meter(UUID player) {
			return this.meters.getOrDefault(player, 0);
		}

		/** Turns the camera to look at a point (tests: a camera that does not sweep looks where it is told). */
		public void lookAt(Vec3 target) {
			Vec3 to = target.subtract(this.eyePos);
			this.yaw = (float) (Mth.atan2(to.z, to.x) * Mth.RAD_TO_DEG) - 90.0F;
			this.pitch = (float) (-(Mth.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)) * Mth.RAD_TO_DEG));
		}

		@Override
		public String toString() {
			return this.id + "@" + this.pos.toShortString() + (this.powered ? "" : " dark") + " yaw " + this.yaw + " (base " + this.baseYaw + ")"
					+ " pitch " + this.pitch + " (base " + this.basePitch + ")";
		}
	}

	/** A fuse panel of the round: its cameras go dark when its fuse is knocked out. */
	public static final class Panel {
		private final String id;
		private final BlockPos pos;
		private final List<Camera> cameras = new ArrayList<>();
		private boolean fuse = true;

		private Panel(String id, BlockPos pos) {
			this.id = id;
			this.pos = pos;
		}

		public String id() {
			return this.id;
		}

		public BlockPos pos() {
			return this.pos;
		}

		public boolean fuse() {
			return this.fuse;
		}

		public List<Camera> cameras() {
			return List.copyOf(this.cameras);
		}
	}
}
