package dev.polnoch.client.results;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.net.ReplayPayload;
import dev.polnoch.player.PlayerRole;

/**
 * The 2D replay of a round (stage 11): the plan of the floor from above — walls, floor, doors, from the map's own blocks
 * — with everybody's paths over it. The players leave a trace of where they went, the enemies a short tail; whoever is
 * hidden is an empty square, whoever is down blinks red; what happened shows as an icon where it happened for a few
 * seconds and stays as a dot. Under the plan, a timeline with the marks of the round on it, the best moment as a star
 * and the playhead: click or drag it to rewind, the keys play, pause, speed it up, change the floor.
 *
 * <p>The plan is a texture of its own (a pixel a block, cropped to where the round was played), made the first time it
 * is drawn and given back when the screen closes ({@link #release()}).
 */
public final class ReplayView {
	public static final float[] SPEEDS = {1.0F, 2.0F, 4.0F, 8.0F};
	/** Frames an event shows as an icon before it becomes a dot. */
	private static final int RECENT = 4;
	/** Frames of an enemy's tail. */
	private static final int TAIL = 8;
	private static final int MARGIN = 3;
	private static final int[] MATE_COLORS = {Ui.CYAN, Ui.GREEN, Ui.VIOLET, Ui.BLUE, 0xFFE6E6E6, 0xFFE8A0C8};
	private static int serial;

	private final ReplayPayload replay;
	private final int id = serial++;
	private final List<Identifier> plans = new ArrayList<>();
	private boolean uploaded;
	/** The part of the map the round was played in: its corner and size, in blocks. */
	private int cropX;
	private int cropZ;
	private int cropWidth;
	private int cropHeight;

	private float frame;
	private boolean playing = true;
	private int speed = 2;
	/** The floor shown, or −1 to follow the viewer (or the first player). */
	private int floor = -1;
	private long lastMillis = -1L;

	public ReplayView(ReplayPayload replay) {
		this.replay = replay;
		crop();
	}

	public ReplayPayload replay() {
		return this.replay;
	}

	// --- Playing ---------------------------------------------------------------------------------------------------------------

	/** Moves the playhead by the time since the last call, if playing. */
	public void advance() {
		long now = System.currentTimeMillis();

		if (this.lastMillis >= 0L && this.playing && this.replay.frames() > 1) {
			float seconds = Math.min(0.25F, (now - this.lastMillis) / 1000.0F);
			float frameSeconds = Math.max(1, this.replay.step()) / 20.0F;
			this.frame += seconds * SPEEDS[this.speed] / frameSeconds;

			if (this.frame >= last()) {
				this.frame = last();
				this.playing = false;
			}
		}

		this.lastMillis = now;
	}

	private int last() {
		return Math.max(0, this.replay.frames() - 1);
	}

	public float frame() {
		return this.frame;
	}

	public void seek(float frame) {
		this.frame = Math.clamp(frame, 0.0F, last());
	}

	public boolean playing() {
		return this.playing;
	}

	public void toggle() {
		if (!this.playing && this.frame >= last()) {
			this.frame = 0.0F;
		}

		this.playing = !this.playing;
	}

	public void pause() {
		this.playing = false;
	}

	public void play() {
		this.playing = true;
	}

	public int speed() {
		return this.speed;
	}

	public void setSpeed(int speed) {
		this.speed = Math.floorMod(speed, SPEEDS.length);
	}

	public void nextSpeed() {
		setSpeed(this.speed + 1);
	}

	/** The floor shown: −1 follows the viewer. */
	public int floorChoice() {
		return this.floor;
	}

	public void nextFloor() {
		int floors = this.replay.levels().size();
		this.floor = this.floor + 1 >= floors ? -1 : this.floor + 1;
	}

	/** Seconds of the round at a frame. */
	public float seconds(float frame) {
		return frame * Math.max(1, this.replay.step()) / 20.0F;
	}

	/** The floor shown now. */
	public int floor() {
		if (this.floor >= 0 && this.floor < this.replay.levels().size()) {
			return this.floor;
		}

		int track = this.replay.self() >= 0 ? this.replay.self() : firstPlayer();

		if (track < 0) {
			return 0;
		}

		int[] frames = this.replay.tracks().get(track).frames();

		for (int f = Math.min(Math.round(this.frame), frames.length - 1); f >= 0; f--) {
			if (ReplayPayload.present(frames[f])) {
				return Math.min(ReplayPayload.level(frames[f]), Math.max(0, this.replay.levels().size() - 1));
			}
		}

		return 0;
	}

	private int firstPlayer() {
		for (int i = 0; i < this.replay.tracks().size(); i++) {
			if (this.replay.tracks().get(i).kind() == ReplayPayload.PLAYER) {
				return i;
			}
		}

		return -1;
	}

	// --- The plan -----------------------------------------------------------------------------------------------------------

	/** The part of the map that matters: everything that is not void on any floor, and everywhere somebody stood. */
	private void crop() {
		int minX = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;
		int sizeX = this.replay.sizeX();

		for (ReplayPayload.Level level : this.replay.levels()) {
			for (int z = 0; z < this.replay.sizeZ(); z++) {
				for (int x = 0; x < sizeX; x++) {
					if (level.cell(x, z, sizeX) != ReplayPayload.VOID) {
						minX = Math.min(minX, x);
						maxX = Math.max(maxX, x);
						minZ = Math.min(minZ, z);
						maxZ = Math.max(maxZ, z);
					}
				}
			}
		}

		for (ReplayPayload.Track track : this.replay.tracks()) {
			for (int frame : track.frames()) {
				if (ReplayPayload.present(frame)) {
					minX = Math.min(minX, (int) ReplayPayload.x(frame));
					maxX = Math.max(maxX, (int) ReplayPayload.x(frame));
					minZ = Math.min(minZ, (int) ReplayPayload.z(frame));
					maxZ = Math.max(maxZ, (int) ReplayPayload.z(frame));
				}
			}
		}

		if (minX > maxX) {
			minX = 0;
			minZ = 0;
			maxX = Math.max(0, this.replay.sizeX() - 1);
			maxZ = Math.max(0, this.replay.sizeZ() - 1);
		}

		this.cropX = Math.max(0, minX - MARGIN);
		this.cropZ = Math.max(0, minZ - MARGIN);
		this.cropWidth = Math.max(1, Math.min(Math.max(this.replay.sizeX(), maxX + 1), maxX + MARGIN + 1) - this.cropX);
		this.cropHeight = Math.max(1, Math.min(Math.max(this.replay.sizeZ(), maxZ + 1), maxZ + MARGIN + 1) - this.cropZ);
	}

	/** Makes a texture of every floor's plan, the first time. */
	private void upload() {
		if (this.uploaded) {
			return;
		}

		this.uploaded = true;
		int width = Math.max(1, this.cropWidth);
		int height = Math.max(1, this.cropHeight);

		for (int i = 0; i < this.replay.levels().size(); i++) {
			ReplayPayload.Level level = this.replay.levels().get(i);
			Identifier id = Polnoch.id("replay/plan_" + this.id + "_" + i);
			int floor = i;
			DynamicTexture texture = new DynamicTexture(() -> "polnoch replay plan " + floor, width, height, true);
			NativeImage pixels = texture.getPixels();

			if (pixels != null) {
				for (int z = 0; z < height; z++) {
					for (int x = 0; x < width; x++) {
						int mapX = this.cropX + x;
						int mapZ = this.cropZ + z;
						boolean inside = mapX < this.replay.sizeX() && mapZ < this.replay.sizeZ();
						int cell = inside ? level.cell(mapX, mapZ, this.replay.sizeX()) : ReplayPayload.VOID;
						pixels.setPixel(x, z, switch (cell) {
							case ReplayPayload.FLOOR -> 0xFF15221B;
							case ReplayPayload.WALL -> 0xFF5F8C6B;
							case ReplayPayload.DOOR -> 0xFFC79A3C;
							default -> 0x00000000;
						});
					}
				}

				texture.upload();
			}

			Minecraft.getInstance().getTextureManager().register(id, texture);
			this.plans.add(id);
		}
	}

	/** Gives the textures back. */
	public void release() {
		for (Identifier id : this.plans) {
			Minecraft.getInstance().getTextureManager().release(id);
		}

		this.plans.clear();
		this.uploaded = false;
	}

	// --- Drawing --------------------------------------------------------------------------------------------------------------

	/** Where the plan lands in a box: its corner and the size of a block. */
	private record Fit(float x, float y, float scale, int width, int height) {
		float screenX(float mapX, int cropX) {
			return this.x + (mapX - cropX) * this.scale;
		}

		float screenY(float mapZ, int cropZ) {
			return this.y + (mapZ - cropZ) * this.scale;
		}
	}

	private Fit fit(int x, int y, int width, int height) {
		float scale = Math.min(width / (float) this.cropWidth, height / (float) this.cropHeight);
		int drawWidth = Math.max(1, Math.round(this.cropWidth * scale));
		int drawHeight = Math.max(1, Math.round(this.cropHeight * scale));
		return new Fit(x + (width - drawWidth) / 2.0F, y + (height - drawHeight) / 2.0F, scale, drawWidth, drawHeight);
	}

	/** The plan and everybody on it, fitted into a box. */
	public void extract(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		upload();
		Fit fit = fit(x, y, width, height);
		int floor = floor();
		graphics.enableScissor(x, y, x + width, y + height);

		if (floor < this.plans.size()) {
			graphics.blit(RenderPipelines.GUI_TEXTURED, this.plans.get(floor), Math.round(fit.x()), Math.round(fit.y()), 0.0F, 0.0F, fit.width(), fit.height(),
					this.cropWidth, this.cropHeight, this.cropWidth, this.cropHeight);
		}

		int now = Math.round(this.frame);
		marks(graphics, fit, floor, now);

		// The enemies first, the players over them, the viewer on top.
		for (int i = 0; i < this.replay.tracks().size(); i++) {
			if (this.replay.tracks().get(i).kind() == ReplayPayload.ENEMY) {
				enemy(graphics, fit, floor, this.replay.tracks().get(i));
			}
		}

		int mate = 0;

		for (int i = 0; i < this.replay.tracks().size(); i++) {
			ReplayPayload.Track track = this.replay.tracks().get(i);

			if (track.kind() == ReplayPayload.PLAYER && i != this.replay.self()) {
				player(graphics, fit, floor, track, MATE_COLORS[mate++ % MATE_COLORS.length], false);
			}
		}

		if (this.replay.self() >= 0 && this.replay.self() < this.replay.tracks().size()) {
			player(graphics, fit, floor, this.replay.tracks().get(this.replay.self()), Ui.AMBER, true);
		}

		graphics.disableScissor();
	}

	/** The colour of a player on the plan (the legend and the table use it too). */
	public int colorOf(int track) {
		if (track == this.replay.self()) {
			return Ui.AMBER;
		}

		int mate = 0;

		for (int i = 0; i < track && i < this.replay.tracks().size(); i++) {
			if (this.replay.tracks().get(i).kind() == ReplayPayload.PLAYER && i != this.replay.self()) {
				mate++;
			}
		}

		return MATE_COLORS[mate % MATE_COLORS.length];
	}

	/** Where a track is at a fractional frame (between two frames on one floor it moves smoothly), or null. */
	private float[] position(ReplayPayload.Track track, float at) {
		int[] frames = track.frames();
		int before = (int) Math.floor(at);

		if (before < 0 || before >= frames.length || !ReplayPayload.present(frames[before])) {
			return null;
		}

		float x = ReplayPayload.x(frames[before]);
		float z = ReplayPayload.z(frames[before]);
		int after = before + 1;

		if (after < frames.length && ReplayPayload.present(frames[after]) && ReplayPayload.level(frames[after]) == ReplayPayload.level(frames[before])) {
			float share = at - before;
			x += (ReplayPayload.x(frames[after]) - x) * share;
			z += (ReplayPayload.z(frames[after]) - z) * share;
		}

		return new float[] {x, z, ReplayPayload.level(frames[before]), ReplayPayload.state(frames[before])};
	}

	private void player(GuiGraphicsExtractor graphics, Fit fit, int floor, ReplayPayload.Track track, int color, boolean self) {
		int[] frames = track.frames();
		int now = Math.min(Math.round(this.frame), frames.length - 1);

		// The trace: every frame so far, the steps between them filled in.
		for (int f = 1; f <= now; f++) {
			int a = frames[f - 1];
			int b = frames[f];

			if (!ReplayPayload.present(a) || !ReplayPayload.present(b) || ReplayPayload.level(b) != floor || ReplayPayload.level(a) != floor) {
				continue;
			}

			dots(graphics, fit, ReplayPayload.x(a), ReplayPayload.z(a), ReplayPayload.x(b), ReplayPayload.z(b), Ui.withAlpha(color, self ? 0.5F : 0.35F));
		}

		float[] at = position(track, this.frame);

		if (at == null) {
			return;
		}

		int sx = Math.round(fit.screenX(at[0], this.cropX));
		int sy = Math.round(fit.screenY(at[1], this.cropZ));
		boolean here = (int) at[2] == floor;
		int state = (int) at[3];
		PlayerRole role = PlayerRole.values()[Math.floorMod(state & 15, PlayerRole.values().length)];
		boolean hidden = state >= 16;
		int body = role == PlayerRole.DOWNED ? (Ui.blink(500) ? Ui.RED : Ui.RED_DIM) : color;

		if (!here) {
			body = Ui.withAlpha(body, 0.3F);
		}

		int size = self ? 5 : 4;
		int left = sx - size / 2;
		int top = sy - size / 2;

		if (hidden) {
			graphics.outline(left, top, size, size, body);
		} else {
			graphics.fill(left - 1, top - 1, left + size + 1, top + size + 1, 0xC0000000);
			graphics.fill(left, top, left + size, top + size, body);
		}

		if (here) {
			Ui.text(graphics, Ui.fit(Component.literal(track.name()), 60), sx + size, sy - 9, Ui.withAlpha(color, 0.9F));
		}
	}

	private void enemy(GuiGraphicsExtractor graphics, Fit fit, int floor, ReplayPayload.Track track) {
		int[] frames = track.frames();
		int now = Math.min(Math.round(this.frame), frames.length - 1);

		for (int f = Math.max(1, now - TAIL); f <= now; f++) {
			int a = frames[f - 1];
			int b = frames[f];

			if (!ReplayPayload.present(a) || !ReplayPayload.present(b) || ReplayPayload.level(b) != floor || ReplayPayload.level(a) != floor) {
				continue;
			}

			float fade = 1.0F - (now - f) / (float) (TAIL + 1);
			dots(graphics, fit, ReplayPayload.x(a), ReplayPayload.z(a), ReplayPayload.x(b), ReplayPayload.z(b), Ui.withAlpha(Ui.RED, 0.45F * fade));
		}

		float[] at = position(track, this.frame);

		if (at == null) {
			return;
		}

		int sx = Math.round(fit.screenX(at[0], this.cropX));
		int sy = Math.round(fit.screenY(at[1], this.cropZ));
		boolean hunting = EnemyState.byOrdinal((int) at[3]).hunting();
		int color = hunting ? Ui.RED : Ui.mix(Ui.RED, Ui.DIM, 0.45F);

		if ((int) at[2] != floor) {
			color = Ui.withAlpha(color, 0.25F);
		}

		// A small diamond.
		graphics.fill(sx - 1, sy - 2, sx + 2, sy + 3, 0xC0000000);
		graphics.fill(sx - 2, sy - 1, sx + 3, sy + 2, 0xC0000000);
		graphics.fill(sx, sy - 1, sx + 1, sy + 2, color);
		graphics.fill(sx - 1, sy, sx + 2, sy + 1, color);

		if (hunting && (int) at[2] == floor && Ui.blink(400)) {
			graphics.outline(sx - 3, sy - 3, 7, 7, Ui.withAlpha(Ui.RED, 0.7F));
		}
	}

	/** Dots along a step, a pixel or so apart. */
	private void dots(GuiGraphicsExtractor graphics, Fit fit, float x1, float z1, float x2, float z2, int color) {
		float ax = fit.screenX(x1, this.cropX);
		float ay = fit.screenY(z1, this.cropZ);
		float bx = fit.screenX(x2, this.cropX);
		float by = fit.screenY(z2, this.cropZ);
		float length = Math.max(Math.abs(bx - ax), Math.abs(by - ay));
		int steps = Math.min(64, Math.max(1, (int) (length / 1.5F)));

		for (int s = 0; s < steps; s++) {
			float share = s / (float) steps;
			int px = Math.round(ax + (bx - ax) * share);
			int py = Math.round(ay + (by - ay) * share);
			graphics.fill(px, py, px + 1, py + 1, color);
		}
	}

	private void marks(GuiGraphicsExtractor graphics, Fit fit, int floor, int now) {
		for (ReplayPayload.Mark mark : this.replay.marks()) {
			if (mark.frame() > now || mark.level() != floor) {
				continue;
			}

			int sx = Math.round(fit.screenX(mark.x() / 2.0F, this.cropX));
			int sy = Math.round(fit.screenY(mark.z() / 2.0F, this.cropZ));
			int color = markColor(mark.kind());

			if (now - mark.frame() <= RECENT) {
				float pulse = 1.0F - (now - mark.frame()) / (float) (RECENT + 1);
				graphics.fill(sx - 5, sy - 5, sx + 6, sy + 6, Ui.withAlpha(0xFF000000, 0.6F));
				graphics.outline(sx - 6, sy - 6, 13, 13, Ui.withAlpha(color, pulse));
				Ui.icon(graphics, markIcon(mark.kind()), sx - 4, sy - 4, color);
			} else {
				graphics.fill(sx - 1, sy - 1, sx + 1, sy + 1, Ui.withAlpha(color, 0.75F));
			}
		}
	}

	public static int markColor(int kind) {
		return switch (kind) {
			case ReplayPayload.SPOTTED, ReplayPayload.GRABBED, ReplayPayload.DOWNED -> Ui.RED;
			case ReplayPayload.HIT, ReplayPayload.TRAP -> Ui.ORANGE;
			case ReplayPayload.BROKE_FREE, ReplayPayload.REVIVED, ReplayPayload.TASK -> Ui.GREEN;
			case ReplayPayload.STAGE, ReplayPayload.POWER -> Ui.AMBER;
			case ReplayPayload.MODULE -> Ui.CYAN;
			case ReplayPayload.ESCAPED -> Ui.BLUE;
			default -> Ui.DIM;
		};
	}

	public static String markIcon(int kind) {
		return switch (kind) {
			case ReplayPayload.SPOTTED -> "eye";
			case ReplayPayload.GRABBED, ReplayPayload.BROKE_FREE -> "hand";
			case ReplayPayload.HIT -> "warning";
			case ReplayPayload.DOWNED -> "cross";
			case ReplayPayload.REVIVED -> "vigor";
			case ReplayPayload.TASK -> "task_done";
			case ReplayPayload.STAGE -> "flag";
			case ReplayPayload.TRAP -> "snare";
			case ReplayPayload.MODULE -> "module";
			case ReplayPayload.POWER -> "spark";
			case ReplayPayload.ESCAPED -> "escaped";
			default -> "out";
		};
	}

	/** The timeline: the marks of the round as ticks, the best moment as a star, the playhead. */
	public void timeline(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		graphics.fill(x, y, x + width, y + height, 0xD0060A08);
		graphics.outline(x, y, width, height, Ui.mix(Ui.BEZEL, Ui.CORNER, 0.4F));
		int frames = Math.max(1, last());
		int played = Math.round((width - 2) * this.frame / frames);
		graphics.fill(x + 1, y + 1, x + 1 + played, y + height - 1, Ui.withAlpha(Ui.GREEN, 0.18F));

		for (ReplayPayload.Mark mark : this.replay.marks()) {
			int at = x + 1 + Math.round((width - 3) * mark.frame() / (float) frames);
			graphics.fill(at, y + 2, at + 1, y + height - 2, Ui.withAlpha(markColor(mark.kind()), 0.8F));
		}

		this.replay.moment().ifPresent(moment -> {
			int at = x + 1 + Math.round((width - 3) * moment.frame() / (float) frames);
			Ui.text(graphics, "★", at - 2, y - 9, Ui.GOLD);
		});

		int head = x + 1 + played;
		graphics.fill(head - 1, y - 2, head + 1, y + height + 2, Ui.AMBER);
	}

	/** Moves the playhead to where the timeline was clicked. */
	public void seekAt(double mouseX, int x, int width) {
		float share = (float) Math.clamp((mouseX - x - 1) / Math.max(1.0, width - 2.0), 0.0, 1.0);
		seek(share * last());
	}

	/** «1:23 / 4:56» */
	public String clock() {
		return time(seconds(this.frame)) + " / " + time(seconds(last()));
	}

	public static String time(float seconds) {
		int whole = Math.max(0, (int) seconds);
		return whole / 60 + ":" + String.format("%02d", whole % 60);
	}
}
