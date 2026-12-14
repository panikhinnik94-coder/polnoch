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
import dev.polnoch.client.sound.MicInput;
import dev.polnoch.client.sound.SoundHud;
import dev.polnoch.client.sound.SoundSettings;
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
 *     <li><b>«ЗАМЕТНОСТЬ»</b>, the bottom right corner: an eye that opens with visibility and a bar of it in percent,
 *     grey when hard to see, amber in between, red when easy; the light where the player stands; for a moment after each
 *     of their noises, how far it carried; in a hiding spot — where, the breath left and whether it is held; the
 *     microphone's meter when it is on;</li>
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
	private static final int PAD = 5;
	private static final int ROW = 11;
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
			HudLayout.setRightCornerTop(Integer.MAX_VALUE);
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		StealthState state = ClientStealth.state(player);
		HidingKind hiding = ClientStealth.hiding(player);
		boolean microphone = SoundSettings.microphone();
		int rows = 2 + (hiding.hidden() ? 2 : 0) + (microphone ? 1 : 0);
		int width = HudLayout.cornerWidth(graphics.guiWidth());
		int height = PAD * 2 + rows * ROW;
		int x = graphics.guiWidth() - HudLayout.EDGE - width;
		int y = HudLayout.cornerBottom(graphics.guiWidth(), graphics.guiHeight()) - height;
		HudLayout.setRightCornerTop(y - 6);
		int value = Math.clamp(state.visibility(), 0, 100);
		int color = visibilityColor(value);
		Ui.panel(graphics, x, y, width, height, Ui.GLASS, value >= 60 ? Ui.RED : Ui.CORNER);
		Ui.label(graphics, Component.translatable("hud.polnoch.visibility.label"), x + 6, y - 4, Ui.DIM);
		int left = x + PAD;
		int right = x + width - PAD;
		int row = y + PAD + 1;

		// The eye and the bar.
		Ui.icon(graphics, value < 8 ? "eye_closed" : "eye", left, row - 1, color);
		Component percent = Component.literal(value + "%");
		Ui.right(graphics, percent, right, row, color);
		Ui.bar(graphics, left + Ui.ICON + 4, row + 2, right - left - Ui.ICON - 4 - Ui.width(percent) - 4, 4, value / 100.0F, color);
		row += ROW;

		// The light, and the last noise for a second.
		float since = ClientStealth.sinceNoise(partialTick);
		boolean noise = since < 24.0F && state.noiseRadius() > 0;
		String light = state.light() <= 4 ? "dark" : state.light() <= 9 ? "dim" : "lit";
		Component lightText = Component.translatable("hud.polnoch.visibility.light." + light);
		Component radius = Component.translatable("hud.polnoch.visibility.noise", Math.round(state.noiseRadius() / 10.0F));
		int noiseWidth = noise ? Ui.width(radius) + Ui.ICON + 6 : 0;

		// The noise is a moment, the light stays: when both do not fit, the noise has the line for its second.
		if (!noise || Ui.width(lightText) <= right - left - noiseWidth) {
			Ui.text(graphics, Ui.fit(lightText, right - left), left, row, state.light() <= 4 ? Ui.DIM : state.light() <= 9 ? Ui.INK : Ui.AMBER);
		}

		if (noise) {
			int alpha = Math.round(255 * Math.clamp(1.0F - since / 24.0F, 0.15F, 1.0F));
			int waves = Ui.withAlpha(Ui.ORANGE, alpha / 255.0F);
			Ui.right(graphics, radius, right, row, waves);
			Ui.icon(graphics, "noise", right - Ui.width(radius) - Ui.ICON - 2, row - 1, waves);
		}

		row += ROW;

		if (hiding.hidden()) {
			// The icon says «hidden»: the line names where (or that the breath is held).
			Component where = state.holding() ? Component.translatable("hud.polnoch.stealth.holding_breath") : Component.translatable(hiding.langKey());
			int breathColor = state.breathless() ? Ui.RED : state.holding() ? 0xFFBFE3FF : Ui.CYAN;
			Ui.icon(graphics, "hidden", left, row - 1, Ui.CYAN);
			int key = Ui.keyWidth(ClientStealth.breathKey().getTranslatedKeyMessage());
			Ui.key(graphics, ClientStealth.breathKey().getTranslatedKeyMessage(), right - key, row, Ui.DIM);
			Ui.text(graphics, Ui.fit(where, right - left - Ui.ICON - 3 - key - 4), left + Ui.ICON + 3, row, state.holding() ? 0xFFBFE3FF : Ui.INK);
			row += ROW;
			Ui.icon(graphics, "breath", left, row - 1, breathColor);
			Ui.bar(graphics, left + Ui.ICON + 4, row + 2, right - left - Ui.ICON - 4, 4, Math.clamp(state.breath(), 0, 100) / 100.0F, breathColor);
			row += ROW;
		}

		if (microphone) {
			boolean heard = MicInput.heard();
			Ui.icon(graphics, "mic", left, row - 1, heard ? Ui.ORANGE : Ui.DIM);
			SoundHud.meter(graphics, left + Ui.ICON + 4, row + 2, right - left - Ui.ICON - 4, 4, MicInput.level(), SoundSettings.threshold(), heard);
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
	 * behind at the bottom — its dots lit from the middle as the enemy grows sure; red when it sees or hunts them. An arc
	 * that has just appeared blinks for half a second.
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
			boolean sure = watcher.state() != WatchersPayload.AWARE || watcher.awareness() >= 100;
			int color = sure ? Ui.RED : watcher.awareness() >= 50 ? Ui.ORANGE : Ui.AMBER;
			boolean fresh = ClientWatchers.since(watcher.entity()) < 500L;

			if (fresh && !Ui.blink(90)) {
				continue;
			}

			int lit = sure ? EYES_DOTS : Math.max(1, Math.round(EYES_DOTS * watcher.awareness() / 100.0F));

			for (int i = 0; i < EYES_DOTS; i++) {
				// Dots from the middle outwards: 3, 2, 4, 1, 5…
				int fromMiddle = Math.abs(i - EYES_DOTS / 2) * 2 - (i < EYES_DOTS / 2 ? 1 : 0);
				boolean on = fromMiddle < lit;
				float angle = relative + (i - EYES_DOTS / 2) * (EYES_SPAN / (EYES_DOTS - 1));
				pose.pushMatrix();
				pose.translate(cx, cy);
				pose.rotate((float) Math.toRadians(angle));
				int top = Math.round(-EYES_RADIUS);
				graphics.fill(-1, top - 1, 1, top + 2, on ? color : Ui.withAlpha(color, 0.25F));
				pose.popMatrix();
			}

			if (sure || watcher.awareness() >= 50) {
				float radians = (float) Math.toRadians(relative);
				int ix = cx + Math.round(Mth.sin(radians) * (EYES_RADIUS + 9)) - 4;
				int iy = cy - Math.round(Mth.cos(radians) * (EYES_RADIUS + 9)) - 4;
				Ui.icon(graphics, "eye", ix, iy, color);
			}
		}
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
			Ui.centered(graphics, hint, graphics.guiWidth() / 2, graphics.guiHeight() - HudLayout.KIT_HEIGHT - 44, Ui.DIM);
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
