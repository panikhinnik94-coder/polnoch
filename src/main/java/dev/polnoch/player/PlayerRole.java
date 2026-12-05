package dev.polnoch.player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.mojang.serialization.Codec;

import net.minecraft.world.level.GameType;

import dev.polnoch.data.PolnochCodecs;

/**
 * Role of a player in a round. The first four are the health stages of {@code dev.polnoch.body.HealthStage}
 * (цел → ранен → тяжело ранен → без сознания), driven by the player's body; the last three mean the player
 * watches. Roles can also be set by command for debugging.
 */
public enum PlayerRole {
	/** Цел: in play, unhurt. */
	INTACT(true, GameType.ADVENTURE),
	/** Ранен: in play, hurt: limps and bleeds. */
	WOUNDED(true, GameType.ADVENTURE),
	/** Тяжело ранен: in play, badly hurt: limps more and bleeds faster. */
	BADLY_WOUNDED(true, GameType.ADVENTURE),
	/** Без сознания: in play, waiting for a teammate to help. */
	DOWNED(true, GameType.ADVENTURE),
	/** Выбыл: out of the round, watches the others. */
	OUT(false, GameType.SPECTATOR),
	/** Сбежал: reached the exit, watches the others. */
	ESCAPED(false, GameType.SPECTATOR),
	/** Зритель: joined only to watch. */
	SPECTATOR(false, GameType.SPECTATOR);

	public static final Codec<PlayerRole> CODEC = PolnochCodecs.enumCodec(PlayerRole.class, PlayerRole::id);

	private final boolean inPlay;
	private final GameType gameType;

	PlayerRole(boolean inPlay, GameType gameType) {
		this.inPlay = inPlay;
		this.gameType = gameType;
	}

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	/** Whether the player still takes part: counts for tasks and for the end of the round. */
	public boolean inPlay() {
		return this.inPlay;
	}

	/** In play and on their feet: can use objects, carry, open doors, help others. */
	public boolean able() {
		return this.inPlay && this != DOWNED;
	}

	/** Game mode a player with this role has inside the trial. */
	public GameType gameType() {
		return this.gameType;
	}

	/** Lang key of the role name. */
	public String langKey() {
		return "trial.polnoch.role." + id();
	}

	public static Optional<PlayerRole> byId(String id) {
		return Arrays.stream(values()).filter(role -> role.id().equals(id)).findFirst();
	}

	public static List<String> ids() {
		return Arrays.stream(values()).map(PlayerRole::id).toList();
	}
}
