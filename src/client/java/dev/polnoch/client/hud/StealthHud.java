package dev.polnoch.client.hud;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.fx.ScreenEffects;
import dev.polnoch.client.stealth.ClientSilence;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.client.stealth.ClientWatchers;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.net.WatchersPayload;
import dev.polnoch.stealth.HidingKind;
import dev.polnoch.stealth.StealthState;

/**
 * Stealth on the screen (stage 3; the control room's look since stage 11):
 *
 * <ul>
 *     <li><b>visibility</b> (since v0.6.2, Issue #22, at the crosshair in place of the panel «ЗАМЕТНОСТЬ» of the bottom
 *     right corner): five dots under it, lit by how easy the player is to see — grey, amber, red; a noise of theirs is a
 *     ring going out from the crosshair as far as it carried; in a hiding spot the breath left is a bar there instead
 *     (the microphone's meter is on the line over the kit);</li>
 *     <li><b>the scale of silence</b> (stage 17, the archive) under that, while anything has broken it: a thin bar that
 *     fills with every noise of the team and falls in silence; plain steps lift it to the notch at its half and no higher,
 *     full, to the mark at its end, it calls the Librarian and flashes ({@link ClientSilence});</li>
 *     <li><b>«глаза»</b> around the crosshair: an arc on the side of every enemy that is noticing the player, filling as
 *     it becomes sure, red when it sees or hunts them (stage 11, {@link ClientWatchers});</li>
 *     <li><b>the view from a hiding spot</b>: in a locker the world shows only through its louvres, in a crate between
 *     its boards, under a bed below its edge; the view closes like a door when the player gets in;</li>
 *     <li><b>the heartbeat</b>: red edges pulse with each beat when an enemy is near — strongly in a hiding spot, faintly
 *     in the open (stage 6).</li>
 * </ul>
 */
public final class StealthHud {
	public static final Identifier ID = Polnoch.id("stealth_hud");
	public static final Identifier VIEW_ID = Polnoch.id("hiding_view");
	public static final Identifier EYES_ID = Polnoch.id("eyes");

	private static final int DARK = 0xFF050505;
	/** The arcs of «глаза»: their radius around the crosshair, how many dots each has, how wide it is. */
	private static final float EYES_RADIUS = 30.0F;
	private static final int EYES_DOTS = 7;
	private static final float EYES_SPAN = 34.0F;

	private StealthHud() {
	}

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CROSSHAIR, VIEW_ID, StealthHud::view);
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, EYES_ID, HudLayout.shown(StealthHud::eyes));
		HudElementRegistry.addLast(ID, HudLayout.shown(StealthHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || !ClientTrialState.inRound() || ClientBody.state(player).isEmpty() || player.isSpectator() || ResultsHud.results() != null) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		StealthState state = ClientStealth.state(player);
		HidingKind hiding = ClientStealth.hiding(player);
		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() / 2;
		int value = Math.clamp(state.visibility(), 0, 100);

		// The noise just made: a ring going out from the crosshair as far as the noise carried, fading.
		float since = ClientStealth.sinceNoise(partialTick);

		if (since < NOISE_TICKS && state.noiseRadius() > 0) {
			float t = since / NOISE_TICKS;
			float blocks = Math.clamp(state.noiseRadius() / 10.0F, 0.0F, NOISE_BLOCKS);
			float radius = 6.0F + t * (6.0F + 14.0F * blocks / NOISE_BLOCKS);
			circle(graphics, cx, cy, radius, Ui.withAlpha(Ui.ORANGE, 0.85F * (1.0F - t)));
		}

		int y = cy + VISIBILITY_Y;

		if (hiding.hidden()) {
			// In a hiding spot the view says where one is: under the crosshair, the breath left.
			int breathColor = state.breathless() ? Ui.RED : state.holding() ? 0xFFBFE3FF : Ui.CYAN;
			Ui.bar(graphics, cx - BREATH / 2, y, BREATH, 2, Math.clamp(state.breath(), 0, 100) / 100.0F, breathColor);
		} else {
			// The visibility: five dots under the crosshair, lit by how easy the player is to see — grey, amber, red.
			int color = visibilityColor(value);
			int lit = Math.round(value / 20.0F);

			for (int i = 0; i < 5; i++) {
				int x = cx - 7 + i * 3;
				graphics.fill(x, y, x + 2, y + 2, i < lit ? color : Ui.withAlpha(color, 0.22F));
			}
		}

		silence(graphics, cx, cy + SILENCE_Y);
	}

	/** Stage 17: the scale of silence — nothing while all is quiet. */
	private static void silence(GuiGraphicsExtractor graphics, int cx, int y) {
		if (!ClientSilence.state().shown()) {
			return;
		}

		float fill = ClientSilence.shown();
		boolean called = ClientSilence.sinceCall() < SILENCE_FLASH;

		if (fill < 0.01F && !called) {
			return;
		}

		int left = cx - SILENCE / 2;
		int color = called ? Ui.RED : silenceColor(fill);
		graphics.fill(left, y, left + SILENCE, y + 1, Ui.withAlpha(color, 0.25F));

		if (!called || Ui.blink(80)) {
			graphics.fill(left, y, left + Math.round(SILENCE * (called ? 1.0F : fill)), y + 1, color);
		}

		// The notch plain steps lift it to, and the mark she comes at.
		graphics.fill(cx, y + 1, cx + 1, y + 2, Ui.DIM);
		graphics.fill(left + SILENCE, y - 1, left + SILENCE + 1, y + 2, called || fill > 0.75F ? Ui.RED : Ui.DIM);
	}

	/** Pale as long as one only walks, amber over that, red when one more noise is too many. */
	static int silenceColor(float fill) {
		return fill < SILENCE_WALK ? SILENCE_PALE : fill < 0.8F ? Ui.AMBER : Ui.RED;
	}

	/** v0.6.2: how far under the crosshair the dots of visibility (or the breath in a hiding spot) are. */
	static final int VISIBILITY_Y = 9;
	/** v0.6.2: the bar of the breath under the crosshair. */
	private static final int BREATH = 24;
	/** Stage 17: the scale of silence — how far under the crosshair, how long, how long it flashes (ms), its quiet colour. */
	static final int SILENCE_Y = 15;
	private static final int SILENCE = 36;
	private static final long SILENCE_FLASH = 900L;
	/** Up to here plain steps lift it (half of it, and a little for the rounding). */
	private static final float SILENCE_WALK = 0.52F;
	private static final int SILENCE_PALE = 0xFFB9C4B4;
	/** v0.6.2: the ring of a noise goes out for this long, ticks, and is widest for a noise carrying this far, blocks. */
	private static final float NOISE_TICKS = 24.0F;
	private static final float NOISE_BLOCKS = 24.0F;

	/** A dotted circle around a point. */
	private static void circle(GuiGraphicsExtractor graphics, int cx, int cy, float radius, int color) {
		int dots = Math.max(12, Math.round(radius * 1.6F));

		for (int i = 0; i < dots; i++) {
			double angle = 2.0 * Math.PI * i / dots;
			int x = cx + (int) Math.round(Math.sin(angle) * radius);
			int y = cy - (int) Math.round(Math.cos(angle) * radius);
			graphics.fill(x, y, x + 1, y + 1, color);
		}
	}

	/** Grey when hard to see, amber in between, red when easy to see. */
	static int visibilityColor(int percent) {
		if (percent < 25) {
			return Ui.DIM;
		}

		return percent < 60 ? Ui.AMBER : Ui.RED;
	}

	/**
	 * «Глаза»: an arc around the crosshair on the side of each enemy that is noticing the player — ahead at the top,
	 * behind at the bottom — its dots lit from the middle as the enemy grows sure; red when it sees them or hunts them
	 * knowing where they are. Since v0.6.2 (Issue #22: «маркер погони … горит, даже когда ты в укрытии и тебя не видно»)
	 * an enemy that hunts them but has lost them — runs to where they vanished, checks the hiding spots around — is a
	 * hollow orange arc with a magnifier: it looks, it does not see. An arc that has just appeared blinks for half a second.
	 */
	private static void eyes(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || minecraft.level == null || !ClientTrialState.inRound() || player.isSpectator() || ResultsHud.results() != null) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		Vec3 eye = player.getEyePosition(partialTick);
		float yaw = player.getYRot();
		int cx = graphics.guiWidth() / 2;
		int cy = graphics.guiHeight() / 2;
		Matrix3x2fStack pose = graphics.pose();

		for (WatchersPayload.Watcher watcher : ClientWatchers.list()) {
			Entity enemy = minecraft.level.getEntity(watcher.entity());

			if (enemy == null) {
				continue;
			}

			Vec3 at = enemy.getPosition(partialTick);
			// The bearing of the enemy against where the player looks: 0 ahead, 90 to the right.
			float bearing = (float) Math.toDegrees(Math.atan2(-(at.x - eye.x), at.z - eye.z));
			float relative = Mth.wrapDegrees(bearing - yaw);
			Eyes look = eyes(watcher);
			int color = look.color();
			boolean fresh = ClientWatchers.since(watcher.entity()) < 500L;

			if (fresh && !Ui.blink(90)) {
				continue;
			}

			int lit = look.lit();

			for (int i = 0; i < EYES_DOTS; i++) {
				// Dots from the middle outwards: 3, 2, 4, 1, 5…
				int fromMiddle = Math.abs(i - EYES_DOTS / 2) * 2 - (i < EYES_DOTS / 2 ? 1 : 0);
				boolean on = fromMiddle < lit;
				float angle = relative + (i - EYES_DOTS / 2) * (EYES_SPAN / (EYES_DOTS - 1));
				pose.pushMatrix();
				pose.translate(cx, cy);
				pose.rotate((float) Math.toRadians(angle));
				int top = Math.round(-EYES_RADIUS);
				graphics.fill(-1, top - 1, 1, top + 2, on ? color : Ui.withAlpha(color, look.off()));
				pose.popMatrix();
			}

			if (look.icon() != null) {
				float radians = (float) Math.toRadians(relative);
				int ix = cx + Math.round(Mth.sin(radians) * (EYES_RADIUS + 9)) - 4;
				int iy = cy - Math.round(Mth.cos(radians) * (EYES_RADIUS + 9)) - 4;
				Ui.icon(graphics, look.icon(), ix, iy, color);
			}
		}
	}

	/**
	 * How the arc of one enemy looks: its colour, how many of its dots are lit, how bright the others are, and the icon
	 * beside it (none).
	 */
	record Eyes(int color, int lit, float off, String icon) {
	}

	/**
	 * The look of an enemy's arc (v0.6.2): red and full while it hunts the player knowing where they are; red, lit by its
	 * awareness, while it sees them; hollow orange with a magnifier while it hunts them without knowing where they are;
	 * amber, orange from 50 %, lit by its awareness while it only begins to notice them. The eye from 50 % on, or seen.
	 */
	static Eyes eyes(WatchersPayload.Watcher watcher) {
		int awareness = Math.clamp(watcher.awareness(), 0, 100);
		int byAwareness = Math.max(1, Math.round(EYES_DOTS * awareness / 100.0F));

		return switch (watcher.state()) {
			case WatchersPayload.HUNTS -> new Eyes(Ui.RED, EYES_DOTS, 0.25F, "eye");
			case WatchersPayload.SEES -> new Eyes(Ui.RED, awareness >= 100 ? EYES_DOTS : byAwareness, 0.25F, "eye");
			case WatchersPayload.SEARCHES -> new Eyes(Ui.ORANGE, 0, 0.5F, "search");
			default -> awareness >= 100 ? new Eyes(Ui.RED, EYES_DOTS, 0.25F, "eye")
					: new Eyes(awareness >= 50 ? Ui.ORANGE : Ui.AMBER, byAwareness, 0.25F, awareness >= 50 ? "eye" : null);
		};
	}

	// --- The view from a hiding spot ---------------------------------------------------------------------

	private static void view(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (player == null || !ClientTrialState.inRound() || player.isSpectator() || minecraft.getCameraEntity() != player
				|| !minecraft.options.getCameraType().isFirstPerson()) {
			return;
		}

		HidingKind hiding = ClientStealth.hiding(player);
		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		StealthState state = ClientStealth.state(player);

		if (hiding.enclosed()) {
			// Keep the head within the front of the spot every frame, not only every tick.
			ClientStealth.clampLook(player, state, hiding);
		}

		float shut = Math.clamp(ClientStealth.hiddenFor(partialTick) / ClientStealth.SHUT_TICKS, 0.0F, 1.0F);

		// Stage 9: the view from a hiding spot and the beating edges are post effects (polnoch:hiding, polnoch:senses);
		// the HUD draws them only when the post effects do not.
		if (!ScreenEffects.drawing()) {
			switch (hiding) {
				case LOCKER -> locker(graphics, shut);
				case CRATE -> crate(graphics, shut);
				case UNDER_BED -> underBed(graphics, shut);
				default -> {
				}
			}

			if (state.threat() > 0) {
				// In the open the edges only hint at it (stage 6); in a hiding spot they throb.
				pulse(graphics, ClientStealth.sinceBeat(partialTick), state.threat(), hiding.hidden() ? 1.0F : 0.5F);
			}
		}

		if (hiding.enclosed()) {
			Component hint = Component.translatable("hud.polnoch.stealth.inside_hint", ClientStealth.breathKey().getTranslatedKeyMessage());
			Ui.centered(graphics, hint, graphics.guiWidth() / 2, HudLayout.actionTop(graphics.guiHeight()) - Ui.LINE - 2, Ui.DIM);
		}
	}

	/** Louvres: the world shows through four narrow slits across the middle of a dark steel door. */
	private static void locker(GuiGraphicsExtractor graphics, float shut) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		// The door swings shut from the left while the player gets in.
		int door = Math.round(width * shut);
		int dark = withAlpha(DARK, 0.45F + 0.55F * shut);
		int[] slits = slitRows(height);
		int slit = Math.max(3, height / 26);
		int y = 0;

		for (int top : slits) {
			graphics.fill(0, y, door, top, dark);
			// Shadows at the edges of each slit: the louvre blades.
			graphics.fillGradient(0, top, door, top + slit / 2, withAlpha(DARK, 0.55F * shut), 0);
			y = top + slit;
		}

		graphics.fill(0, y, door, height, dark);
		graphics.fill(door, 0, width, height, withAlpha(DARK, 0.6F * (1.0F - shut)));
	}

	/** The tops of the louvre slits, between 36 % and 62 % of the height. */
	static int[] slitRows(int height) {
		int first = height * 36 / 100;
		int step = height * 8 / 100;
		return new int[] {first, first + step, first + step * 2, first + step * 3};
	}

	/** Between boards: three narrow vertical gaps in the front of a crate. */
	private static void crate(GuiGraphicsExtractor graphics, float shut) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int dark = withAlpha(0xFF0B0704, 0.45F + 0.55F * shut);
		int gap = Math.max(4, width / 40);
		int[] gaps = {width * 30 / 100, width * 50 / 100, width * 70 / 100};
		// The lid comes down from the top while the player gets in.
		int lid = Math.round(height * shut);
		int x = 0;

		for (int left : gaps) {
			graphics.fill(x, 0, left, lid, dark);
			x = left + gap;
		}

		graphics.fill(x, 0, width, lid, dark);
		graphics.fill(0, lid, width, height, withAlpha(0xFF0B0704, 0.6F * (1.0F - shut)));
	}

	/** Under a bed: its underside fills the top of the view; the floor shows below its edge. */
	private static void underBed(GuiGraphicsExtractor graphics, float shut) {
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int edge = Math.round(height * (0.25F + 0.37F * shut));
		graphics.fill(0, 0, width, Math.max(0, edge - height / 12), withAlpha(DARK, 0.92F));
		graphics.fillGradient(0, Math.max(0, edge - height / 12), width, edge, withAlpha(DARK, 0.92F), 0);
	}

	/** Red edges beating with the heart. */
	private static void pulse(GuiGraphicsExtractor graphics, float sinceBeat, int threat, float strength) {
		float beat = Mth.clamp(1.0F - sinceBeat / 8.0F, 0.0F, 1.0F);
		int alpha = Math.clamp(Math.round((0x30 + 0x20 * threat) * beat * strength), 0, 255);

		if (alpha <= 0) {
			return;
		}

		int red = alpha << 24 | 0x8A0A0A;
		int clear = 0x008A0A0A;
		int band = graphics.guiWidth() / 8;
		graphics.fillGradient(0, 0, graphics.guiWidth(), graphics.guiHeight() / 6, red, clear);
		graphics.fillGradient(0, graphics.guiHeight() - graphics.guiHeight() / 6, graphics.guiWidth(), graphics.guiHeight(), clear, red);

		if (band > 0) {
			graphics.fill(0, 0, 2, graphics.guiHeight(), red);
			graphics.fill(graphics.guiWidth() - 2, 0, graphics.guiWidth(), graphics.guiHeight(), red);
		}
	}

	private static int withAlpha(int color, float alpha) {
		return Math.clamp(Math.round(alpha * 255), 0, 255) << 24 | (color & 0xFFFFFF);
	}
}
