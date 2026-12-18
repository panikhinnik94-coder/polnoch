package dev.polnoch.enemy;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.stealth.Concealment;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.LightField;
import dev.polnoch.stealth.Senses;

/**
 * The lamp an enemy pushes before it (stage 15, «передвижная операционная лампа» of Доктор Шелест):
 *
 * <ul>
 * <li>a cone source of the round's field of light ({@link LightField}), from the lamp head where the enemy looks, tilted
 *     a little down: the players in it are lit, so seen from afar;</li>
 * <li>a crate or a bed it shines under hides nobody ({@link #reveals}); a locker does — its steel door keeps the
 *     beam out (v0.6.1, Issue #20: before, «в луче шкаф не спасает»);</li>
 * <li>the light of the blocks round the lamp head ({@code minecraft:light}, moved as it goes): what the players see
 *     coming down a dark corridor.</li>
 * </ul>
 */
final class EnemyLamp {
	/** The beam points this many degrees below where the head looks: onto the floor and the furniture ahead. */
	static final float TILT = 15.0F;
	/** The lamp head is this far in front of the eyes. */
	static final double AHEAD = 0.6;

	private final Enemies enemies;
	private final EnemyDefinition.Lamp lamp;
	private int source = -1;
	private Vec3 pos = Vec3.ZERO;
	private Vec3 direction = new Vec3(0, 0, 1);
	private BlockPos glow;

	EnemyLamp(Enemies enemies, EnemyDefinition.Lamp lamp) {
		this.enemies = enemies;
		this.lamp = lamp;
	}

	Vec3 pos() {
		return this.pos;
	}

	Vec3 direction() {
		return this.direction;
	}

	/** Every tick: the lamp follows the head. */
	void update(EnemyEntity mob) {
		this.direction = Vec3.directionFromRotation(mob.getXRot() + TILT, mob.getYHeadRot());
		Vec3 eye = mob.getEyePosition();
		this.pos = eye.add(this.direction.x * AHEAD, -0.2, this.direction.z * AHEAD);
		LightField field = this.enemies.host().light();

		if (this.source < 0 || !field.move(this.source, this.pos, this.direction)) {
			this.source = field.addCone(this.pos, this.direction, this.lamp.halfAngle(), this.lamp.range(), this.lamp.level()).id();
		}

		if (this.lamp.blockLight() > 0) {
			glow(mob);
		}
	}

	/** The block light moves with the lamp head: into the block of the head when the one ahead is taken. */
	private void glow(EnemyEntity mob) {
		ServerLevel level = this.enemies.host().level();
		BlockPos at = BlockPos.containing(this.pos);

		if (!level.getBlockState(at).isAir() && !level.getBlockState(at).is(Blocks.LIGHT)) {
			at = BlockPos.containing(mob.getEyePosition());
		}

		if (at.equals(this.glow)) {
			return;
		}

		clearGlow(level);

		if (level.getBlockState(at).isAir()) {
			level.setBlock(at, Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, this.lamp.blockLight()), Block.UPDATE_CLIENTS);
			this.glow = at.immutable();
		}
	}

	private void clearGlow(ServerLevel level) {
		if (this.glow != null && level.getBlockState(this.glow).is(Blocks.LIGHT)) {
			level.setBlock(this.glow, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
		}

		this.glow = null;
	}

	/**
	 * Whether the beam shines into the hiding spot of a hidden player: between the boards of a crate (its front) or under
	 * a bed (the player), within its reach and its cone, nothing solid between. Never into a locker
	 * ({@link HidingKind#lampSeesIn}).
	 */
	boolean reveals(Senses senses, ServerPlayer player, Concealment concealment) {
		if (!concealment.hiding().lampSeesIn()) {
			return false;
		}

		BlockPos spot = concealment.spot();
		Direction front = concealment.front();
		Vec3 target;

		if (concealment.hiding().enclosed() && spot != null && front != null) {
			target = new Vec3(spot.getX() + 0.5 + front.getStepX() * 0.55, spot.getY() + 0.5, spot.getZ() + 0.5 + front.getStepZ() * 0.55);
		} else {
			target = player.getBoundingBox().getCenter();
		}

		Vec3 to = target.subtract(this.pos);
		double distance = to.length();

		if (distance > this.lamp.range() || distance > 1.0e-6 && to.scale(1.0 / distance).dot(this.direction) < Math.cos(Math.toRadians(this.lamp.halfAngle()))) {
			return false;
		}

		return senses.lineOfSight(this.pos, player, concealment);
	}

	/** The enemy is gone: its light goes with it. */
	void remove() {
		if (this.source >= 0) {
			this.enemies.host().light().remove(this.source);
			this.source = -1;
		}

		clearGlow(this.enemies.host().level());
	}
}
