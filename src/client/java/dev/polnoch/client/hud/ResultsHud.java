package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.net.ResultsPayload;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.player.PlayerRole;
import dev.polnoch.trial.RoundState;

/**
 * The results screen of a round (stage 6, temporary; the «аппаратная» one comes at stage 11): the rating of the broadcast
 * stamped in large, how the round went, what every player did. It is drawn over the game while the round is in its
 * results state — the players still stand in the pavilion — and goes away when they are sent home.
 *
 * <p>The lines come one after another and the rating lands with a thud: the wait for the letter is the point.
 */
public final class ResultsHud {
	public static final Identifier ID = Polnoch.id("results_hud");

	private static final int DIM = 0xB0000000;
	private static final int PANEL = 0xE60C0C0E;
	private static final int ACCENT = 0xFFB3261E;
	private static final int TITLE = 0xFFFF5A4E;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int FAINT = 0xFF6A6A6A;
	private static final int GOOD = 0xFF7FD67F;
	private static final int BAD = 0xFFE0533D;
	/** Milliseconds between two lines appearing. */
	private static final long STEP = 220L;
	/** When the rating lands, after the lines above it. */
	private static final long STAMP_AT = STEP * 3;
	private static final float SEED_SCALE = 0.75F;
	private static final float RATING_SCALE = 6.0F;

	private static volatile ResultsPayload results;
	private static volatile long shownAt;
	private static boolean stamped;

	private ResultsHud() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(ResultsPayload.TYPE, (payload, context) -> show(payload));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, client) -> results = null);
		HudElementRegistry.addLast(ID, ResultsHud::extract);
	}

	private static void show(ResultsPayload payload) {
		results = payload;
		shownAt = System.currentTimeMillis();
		stamped = false;
	}

	/** The results the screen shows now, or null (the client test looks at it). */
	public static ResultsPayload results() {
		return visible() ? results : null;
	}

	private static boolean visible() {
		TrialHudPayload hud = ClientTrialState.hud();
		return results != null && hud.active() && hud.state() == RoundState.RESULTS.ordinal();
	}

	/** The colour of a rating letter. */
	public static int ratingColor(String rating) {
		return switch (rating) {
			case "S" -> 0xFFFFD75E;
			case "A" -> 0xFF7FD67F;
			case "B" -> 0xFF7FB8E6;
			case "C" -> 0xFFE8A547;
			default -> 0xFFE0533D;
		};
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		TrialHudPayload hud = ClientTrialState.hud();

		if (results != null && (!hud.active() || hud.state() < RoundState.FINALE.ordinal())) {
			// Home again, or already in the next round.
			results = null;
		}

		if (!visible()) {
			return;
		}

		ResultsPayload r = results;
		Minecraft minecraft = Minecraft.getInstance();
		Font font = minecraft.font;
		long age = System.currentTimeMillis() - shownAt;
		int screenWidth = graphics.guiWidth();
		int screenHeight = graphics.guiHeight();
		int line = font.lineHeight + 2;
		int players = Math.min(r.players().size(), 8);
		int width = Math.min(340, screenWidth - 16);
		int height = 110 + players * line + 6 + font.lineHeight + 8;
		int left = (screenWidth - width) / 2;
		int top = Math.max(4, (screenHeight - height) / 2);
		int right = left + width;

		// Over everything the HUD has drawn so far, the hotbar and the chat too.
		graphics.nextStratum();
		graphics.fill(0, 0, screenWidth, screenHeight, withAlpha(DIM, Math.min(1.0F, age / 300.0F)));
		graphics.fill(left, top, right, top + height, PANEL);
		graphics.fill(left, top, right, top + 2, ACCENT);
		graphics.centeredText(font, Component.translatable("hud.polnoch.results.title"), screenWidth / 2, top + 7, TITLE);
		graphics.centeredText(font, Component.translatable(r.trial()), screenWidth / 2, top + 7 + line, MUTED);

		// The rating: a letter six times the size of the text, stamped in.
		int ratingLeft = left + 16;
		int ratingTop = top + 34;
		int ratingBox = 58;
		graphics.fill(ratingLeft, ratingTop, ratingLeft + ratingBox, ratingTop + ratingBox, 0x30000000 | (ratingColor(r.rating()) & 0xFFFFFF));

		if (age >= STAMP_AT) {
			if (!stamped) {
				stamped = true;
				minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.ANVIL_LAND, r.success() ? 0.8F : 0.55F, 0.5F));
			}

			// It comes down from twice its size in a tenth of a second.
			float landing = Math.clamp((age - STAMP_AT) / 120.0F, 0.0F, 1.0F);
			float scale = RATING_SCALE * (2.0F - landing);
			float letterWidth = font.width(r.rating()) * scale;
			float letterHeight = (font.lineHeight - 2) * scale;
			graphics.pose().pushMatrix();
			graphics.pose().translate(ratingLeft + (ratingBox - letterWidth) / 2.0F + scale / 2.0F, ratingTop + (ratingBox - letterHeight) / 2.0F);
			graphics.pose().scale(scale, scale);
			graphics.text(font, r.rating(), 0, 0, ratingColor(r.rating()), true);
			graphics.pose().popMatrix();
		}

		graphics.centeredText(font, Component.translatable("hud.polnoch.results.rating"), ratingLeft + ratingBox / 2, ratingTop + ratingBox + 3, MUTED);

		// How the round went, a line at a time.
		int textLeft = ratingLeft + ratingBox + 14;
		int y = ratingTop + 1;
		Component[] lines = {
				Component.translatable(r.outcome()),
				Component.translatable("hud.polnoch.results.time", r.time()),
				Component.translatable("hud.polnoch.results.progress", r.stagesDone(), r.stagesTotal(), r.tasksDone(), r.tasksTotal()),
				Component.translatable("hud.polnoch.results.team", r.detections(), r.revives()),
				r.trapsHung() > 0 ? Component.translatable("hud.polnoch.results.traps", r.trapsTriggered(), r.trapsDisarmed(), r.trapsHung())
						: Component.translatable("hud.polnoch.results.cooperative", r.cooperative()),
				// Stage 7: the difficulty, and «ЭФИР» where the threat director ran the show.
				r.onAir() >= 0
						? Component.translatable("hud.polnoch.results.on_air", Component.translatable(r.difficulty()), r.onAir(),
								String.format(java.util.Locale.ROOT, "%.1f", r.multiplier()))
						: Component.translatable("hud.polnoch.results.difficulty", Component.translatable(r.difficulty()))
		};

		for (int i = 0; i < lines.length; i++) {
			if (age >= STEP * i) {
				graphics.text(font, lines[i], textLeft, y, i == 0 ? (r.success() ? GOOD : BAD) : TEXT, true);
			}

			y += line + (i == 0 ? 2 : 0);
		}

		// Who did what.
		y = ratingTop + ratingBox + 3 + line + 4;
		graphics.fill(left + 12, y - 3, right - 12, y - 2, 0x40FFFFFF);

		for (int i = 0; i < players; i++) {
			ResultsPayload.Player player = r.players().get(i);

			if (age >= STAMP_AT + STEP * (i + 1)) {
				PlayerRole role = PlayerRole.values()[Math.floorMod(player.role(), PlayerRole.values().length)];
				graphics.text(font, Component.literal((player.self() ? "▸ " : "  ") + player.name()), left + 16, y, player.self() ? TEXT : MUTED, true);
				Component state = Component.translatable(role.langKey());
				graphics.text(font, state, left + width / 2 - 10, y, TrialHud.roleColor(role), true);
				Component tasks = Component.translatable("hud.polnoch.results.player_tasks", player.tasks());
				graphics.text(font, tasks, right - 16 - font.width(tasks), y, MUTED, true);
			}

			y += line;
		}

		y += 6;
		graphics.text(font, Component.translatable("hud.polnoch.results.returning", hud.seconds()), left + 16, y, MUTED, true);
		// The seed is for a report of a bug, not for reading: small letters in the corner.
		Component seed = Component.translatable("hud.polnoch.results.seed", Long.toString(r.seed()));
		graphics.pose().pushMatrix();
		graphics.pose().translate(right - 16 - font.width(seed) * SEED_SCALE, y + 2);
		graphics.pose().scale(SEED_SCALE, SEED_SCALE);
		graphics.text(font, seed, 0, 0, FAINT, true);
		graphics.pose().popMatrix();
	}

	private static int withAlpha(int color, float share) {
		int alpha = Math.round((color >>> 24) * Math.clamp(share, 0.0F, 1.0F));
		return alpha << 24 | (color & 0xFFFFFF);
	}
}
