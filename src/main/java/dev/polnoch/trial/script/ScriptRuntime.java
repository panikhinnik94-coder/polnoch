package dev.polnoch.trial.script;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.Polnoch;
import dev.polnoch.objective.RoundObject;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundOutcome;
import dev.polnoch.trial.TrialDefinition;

/**
 * The scripted side of a round: flags, timers and triggers from the trial JSON, and the actions they run
 * (the director runs the same actions in its scenes).
 */
public final class ScriptRuntime {
	private final Round round;
	private final List<TriggerDefinition> triggers;
	private final boolean[] fired;
	private final Map<String, Boolean> flags = new HashMap<>();
	private final Map<String, Timer> timers = new LinkedHashMap<>();

	public ScriptRuntime(Round round, TrialDefinition definition) {
		this.round = round;
		this.triggers = definition.triggers();
		this.fired = new boolean[this.triggers.size()];

		for (TimerDefinition timer : definition.timers()) {
			this.timers.put(timer.id(), new Timer(timer));
		}
	}

	/** Starts the autostart timers (when the round starts playing). */
	public void start() {
		for (Timer timer : this.timers.values()) {
			if (timer.definition.autostart()) {
				timer.start();
			}
		}
	}

	public void tick() {
		for (Timer timer : this.timers.values()) {
			if (timer.running && --timer.remaining <= 0) {
				if (timer.definition.repeat()) {
					timer.remaining = timer.definition.ticks();
				} else {
					timer.running = false;
				}

				this.round.post(TrialEvent.of(EventKind.TIMER_FIRED, timer.definition.id()));
			}
		}
	}

	/** Runs the triggers that match the event and whose conditions hold. */
	public void onEvent(TrialEvent event) {
		for (int i = 0; i < this.triggers.size(); i++) {
			TriggerDefinition trigger = this.triggers.get(i);

			if ((trigger.once() && this.fired[i]) || !trigger.matches(event) || !trigger.conditions().stream().allMatch(this::holds)) {
				continue;
			}

			this.fired[i] = true;

			for (ActionDefinition action : trigger.actions()) {
				run(action, event.player());
			}
		}
	}

	public boolean holds(ConditionDefinition condition) {
		return switch (condition.type()) {
			case TASK_COMPLETED -> this.round.isTaskDone(condition.task().orElse("")) == condition.value();
			case STAGE_COMPLETED -> this.round.isStageDone(condition.stage().orElse("")) == condition.value();
			case FLAG -> flag(condition.flag().orElse("")) == condition.value();
			case PLAYERS_IN_ZONE -> this.round.playersInPlayIn(condition.zone().orElse("")).size() >= condition.count();
			case ELAPSED -> this.round.playTicks() >= condition.seconds() * 20;
			case ACTIVE_PLAYERS -> this.round.playersInPlay().size() >= condition.count();
		};
	}

	/** Runs an action of a scene (no player of its own). */
	public void run(ActionDefinition action) {
		run(action, Optional.empty());
	}

	/** Runs an action; {@code player} is the player of the event that fired the trigger, if any. */
	public void run(ActionDefinition action, Optional<UUID> player) {
		switch (action.type()) {
			case MESSAGE -> message(action, player);
			case SOUND -> action.sound().flatMap(BuiltInRegistries.SOUND_EVENT::getOptional).ifPresent(sound -> sound(sound, action));
			case SAY -> action.line().ifPresent(this.round.sound()::say);
			case START_TIMER -> action.timer().ifPresent(this::startTimer);
			case STOP_TIMER -> action.timer().ifPresent(this::stopTimer);
			case SET_FLAG -> action.flag().ifPresent(flag -> this.flags.put(flag, action.value()));
			case COMPLETE_TASK -> action.task().ifPresent(task -> this.round.objectives().completeTask(task));
			case PLAY_SCENE -> action.scene().ifPresent(scene -> this.round.director().play(scene));
			case DOOR -> action.object().ifPresent(object -> this.round.setDoor(object, action.value()));
			case SET_BLOCK -> action.object().ifPresent(object -> action.block().ifPresent(state -> this.round.setObjectBlock(object, state)));
			case END_ROUND -> this.round.finish(action.value() ? RoundOutcome.SUCCESS : RoundOutcome.FAILED);
			case DAMAGE -> damage(action.amount(), player);
			case GIVE -> action.item().flatMap(BuiltInRegistries.ITEM::getOptional).ifPresent(item -> give(item, action.amount(), player));
			case CLOUD -> cloud(action.amount(), player);
			case NOISE -> action.object().flatMap(this.round::object).ifPresent(object -> noise(object.pos(), action.amount(), player));
			case POWER -> action.section().ifPresent(section -> this.round.power().set(section, action.value()));
			case SPAWN_ENEMY -> action.enemy().ifPresent(kind -> action.route().ifPresent(route -> this.round.spawnEnemy(kind, route)));
			case ENEMY_ROUTE -> action.enemy().ifPresent(kind -> action.route().ifPresent(route -> this.round.routeEnemy(kind, route)));
			case ENEMY_ROUND -> action.enemy().ifPresent(kind -> action.zone().ifPresent(zone -> this.round.enemyRound(kind, zone)));
			case ENEMY_HUNT -> action.enemy().ifPresent(kind -> action.object().ifPresent(object -> this.round.enemyHunt(kind, object)));
			case MOVE_PLAYERS -> action.zone().ifPresent(zone -> action.to().ifPresent(to -> this.round.movePlayers(zone, to)));
			case LIFT -> action.zone().ifPresent(zone -> this.round.lifts().send(zone));
			case SILENCE -> this.round.archive().setFloor(action.amount() / 100.0);
			case COLLAPSE -> action.object().ifPresent(object -> this.round.archive().collapse(object));
			case STACKS -> action.zone().ifPresent(zone -> this.round.archive().shuffle(zone));
		}
	}

	/**
	 * A sound of the script. With an object it is a sound of the pavilion at that object (at each of a group): whoever is
	 * within its reach hears it from there, through the doorways and muffled by doors like any other sound (stage 10) —
	 * the bell tells where the alarm is. Without one it is a signal with no place, played to every player of the round
	 * wherever they are.
	 */
	private void sound(SoundEvent sound, ActionDefinition action) {
		if (action.object().isEmpty()) {
			this.round.playSoundToAll(sound, action.volume(), action.pitch());
			return;
		}

		for (RoundObject object : this.round.objectsNamed(action.object().get())) {
			Vec3 at = Vec3.atCenterOf(object.pos());
			this.round.level().playSound(null, at.x, at.y, at.z, sound, SoundSource.BLOCKS, action.volume(), action.pitch());
		}
	}

	/**
	 * An alarm at a place (stage 6). Enemies only look into noises a player made, so it is put down to the event's player
	 * if they are in play, otherwise to the first player on their feet; with nobody on their feet nobody hears it.
	 */
	private void noise(BlockPos pos, int radius, Optional<UUID> player) {
		Optional<UUID> source = player.filter(id -> this.round.role(id).map(role -> role.inPlay()).orElse(false))
				.or(() -> this.round.playersAble().stream().findFirst().map(ServerPlayer::getUUID));
		this.round.noise(Vec3.atCenterOf(pos), NoiseKind.ALARM, radius, source);
	}

	/**
	 * Gives items to the event's player (or every player in play) the round inventory's way: consumables into their
	 * slots, key items into theirs (stage 5); whatever does not fit falls at their feet.
	 */
	private void give(Item item, int count, Optional<UUID> player) {
		for (ServerPlayer target : targets(player, this.round.playersInPlay())) {
			ItemStack left = this.round.gear().give(target, new ItemStack(item, count));

			if (!left.isEmpty()) {
				this.round.gear().drop(target, left);
			}
		}
	}

	/** Clouds the event's player (or every player in play) for {@code seconds} (stage 5, the gas). */
	private void cloud(int seconds, Optional<UUID> player) {
		for (ServerPlayer target : targets(player, this.round.playersAble())) {
			this.round.gear().cloud(target, seconds);
		}
	}

	/** The event's player if they are in play, otherwise {@code everyone}. */
	private List<ServerPlayer> targets(Optional<UUID> player, List<ServerPlayer> everyone) {
		return player.flatMap(this.round::player)
				.filter(target -> this.round.role(target.getUUID()).map(role -> role.inPlay()).orElse(false))
				.map(List::of)
				.orElse(everyone);
	}

	/** Hurts the event's player (or every player in play on their feet) by {@code percent} of their max health. */
	private void damage(int percent, Optional<UUID> player) {
		List<ServerPlayer> targets = player.flatMap(this.round::player)
				.filter(target -> this.round.role(target.getUUID()).map(role -> role.inPlay()).orElse(false))
				.map(List::of)
				.orElseGet(this.round::playersAble);

		for (ServerPlayer target : targets) {
			target.hurtServer(target.level(), target.damageSources().generic(), target.getMaxHealth() * percent / 100.0F);
		}
	}

	private void message(ActionDefinition action, Optional<UUID> player) {
		Component text = Component.translatable(action.text().orElse(""));

		switch (action.display()) {
			case CHAT -> this.round.broadcast(text);
			case READER -> {
				Optional<ServerPlayer> reader = player.flatMap(id -> this.round.connectedPlayers().stream().filter(online -> online.getUUID().equals(id)).findFirst());

				if (reader.isPresent()) {
					this.round.read(reader.get(), text);
				} else if (player.isEmpty()) {
					// Nobody read it (a timer said it): everyone reads it over the kit (v0.6.2; it was the chat).
					for (ServerPlayer online : this.round.connectedPlayers()) {
						this.round.read(online, text);
					}
				}
			}
			case ACTIONBAR -> {
				for (ServerPlayer online : this.round.connectedPlayers()) {
					this.round.actionBar(online, text);
				}
			}
			case TITLE -> this.round.showTitle(text, action.subtitle().map(Component::translatable).orElse(null));
		}
	}

	public void startTimer(String id) {
		Timer timer = this.timers.get(id);

		if (timer == null) {
			Polnoch.LOGGER.warn("Round #{}: no timer '{}'", this.round.id(), id);
			return;
		}

		timer.start();
	}

	public void stopTimer(String id) {
		Timer timer = this.timers.get(id);

		if (timer != null) {
			timer.running = false;
		}
	}

	public boolean isTimerRunning(String id) {
		Timer timer = this.timers.get(id);
		return timer != null && timer.running;
	}

	/** Ticks until a running timer fires. */
	public Optional<Integer> timerRemaining(String id) {
		Timer timer = this.timers.get(id);
		return timer != null && timer.running ? Optional.of(timer.remaining) : Optional.empty();
	}

	public boolean flag(String flag) {
		return this.flags.getOrDefault(flag, false);
	}

	public void setFlag(String flag, boolean value) {
		this.flags.put(flag, value);
	}

	private static final class Timer {
		private final TimerDefinition definition;
		private boolean running;
		private int remaining;

		private Timer(TimerDefinition definition) {
			this.definition = definition;
		}

		private void start() {
			this.running = true;
			this.remaining = this.definition.ticks();
		}
	}
}
