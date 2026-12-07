package dev.polnoch.trial.script;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.data.Checks;
import dev.polnoch.data.PolnochCodecs;

/**
 * An action run by a trigger or a director scene.
 *
 * <pre>
 * {"type": "message", "text": "lang.key", "display": "chat|actionbar|title", "subtitle": "lang.key"}
 * {"type": "sound", "sound": "minecraft:block.note_block.bell", "volume": 1, "pitch": 1}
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
 * </pre>
 * Messages and sounds go to every player of the round.
 */
public record ActionDefinition(Type type, Optional<String> text, Display display, Optional<String> subtitle, Optional<Identifier> sound,
		float volume, float pitch, Optional<String> timer, Optional<String> flag, boolean value, Optional<String> task, Optional<String> scene,
		Optional<String> object, Optional<BlockState> block, int amount, Optional<Identifier> item) {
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
			PolnochCodecs.optional("item", Identifier.CODEC).forGetter(ActionDefinition::item)
	).apply(instance, ActionDefinition::new)));

	void validate(String path, ScriptRefs refs, Checks checks) {
		List<String> used = new ArrayList<>(List.of("type"));

		switch (this.type) {
			case MESSAGE -> {
				used.addAll(List.of("text", "display", "subtitle"));
				required(path, "text", this.text, checks);
				checks.require(this.subtitle.isEmpty() || this.display == Display.TITLE, path + ".subtitle", "is only used with \"display\": \"title\"");
			}
			case SOUND -> {
				used.addAll(List.of("sound", "volume", "pitch"));
				required(path, "sound", this.sound, checks).ifPresent(id -> checks.require(BuiltInRegistries.SOUND_EVENT.containsKey(id),
						path + ".sound", "sound " + id + " is not registered"));
				checks.range(path + ".volume", this.volume, 0, 10).range(path + ".pitch", this.pitch, 0.5, 2);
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
				required(path, "item", this.item, checks).ifPresent(id -> checks.require(BuiltInRegistries.ITEM.containsKey(id),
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
		unused(path, "item", this.item.isPresent(), used, checks);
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
		NOISE;

		public static final Codec<Type> CODEC = PolnochCodecs.enumCodec(Type.class, Type::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}

	/** Where a message is shown. */
	public enum Display {
		CHAT,
		ACTIONBAR,
		TITLE;

		public static final Codec<Display> CODEC = PolnochCodecs.enumCodec(Display.class, Display::id);

		public String id() {
			return this.name().toLowerCase(Locale.ROOT);
		}
	}
}
