package dev.polnoch.client.sound;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.resources.sounds.TickableSoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.mixin.ChannelAccessor;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.map.TrialMaps;
import dev.polnoch.net.AcousticsPayload;
import dev.polnoch.sound.SoundCatalog;
import dev.polnoch.stealth.RoomSound;
import dev.polnoch.trial.instance.InstancePool;

/**
 * The acoustics of a pavilion (stage 10): «портальный звук». The client carries every sound of the world over the
 * rooms of the map the way the enemies hear the players' noises ({@link RoomSound}, with the costs of a closed door
 * and of a wall its server sent — {@link AcousticsPayload}):
 *
 * <ul>
 * <li><b>where it comes from</b>: a sound in another room is heard from the last doorway on its way, not through the
 *     wall; a sound that only gets through the wall comes from where it is;</li>
 * <li><b>how loud</b>: as far away as its way is long — the sound is put that far along the direction it comes from,
 *     and the game's own fading over distance does the rest (a way longer than the sound carries is silence);</li>
 * <li><b>how muffled</b>: what of the way is closed doors and walls takes the highs off (a low-pass filter), every
 *     doorway a little more; a player shut in a locker or lying unconscious hears everything dulled;</li>
 * <li><b>the room</b>: every sound is sent to one reverberation, that of the room the listener stands in — the maps
 *     name it for every room ({@code reverb_zones}): a closet, a ward, a hall, a corridor, a stairwell.</li>
 * </ul>
 * A sound is looked at when the game starts it ({@code mixin.SoundEngineMixin}) and again every few ticks while it
 * plays: the listener walks, doors open. Sounds with no place (the music, the interface, the player's own breath) are
 * left alone. The filter and the reverberation are OpenAL's EFX ({@link Efx}); without them the direction and the
 * distance still work. Switched off in the settings — or with Sound Physics Remastered installed, which does this
 * job its own way — every sound is the game's again.
 */
public final class ClientAcoustics {
	/** Tracked sounds are looked at again this often, ticks. */
	private static final int EVERY = 2;
	/** No more sounds than this are followed at once (the oldest are let go). */
	private static final int MAX_TRACKED = 48;
	private static final int MAX_REMEMBERED = 64;
	/** A sound that comes in from nearer than this is heard from where it really is: a doorway underfoot has no direction. */
	private static final double MIN_FROM = 0.75;
	/** The highs that get through a block of closed door or wall cost: {@code exp(-MUFFLE × blocked)}. */
	private static final double MUFFLE = 0.26;
	/** What a doorway on the way takes off the highs. */
	private static final float PER_PORTAL = 0.86F;
	/** The dullest a sound gets. */
	private static final float MIN_HF = 0.03F;
	/** What a locker's or crate's door takes off everything its occupant hears, and what lying unconscious does. */
	private static final float SHUT_IN_HF = 0.45F;
	private static final float DOWNED_HF = 0.2F;
	private static final float DOWNED_GAIN = 0.7F;
	private static final String OTHER_ACOUSTICS_MOD = "sound_physics_remastered";

	private static final Map<SoundInstance, Tracked> TRACKED = new LinkedHashMap<>();
	private static final Map<String, Efx.Reverb> REVERB_BY_ROOM = new LinkedHashMap<>();
	/** How each sound event was last heard (the overlay and the tests ask by name); no more than {@value #MAX_REMEMBERED}. */
	private static final Map<Identifier, Heard> LAST_BY_SOUND = new LinkedHashMap<>();
	private static AcousticsPayload payload;
	private static RoomGraph.Placed rooms;
	private static boolean otherMod;
	private static long ticks;
	private static String room = "";
	private static Efx.Reverb reverb = Efx.Reverb.ROOM;
	private static float listenerHf = 1.0F;
	private static float listenerGain = 1.0F;
	private static int started;
	private static int bent;
	private static int muffled;
	private static int silenced;
	private static Heard last;

	private ClientAcoustics() {
	}

	/** A sound that is followed while it plays. */
	private static final class Tracked {
		private final ChannelAccess.ChannelHandle handle;
		private final float range;
		/** Whether the game itself moves this sound every tick (then only its filter is ours). */
		private final boolean movedByGame;
		private Supplier<Vec3> source;
		private Vec3 placed;

		private Tracked(ChannelAccess.ChannelHandle handle, float range, boolean movedByGame, Supplier<Vec3> source) {
			this.handle = handle;
			this.range = range;
			this.movedByGame = movedByGame;
			this.source = source;
		}
	}

	/**
	 * How the last sound of the world was heard (the debug overlay and the tests read it).
	 *
	 * @param sound   its event
	 * @param serial  which of the sounds the acoustics have looked at it was, from 1
	 * @param cost    the length of its way, blocks (infinite: not heard)
	 * @param direct  the straight distance to it, blocks
	 * @param blocked what of the way is closed doors and walls, blocks
	 * @param portals the doorways on the way
	 * @param gainHf  the highs that got through, 0–1
	 */
	public record Heard(Identifier sound, int serial, double cost, double direct, double blocked, int portals, float gainHf) {
		/** It came in through a doorway, not from where it is. */
		public boolean bent() {
			return this.portals > 0;
		}
	}

	public static void init() {
		otherMod = FabricLoader.getInstance().isModLoaded(OTHER_ACOUSTICS_MOD);

		if (otherMod) {
			Polnoch.LOGGER.info("Sound Physics Remastered is installed: the mod's own acoustics stay off");
		}

		ClientPlayNetworking.registerGlobalReceiver(AcousticsPayload.TYPE, (received, context) -> {
			set(received);
			// The player came into a pavilion: nobody of the round before is still speaking there, and none of its
			// words stay on the screen (a line said as that round ended would otherwise open this one).
			ClientVoice.reset(context.client());
		});
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> reset());
		ClientTickEvents.END_CLIENT_TICK.register(ClientAcoustics::tick);
	}

	// --- What the overlay and tests may ask -------------------------------------------------------------

	/** Whether the acoustics work on the sounds of this moment: in the pavilion of a round, switched on. */
	public static boolean active(Minecraft client) {
		return payload != null && !otherMod && SoundSettings.acoustics() && client.level != null && client.player != null
				&& ClientTrialState.inRound() && InstancePool.isInstance(client.level.dimension());
	}

	/** The room the listener stands in ({@code room_ward_3}), empty off the rooms. */
	public static String room() {
		return room;
	}

	/** The reverberation of that room: {@code small}, {@code room}, {@code large}, {@code hall}, {@code corridor}, {@code stairwell}. */
	public static String reverb() {
		return reverb.name();
	}

	/** Sounds of the world the acoustics have looked at in this round. */
	public static int started() {
		return started;
	}

	/** Of them, those that came in through a doorway. */
	public static int bent() {
		return bent;
	}

	/** Of them, those that came muffled by a door or a wall. */
	public static int muffled() {
		return muffled;
	}

	/** The game's own footsteps that were not played in this round. */
	public static int silenced() {
		return silenced;
	}

	/** Sounds followed now. */
	public static int tracked() {
		return TRACKED.size();
	}

	/** How the last sound of the world was heard, if any was in this round. */
	public static Optional<Heard> last() {
		return Optional.ofNullable(last);
	}

	/** How a sound event was heard the last time it played ({@code polnoch:door.slam}), if it has. */
	public static Optional<Heard> last(Identifier sound) {
		return Optional.ofNullable(LAST_BY_SOUND.get(sound));
	}

	/** The latest of the mod's sounds whose name starts so ({@code step.}, {@code voice.orderly.}), if any was heard. */
	public static Optional<Heard> lastOf(String prefix) {
		Heard latest = null;

		for (Map.Entry<Identifier, Heard> entry : LAST_BY_SOUND.entrySet()) {
			if (entry.getKey().getNamespace().equals(Polnoch.MOD_ID) && entry.getKey().getPath().startsWith(prefix)
					&& (latest == null || entry.getValue().serial() > latest.serial())) {
				latest = entry.getValue();
			}
		}

		return Optional.ofNullable(latest);
	}

	/** {@code ready}, {@code no efx}, {@code failed}, {@code idle}; {@code other mod} with Sound Physics Remastered; {@code off} in the settings. */
	public static String effects() {
		return otherMod ? "other mod" : SoundSettings.acoustics() ? Efx.status() : "off";
	}

	/** How many times a sound got its filter and reverberation. */
	public static int filtered() {
		return Efx.filtered();
	}

	// --- The sound engine's calls (mixin) ---------------------------------------------------------------

	/** The game's own footsteps of players are not played in a pavilion: the round sends its own. */
	public static boolean silenced(SoundInstance instance) {
		if (payload == null || instance.getSource() != SoundSource.PLAYERS) {
			return false;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.level == null || !ClientTrialState.inRound() || !InstancePool.isInstance(client.level.dimension())) {
			return false;
		}

		Identifier id = instance.getIdentifier();

		if (id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) && id.getPath().endsWith(".step")) {
			silenced++;
			return true;
		}

		return false;
	}

	/** The game started a sound: a sound of the world gets its acoustics and is followed from now on. */
	public static void started(SoundInstance instance, ChannelAccess.ChannelHandle handle) {
		Minecraft client = Minecraft.getInstance();

		// The signals of the script and the pings come in the master category at the player's own head: they have no place.
		if (!active(client) || instance.isRelative() || instance.getAttenuation() == SoundInstance.Attenuation.NONE
				|| instance.getSource() == SoundSource.MUSIC || instance.getSource() == SoundSource.UI || instance.getSource() == SoundSource.MASTER) {
			return;
		}

		Sound sound = instance.getSound();
		Identifier id = instance.getIdentifier();

		if (sound == null) {
			return;
		}

		// Nor has a sound of the catalog without a reach, whatever category it came in: it is not a sound of the room.
		if (id.getNamespace().equals(Polnoch.MOD_ID) && SoundCatalog.event(id.getPath()).map(event -> event.reach() <= 0.0F).orElse(false)) {
			return;
		}

		float range = Math.max(instance.getVolume(), 1.0F) * sound.getAttenuationDistance();

		if (!(range > 0.0F)) {
			return;
		}

		Vec3 at = new Vec3(instance.getX(), instance.getY(), instance.getZ());
		Tracked tracked = new Tracked(handle, range, instance instanceof TickableSoundInstance, () -> at);

		if (tracked.movedByGame) {
			// It moves with something: where it is now is asked every time.
			tracked.source = () -> new Vec3(instance.getX(), instance.getY(), instance.getZ());
		}

		while (TRACKED.size() >= MAX_TRACKED) {
			Iterator<SoundInstance> oldest = TRACKED.keySet().iterator();
			oldest.next();
			oldest.remove();
		}

		TRACKED.put(instance, tracked);
		started++;
		Heard heard = place(client, tracked, true);

		if (heard != null) {
			last = new Heard(instance.getIdentifier(), started, heard.cost(), heard.direct(), heard.blocked(), heard.portals(), heard.gainHf());
			LAST_BY_SOUND.remove(last.sound());

			while (LAST_BY_SOUND.size() >= MAX_REMEMBERED) {
				Iterator<Identifier> oldest = LAST_BY_SOUND.keySet().iterator();
				oldest.next();
				oldest.remove();
			}

			LAST_BY_SOUND.put(last.sound(), last);

			if (heard.bent()) {
				bent++;
			}

			if (heard.blocked() > 0.0) {
				muffled++;
			}
		}
	}

	/** A sound that follows something (an enemy that speaks): where it is now is asked from {@code source} from now on. */
	public static void follow(SoundInstance instance, Supplier<Vec3> source) {
		Tracked tracked = TRACKED.get(instance);

		if (tracked != null) {
			tracked.source = source;
		}
	}

	// --- Every tick -------------------------------------------------------------------------------------

	private static void set(AcousticsPayload received) {
		payload = received;
		REVERB_BY_ROOM.clear();
		rooms = null;
		// A new round: what the overlay tells of the sounds — how many, how the last one came — starts over.
		LAST_BY_SOUND.clear();
		last = null;
		started = 0;
		bent = 0;
		muffled = 0;
		silenced = 0;
		Identifier id = Identifier.tryParse(received.map());
		Optional<MapTemplate> map = id == null ? Optional.empty() : TrialMaps.get(id);

		if (map.isEmpty()) {
			Polnoch.LOGGER.warn("The acoustics of an unknown map '{}': sounds go straight", received.map());
			return;
		}

		rooms = new RoomGraph.Placed(map.get().rooms(), received.origin());
		JsonObject meta = map.get().meta();

		if (meta.has("reverb_zones") && meta.get("reverb_zones").isJsonObject()) {
			for (Map.Entry<String, JsonElement> entry : meta.getAsJsonObject("reverb_zones").entrySet()) {
				if (entry.getValue().isJsonObject() && entry.getValue().getAsJsonObject().has("reverb")) {
					REVERB_BY_ROOM.put(entry.getKey(), Efx.Reverb.byName(entry.getValue().getAsJsonObject().get("reverb").getAsString()));
				}
			}
		}

		Polnoch.LOGGER.info("Acoustics of {}: {} rooms with a reverberation, {} portals", received.map(), REVERB_BY_ROOM.size(),
				map.get().rooms().portals().size());
	}

	private static void reset() {
		payload = null;
		rooms = null;
		REVERB_BY_ROOM.clear();
		TRACKED.clear();
		LAST_BY_SOUND.clear();
		room = "";
		reverb = Efx.Reverb.ROOM;
		last = null;
	}

	private static void tick(Minecraft client) {
		ticks++;

		if (TRACKED.isEmpty() && payload == null) {
			return;
		}

		boolean active = active(client);

		if (active) {
			listen(client);
		}

		Iterator<Map.Entry<SoundInstance, Tracked>> iterator = TRACKED.entrySet().iterator();

		while (iterator.hasNext()) {
			Map.Entry<SoundInstance, Tracked> entry = iterator.next();
			Tracked tracked = entry.getValue();

			if (tracked.handle.isStopped() || !client.getSoundManager().isActive(entry.getKey())) {
				iterator.remove();
				continue;
			}

			if (!active) {
				// Switched off, or the round is over: the sound is the game's again.
				iterator.remove();
				Vec3 real = tracked.source.get();
				boolean move = !tracked.movedByGame;
				tracked.handle.execute(channel -> {
					if (move) {
						channel.setSelfPosition(real);
					}

					Efx.clear(((ChannelAccessor) channel).polnoch$getSource());
				});
				continue;
			}

			if (ticks % EVERY == 0) {
				place(client, tracked, false);
			}
		}
	}

	/** The room the listener is in, its reverberation, and what the listener's own state does to everything heard. */
	private static void listen(Minecraft client) {
		Vec3 ears = client.getSoundManager().getListenerTransform().position();
		String now = "";

		if (rooms != null && !rooms.graph().isEmpty()) {
			Optional<RoomGraph.Spot> spot = rooms.locate(ears);

			if (spot.isPresent()) {
				RoomGraph graph = rooms.graph();
				now = graph.areas().get(spot.get().areas(graph).getFirst()).room();
			}
		}

		room = now;
		reverb = REVERB_BY_ROOM.getOrDefault(now, Efx.Reverb.ROOM);
		LocalPlayer player = client.player;
		Optional<BodyState> body = ClientBody.state(player);
		listenerHf = 1.0F;
		listenerGain = 1.0F;

		if (body.map(BodyState::downed).orElse(false)) {
			listenerHf = DOWNED_HF;
			listenerGain = DOWNED_GAIN;
		} else if (body.map(state -> state.hiding().enclosed()).orElse(false)) {
			listenerHf = SHUT_IN_HF;
		}
	}

	/**
	 * Puts a sound where it is heard from and gives it its filter and reverberation.
	 *
	 * @param first the sound has just started: it is put there at once; later it glides
	 * @return how it was heard, or null when the world is gone
	 */
	private static Heard place(Minecraft client, Tracked tracked, boolean first) {
		ClientLevel level = client.level;

		if (level == null) {
			return null;
		}

		Vec3 ears = client.getSoundManager().getListenerTransform().position();
		Vec3 source = tracked.source.get();
		double direct = source.distanceTo(ears);
		RoomSound.Arrival arrival = arrival(level, source, ears, tracked.range);
		Vec3 target;
		float gainHf;
		float send;

		if (arrival.reaches()) {
			Vec3 from = arrival.from().subtract(ears);

			if (from.length() < MIN_FROM) {
				from = source.subtract(ears);
			}

			// As far along the way it comes in as the whole way is long: the game fades it over that distance.
			target = from.length() < 1.0E-3 ? ears : ears.add(from.normalize().scale(Math.max(arrival.cost(), 0.0)));
			double share = Math.min(1.0, arrival.cost() / tracked.range);
			gainHf = (float) (Math.exp(-MUFFLE * arrival.blocked()) * Math.pow(PER_PORTAL, arrival.portals()) * (1.0 - 0.3 * share));
			// The farther the sound, the more of what is heard of it is the room.
			send = reverb.send() * (float) (0.6 + 0.8 * share);
		} else {
			Vec3 from = source.subtract(ears);
			target = from.length() < 1.0E-3 ? ears : ears.add(from.normalize().scale(tracked.range * 1.1));
			gainHf = MIN_HF;
			send = 0.0F;
		}

		gainHf = Math.clamp(gainHf * listenerHf, MIN_HF, 1.0F);
		Vec3 placed = first || tracked.placed == null ? target : tracked.placed.lerp(target, 0.5);
		tracked.placed = placed;
		boolean move = !tracked.movedByGame;
		float gain = listenerGain;
		float hf = gainHf;
		float wet = Math.min(1.0F, send);
		Efx.Reverb preset = reverb;
		tracked.handle.execute(channel -> {
			if (move) {
				channel.setSelfPosition(placed);
			}

			Efx.apply(((ChannelAccessor) channel).polnoch$getSource(), gain, hf, wet, Math.min(1.0F, hf + 0.2F), preset);
		});
		return new Heard(null, 0, arrival.cost(), direct, arrival.blocked(), arrival.portals(), gainHf);
	}

	/** How a sound gets to the ears: over the rooms of the map, or straight where there are none. */
	private static RoomSound.Arrival arrival(ClientLevel level, Vec3 source, Vec3 ears, float range) {
		AcousticsPayload costs = payload;

		if (costs == null) {
			return new RoomSound.Arrival(source.distanceTo(ears), source, 0.0, 0);
		}

		if (rooms != null) {
			Optional<RoomSound> sound = RoomSound.over(level, rooms, source, range, costs.doorCost(), costs.wallCost());

			if (sound.isPresent()) {
				return sound.get().arrival(ears);
			}
		}

		return RoomSound.straight(level, source, ears, range, costs.doorCost(), costs.wallCost());
	}
}
