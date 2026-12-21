package dev.polnoch.trial.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.Polnoch;
import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;
import dev.polnoch.objective.CaseFile;
import dev.polnoch.sound.SoundCatalog;

/**
 * An action run by a trigger or a director scene.
 *
 * <pre>
 * {"type": "message", "text": "lang.key", "display": "chat|actionbar|title|reader", "subtitle": "lang.key"}
 *                                                            "reader" (v0.6.1): into the chat of the player of the event
 *                                                            alone — what a plan or a note they read says (every
 *                                                            player's chat when the event has no player)
 * {"type": "sound", "sound": "polnoch:pa.chime", "volume": 1, "pitch": 1}
 *                                                            a signal with no place: every player of the round hears it
 *                                                            wherever they are (the chime of the loudspeakers, the power)
 * {"type": "sound", "sound": "polnoch:alarm.bell", "object": "alarm"}
 *                                                            a sound of the pavilion at an object, or at each of a group
 *                                                            (stage 10): whoever is within its reach hears it from there,
 *                                                            through the doorways — the bell tells where the alarm is
 * {"type": "say", "line": "announcer.white_hospital.hint"}   someone speaks (stage 10): a voice line of the sound catalog —
 *                                                            heard, shown as a subtitle and written into the chat; the
 *                                                            announcer's and the loudspeakers' lines wait for one another
 * {"type": "start_timer", "timer": "hint"}     {"type": "stop_timer", "timer": "hint"}
 * {"type": "set_flag", "flag": "alarm", "value": true}
 * {"type": "complete_task", "task": "switch"}
 * {"type": "play_scene", "scene": "intro"}
 * {"type": "door", "object": "exit_door", "value": true}     opens (true) or closes a door object
 * {"type": "set_block", "object": "fuse_box", "block": "minecraft:copper_bulb[lit=true]"}   command syntax
 * {"type": "end_round", "value": true}                       ends the round: won (true) or lost
 * {"type": "damage", "amount": 35}                           hurts the player of the event (or everyone in play) by a share
 *                                                            of their health, percent
 * {"type": "give", "item": "polnoch:bottle", "amount": 1}    gives items to the player of the event (or everyone in play),
 *                                                            the round inventory's way (consumables into their slots)
 * {"type": "cloud", "amount": 12}                            clouds the player of the event (or everyone in play) for
 *                                                            that many seconds («помутнение», stage 5)
 * {"type": "noise", "object": "alarm", "amount": 30}         a noise at an object, heard that many blocks away (stage 6):
 *                                                            enemies take it for the player of the event (or the first
 *                                                            player on their feet) and come to look
 * Stage 15:
 * {"type": "power", "section": "ground", "value": true}      a power section of the trial gets its fuse and its light
 *                                                            (true), or goes dark (false); "*" — every section
 * {"type": "spawn_enemy", "enemy": "polnoch:shelest", "route": "shelest_wards"}
 *                                                            an enemy comes out at the first point of a route and patrols
 *                                                            it (not when one of its kind is already in the round)
 * {"type": "enemy_route", "enemy": "polnoch:shelest", "route": "shelest_upper"}
 *                                                            the enemy of that kind patrols another route from now on
 * {"type": "enemy_round", "enemy": "polnoch:shelest", "zone": "room_ward"}
 *                                                            the enemy checks the beds of the zone one by one («обход»)
 * {"type": "enemy_hunt", "enemy": "polnoch:shelest", "object": "shelest_morgue"}
 *                                                            the enemy is put at the object (spawned if it is not in the
 *                                                            round) and runs at the nearest player on their feet
 * {"type": "move_players", "zone": "lift_top", "to": "lift_bottom"}
 *                                                            whoever is in play inside the zone is moved to the same place
 *                                                            of the other zone (the lift): the zones are of one size
 * v0.5.1:
 * {"type": "lift", "zone": "lift_top"}                       the lift of the trial whose cabin this is goes to its other
 *                                                            cabin: the door shuts (a body in the doorway holds it for at
 *                                                            most its jam_seconds), the shut cabin is safe for the ride,
 *                                                            its landing below is cleared, its door opens (lift_arrived)
 * Stage 17, the archive:
 * {"type": "silence", "amount": 40}                          the scale of silence does not fall under so many percent from
 *                                                            now on (0 — it falls to nothing again)
 * {"type": "collapse", "object": "collapse_2"}               a cracked rack groans and comes down across its aisle
 * {"type": "stacks", "zone": "bay_1"}                        a bay of the mobile stacks opens another aisle by itself
 * </pre>
 * Messages (but those for the reader) and sounds go to every player of the round.
 */
public record ActionDefinition(Type type, Optional<String> text, Display display, Optional<String> subtitle, Optional<Identifier> sound,
		float volume, float pitch, Optional<String> timer, Optional<String> flag, boolean value, Optional<String> task, Optional<String> scene,
		Optional<String> object, Optional<BlockState> block, int amount, Extra extra) {
	public static final Codec<ActionDefinition> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<ActionDefinition>mapCodec(instance -> instance.group(
			PolnochCodecs.field("type", Type.CODEC).forGetter(ActionDefinition::type),
			PolnochCodecs.optional("text", Codec.STRING).forGetter(ActionDefinition::text),
			PolnochCodecs.optional("display", Display.CODEC, Display.CHAT).forGetter(ActionDefinition::display),
			PolnochCodecs.optional("subtitle", Codec.STRING).forGetter(ActionDefinition::subtitle),
			PolnochCodecs.optional("sound", Identifier.CODEC).forGetter(ActionDefinition::sound),
			PolnochCodecs.optional("volume", Codec.FLOAT, 1.0F).forGetter(ActionDefinition::volume),
			PolnochCodecs.optional("pitch", Codec.FLOAT, 1.0F).forGetter(ActionDefinition::pitch),
			PolnochCodecs.optional("timer", Codec.STRING).forGetter(ActionDefinition::timer),
			PolnochCodecs.optional("flag", Codec.STRING).forGetter(ActionDefinition::flag),
			PolnochCodecs.optional("value", Codec.BOOL, true).forGetter(ActionDefinition::value),
			PolnochCodecs.optional("task", Codec.STRING).forGetter(ActionDefinition::task),
			PolnochCodecs.optional("scene", Codec.STRING).forGetter(ActionDefinition::scene),
			PolnochCodecs.optional("object", Codec.STRING).forGetter(ActionDefinition::object),
			PolnochCodecs.optional("block", PolnochCodecs.BLOCK_STATE).forGetter(ActionDefinition::block),
			PolnochCodecs.optional("amount", Codec.INT, 0).forGetter(ActionDefinition::amount),
			Extra.MAP_CODEC.forGetter(ActionDefinition::extra)
	).apply(instance, ActionDefinition::new)));

	/**
	 * The fields of the later actions, in a group of their own (a record codec takes sixteen fields at most): the item
	 * of {@code give} (stage 3), those of stage 15 — an enemy, a route, a zone and the zone it leads to, a power
	 * section — and the voice line of {@code say} (stage 10).
	 */
	public record Extra(Optional<Identifier> item, Optional<Identifier> enemy, Optional<String> route, Optional<String> zone, Optional<String> to,
			Optional<String> section, Optional<String> line) {
		public static final MapCodec<Extra> MAP_CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
				PolnochCodecs.optional("item", Identifier.CODEC).forGetter(Extra::item),
				PolnochCodecs.optional("enemy", Identifier.CODEC).forGetter(Extra::enemy),
				PolnochCodecs.optional("route", Codec.STRING).forGetter(Extra::route),
				PolnochCodecs.optional("zone", Codec.STRING).forGetter(Extra::zone),
				PolnochCodecs.optional("to", Codec.STRING).forGetter(Extra::to),
				PolnochCodecs.optional("section", Codec.STRING).forGetter(Extra::section),
				PolnochCodecs.optional("line", Codec.STRING).forGetter(Extra::line)
		).apply(instance, Extra::new));
	}

	public Optional<Identifier> item() {
		return this.extra.item();
	}

	public Optional<Identifier> enemy() {
		return this.extra.enemy();
	}

	public Optional<String> route() {
		return this.extra.route();
	}

	public Optional<String> zone() {
		return this.extra.zone();
	}

	public Optional<String> to() {
		return this.extra.to();
	}

	public Optional<String> section() {
		return this.extra.section();
	}

	public Optional<String> line() {
		return this.extra.line();
	}

	void validate(String path, ScriptRefs refs, Checks checks) {
		List<String> used = new ArrayList<>(List.of("type"));

		switch (this.type) {
			case MESSAGE -> {
				used.addAll(List.of("text", "display", "subtitle"));
				required(path, "text", this.text, checks);
				checks.require(this.subtitle.isEmpty() || this.display == Display.TITLE, path + ".subtitle", "is only used with \"display\": \"title\"");
			}
			case SOUND -> {
				used.addAll(List.of("sound", "volume", "pitch", "object"));
				Optional<Identifier> played = required(path, "sound", this.sound, checks);
				played.ifPresent(id -> checks.require(BuiltInRegistries.SOUND_EVENT.containsKey(id), path + ".sound", "sound " + id + " is not registered"));
				checks.range(path + ".volume", this.volume, 0, 10).range(path + ".pitch", this.pitch, 0.5, 2);
				this.object.ifPresent(place -> {
					refs.object(path + ".object", place, checks);
					// At a place a sound needs a reach: a signal of the catalog (reach 0) is not heard a step away.
					played.filter(id -> id.getNamespace().equals(Polnoch.MOD_ID)).flatMap(id -> SoundCatalog.event(id.getPath()))
							.ifPresent(event -> checks.require(event.reach() > 0.0F, path + ".sound", "sound '" + event.name()
									+ "' has no reach in the sound catalog: it is a signal and cannot be played at an object"));
				});
			}
			case SAY -> {
				used.add("line");
				required(path, "line", line(), checks).ifPresent(id -> checks.require(SoundCatalog.line(id).isPresent(),
						path + ".line", "voice line '" + id + "' is not in the sound catalog"));
			}
			case START_TIMER, STOP_TIMER -> {
				used.add("timer");
				required(path, "timer", this.timer, checks).ifPresent(id -> refs.timer(path + ".timer", id, checks));
			}
			case SET_FLAG -> {
				used.addAll(List.of("flag", "value"));
				required(path, "flag", this.flag, checks);
			}
			case COMPLETE_TASK -> {
				used.add("task");
				required(path, "task", this.task, checks).ifPresent(id -> refs.task(path + ".task", id, checks));
			}
			case PLAY_SCENE -> {
				used.add("scene");
				required(path, "scene", this.scene, checks).ifPresent(id -> refs.scene(path + ".scene", id, checks));
			}
			case DOOR -> {
				used.addAll(List.of("object", "value"));
				required(path, "object", this.object, checks).ifPresent(id -> refs.object(path + ".object", id, checks));
			}
			case SET_BLOCK -> {
				used.addAll(List.of("object", "block"));
				required(path, "object", this.object, checks).ifPresent(id -> refs.object(path + ".object", id, checks));

				if (this.block.isEmpty()) {
					checks.problem(path, "action 'set_block' needs field 'block'");
				}
			}
			case END_ROUND -> used.add("value");
			case DAMAGE -> {
				used.add("amount");
				checks.range(path + ".amount", this.amount, 1, 100);
			}
			case GIVE -> {
				used.addAll(List.of("item", "amount"));
				required(path, "item", item(), checks).ifPresent(id -> checks.require(BuiltInRegistries.ITEM.containsKey(id),
						path + ".item", "item " + id + " is not registered"));
				checks.range(path + ".amount", this.amount, 1, 64);
			}
			case CLOUD -> {
				used.add("amount");
				checks.range(path + ".amount", this.amount, 1, 120);
			}
			case NOISE -> {
				used.addAll(List.of("object", "amount"));
				required(path, "object", this.object, checks).ifPresent(id -> refs.object(path + ".object", id, checks));
				checks.range(path + ".amount", this.amount, 1, 128);
			}
			case POWER -> {
				used.addAll(List.of("section", "value"));
				required(path, "section", section(), checks).ifPresent(id -> refs.section(path + ".section", id, checks));
			}
			case SPAWN_ENEMY, ENEMY_ROUTE -> {
				used.addAll(List.of("enemy", "route"));
				required(path, "enemy", enemy(), checks);
				required(path, "route", route(), checks).ifPresent(id -> refs.route(path + ".route", id, checks));
			}
			case ENEMY_ROUND -> {
				used.addAll(List.of("enemy", "zone"));
				required(path, "enemy", enemy(), checks);
				required(path, "zone", zone(), checks).ifPresent(id -> refs.zone(path + ".zone", id, checks));
			}
			case ENEMY_HUNT -> {
				used.addAll(List.of("enemy", "object"));
				required(path, "enemy", enemy(), checks);
				required(path, "object", this.object, checks).ifPresent(id -> refs.object(path + ".object", id, checks));
			}
			case LIFT -> {
				used.add("zone");
				required(path, "zone", zone(), checks).ifPresent(id -> refs.lift(path + ".zone", id, checks));
			}
			case SILENCE -> {
				used.add("amount");
				checks.range(path + ".amount", this.amount, 0, 95);
			}
			case COLLAPSE -> {
				used.add("object");
				required(path, "object", this.object, checks).ifPresent(id -> {
					refs.object(path + ".object", id, checks);
					checks.require(id.startsWith("collapse_") && refs.map().zone(id).isPresent(), path + ".object", "'" + id + "' is no rack that comes down"
							+ " (an object and a zone collapse_<n>)");
				});
			}
			case STACKS -> {
				used.add("zone");
				required(path, "zone", zone(), checks).ifPresent(id -> {
					refs.zone(path + ".zone", id, checks);
					checks.require(CaseFile.BAY.matcher(id).matches(), path + ".zone", "'" + id + "' is no bay of the mobile stacks (bay_<n>)");
				});
			}
			case MOVE_PLAYERS -> {
				used.addAll(List.of("zone", "to"));
				required(path, "zone", zone(), checks).ifPresent(id -> refs.zone(path + ".zone", id, checks));
				required(path, "to", to(), checks).ifPresent(id -> refs.zone(path + ".to", id, checks));
				zone().flatMap(refs.map()::zone).ifPresent(from -> to().flatMap(refs.map()::zone).ifPresent(into -> checks.require(
						from.max().subtract(from.min()).equals(into.max().subtract(into.min())), path + ".to",
						"zone '" + to().get() + "' is not of the size of zone '" + zone().get() + "'")));
			}
		}

		unused(path, "text", this.text.isPresent(), used, checks);
		unused(path, "display", this.display != Display.CHAT, used, checks);
		unused(path, "subtitle", this.subtitle.isPresent(), used, checks);
		unused(path, "sound", this.sound.isPresent(), used, checks);
		unused(path, "volume", this.volume != 1.0F, used, checks);
		unused(path, "pitch", this.pitch != 1.0F, used, checks);
		unused(path, "timer", this.timer.isPresent(), used, checks);
		unused(path, "flag", this.flag.isPresent(), used, checks);
		unused(path, "value", !this.value, used, checks);
		unused(path, "task", this.task.isPresent(), used, checks);
		unused(path, "scene", this.scene.isPresent(), used, checks);
		unused(path, "object", this.object.isPresent(), used, checks);
		unused(path, "block", this.block.isPresent(), used, checks);
		unused(path, "amount", this.amount != 0, used, checks);
		unused(path, "item", item().isPresent(), used, checks);
		unused(path, "enemy", enemy().isPresent(), used, checks);
		unused(path, "route", route().isPresent(), used, checks);
		unused(path, "zone", zone().isPresent(), used, checks);
		unused(path, "to", to().isPresent(), used, checks);
		unused(path, "section", section().isPresent(), used, checks);
		unused(path, "line", line().isPresent(), used, checks);
	}

	private <T> Optional<T> required(String path, String field, Optional<T> value, Checks checks) {
		if (value.isEmpty()) {
			checks.problem(path, "action '" + this.type.id() + "' needs field '" + field + "'");
		}

		return value;
	}

	private void unused(String path, String field, boolean present, List<String> used, Checks checks) {
		if (present && !used.contains(field)) {
			checks.problem(path + "." + field, "is not used by action '" + this.type.id() + "'");
		}
	}

	public enum Type {
		MESSAGE,
		SOUND,
		SAY,
		START_TIMER,
		STOP_TIMER,
		SET_FLAG,
		COMPLETE_TASK,
		PLAY_SCENE,
		DOOR,
		SET_BLOCK,
		END_ROUND,
		DAMAGE,
		GIVE,
		CLOUD,
		NOISE,
		POWER,
		SPAWN_ENEMY,
		ENEMY_ROUTE,
		ENEMY_ROUND,
		ENEMY_HUNT,
		MOVE_PLAYERS,
		LIFT,
		SILENCE,
		COLLAPSE,
		STACKS;

		public static final Codec<Type> CODEC = PolnochCodecs.enumCodec(Type.class, Type::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	/** Where a message is shown. */
	public enum Display {
		CHAT,
		ACTIONBAR,
		TITLE,
		/** v0.6.1: the chat of the player of the event alone (what they read); everyone's when the event has no player. */
		READER;

		public static final Codec<Display> CODEC = PolnochCodecs.enumCodec(Display.class, Display::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}
}
