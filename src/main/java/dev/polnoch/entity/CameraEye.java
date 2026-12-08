package dev.polnoch.entity;

import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * The eye of a surveillance camera (stage 7): an entity with no body, at the lens of a camera of the map, turned where the
 * camera looks as it sweeps. A player who dropped out of a round watches the cameras through it ({@code
 * trial.RoundCameras}: the game's own spectator camera, {@code ServerPlayer.setCamera}). The round puts its eyes up and
 * removes them; nothing hurts or moves them, and they are never saved.
 */
public final class CameraEye extends Entity {
	public CameraEye(EntityType<? extends CameraEye> type, Level level) {
		super(type, level);
		this.noPhysics = true;
		setNoGravity(true);
		setInvisible(true);
		setSilent(true);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder builder) {
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		return false;
	}

	@Override
	public boolean isPickable() {
		return false;
	}

	@Override
	protected void readAdditionalSaveData(ValueInput input) {
	}

	@Override
	protected void addAdditionalSaveData(ValueOutput output) {
	}
}
