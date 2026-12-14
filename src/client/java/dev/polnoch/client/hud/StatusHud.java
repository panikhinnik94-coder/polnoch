package dev.polnoch.client.hud;

import java.util.Optional;
import java.util.Set;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.body.HealthStage;
import dev.polnoch.body.StaminaState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.gear.ClientGear;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.gear.GearState;

/**
 * «СОСТОЯНИЕ» (stage 11), the bottom left corner in play — what the body and the gear have left:
 *
 * <ul>
 * <li><b>health</b>: its stage as a word and three lamps (unhurt — three, wounded — two, badly wounded — one); the
 *     round counts health in stages, not hearts;</li>
 * <li><b>stamina</b>: a bar, orange when low, red and blinking while the player is out of breath;</li>
 * <li><b>the night vision device</b>: its key, whether it is on, the charge of its battery (a warning colour from 30 %,
 *     red from 10 %, blinking while it flickers);</li>
 * <li><b>the module</b>: its icon, name and key, a lamp a charge, the cooldown of the next charge as a thin bar;</li>
 * <li><b>clouding</b>, while it lasts: the seconds left.</li>
 * </ul>
 */
public final class StatusHud {
	public static final Identifier ID = Polnoch.id("status_hud");
	private static final Set<String> MODULE_ICONS = Set.of("spark", "vigor", "echo", "fog", "cricket", "snare");
	private static final int PAD = 5;
	private static final int ROW = 11;

	private StatusHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(StatusHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (!VanillaHud.inPlay() || ResultsHud.results() != null || player == null) {
			HudLayout.setCornerTop(Integer.MAX_VALUE);
			return;
		}

		Optional<BodyState> body = ClientBody.state(player);
		GearState gear = ClientGear.state(player);
		StaminaState stamina = ClientBody.stamina(player);
		int rows = 4 + (gear.clouded() > 0 ? 1 : 0);
		int width = HudLayout.cornerWidth(graphics.guiWidth());
		int height = PAD * 2 + rows * ROW;
		int x = HudLayout.EDGE;
		int y = HudLayout.cornerBottom(graphics.guiWidth(), graphics.guiHeight()) - height;
		HudLayout.setCornerTop(y - 6);
		HealthStage stage = body.map(BodyState::stage).orElse(HealthStage.INTACT);
		boolean downed = body.map(BodyState::downed).orElse(false);
		int danger = downed || stage == HealthStage.BADLY_WOUNDED ? Ui.RED : stage == HealthStage.WOUNDED ? Ui.AMBER : Ui.CORNER;
		Ui.panel(graphics, x, y, width, height, Ui.GLASS, danger);
		Ui.label(graphics, Component.translatable("hud.polnoch.status.label"), x + 6, y - 4, Ui.DIM);
		int left = x + PAD;
		int right = x + width - PAD;
		int row = y + PAD + 1;

		// Health: its stage and three lamps.
		int health = downed ? Ui.RED : switch (stage) {
			case INTACT -> Ui.GREEN;
			case WOUNDED -> Ui.AMBER;
			case BADLY_WOUNDED -> Ui.ORANGE;
			case DOWNED -> Ui.RED;
		};
		int lamps = downed ? 0 : switch (stage) {
			case INTACT -> 3;
			case WOUNDED -> 2;
			default -> 1;
		};
		boolean pulse = stage == HealthStage.BADLY_WOUNDED || downed;
		Ui.icon(graphics, "health", left, row - 1, pulse && !Ui.blink(450) ? Ui.RED_DIM : health);
		Component word = Component.translatable(downed ? "trial.polnoch.role.downed" : "hud.polnoch.status.health." + stage.id());

		// Unconscious, every lamp is out: the word takes their place. A long word («тяжело ранен») takes it too: the word
		// and its colour say what the lamps say.
		if (downed || Ui.width(word) > right - left - Ui.ICON - 3 - 22) {
			Ui.text(graphics, Ui.fit(word, right - left - Ui.ICON - 3), left + Ui.ICON + 3, row, health);
		} else {
			Ui.text(graphics, Ui.fit(word, right - left - Ui.ICON - 3 - 22), left + Ui.ICON + 3, row, health);
			Ui.boxes(graphics, right - 19, row + 1, 3, lamps, 5, health);
		}
		row += ROW;

		// Stamina.
		int percent = Math.clamp(stamina.percent(), 0, 100);
		int staminaColor = stamina.exhausted() ? (Ui.blink(250) ? Ui.RED : Ui.RED_DIM) : percent < 30 ? Ui.ORANGE : Ui.AMBER;
		Ui.icon(graphics, "stamina", left, row - 1, staminaColor);
		Ui.bar(graphics, left + Ui.ICON + 4, row + 2, right - left - Ui.ICON - 4, 4, percent / 100.0F, staminaColor);
		row += ROW;

		// The night vision device.
		int battery = Math.clamp(gear.battery(), 0, 100);
		int batteryColor = battery > 30 ? Ui.GREEN : battery > 10 ? Ui.AMBER : Ui.RED;

		if (gear.flicker() && !Ui.blink(300)) {
			batteryColor = Ui.RED_DIM;
		}

		Ui.icon(graphics, "night_vision", left, row - 1, gear.nightVision() ? Ui.GREEN : Ui.DIM);
		int keyWidth = Ui.key(graphics, ClientGear.nightVisionKey().getTranslatedKeyMessage(), left + Ui.ICON + 3, row, Ui.DIM);
		Component device = Component.translatable(gear.nightVision() ? "hud.polnoch.status.night_vision.on" : "hud.polnoch.status.night_vision.off");
		Component charge = Component.literal(battery + "%");
		Ui.right(graphics, charge, right, row, batteryColor);
		Ui.text(graphics, Ui.fit(device, right - left - Ui.ICON - 3 - keyWidth - 4 - Ui.width(charge) - 4), left + Ui.ICON + 3 + keyWidth + 3, row,
				gear.nightVision() ? Ui.INK : Ui.DIM);
		graphics.fill(left, row + 9, right, row + 10, Ui.withAlpha(batteryColor, 0.2F));
		graphics.fill(left, row + 9, left + Math.round((right - left) * battery / 100.0F), row + 10, batteryColor);
		row += ROW;

		// The module.
		if (gear.hasModule()) {
			Identifier id = Identifier.tryParse(gear.module());
			String path = id == null ? "" : id.getPath();
			Component name = id == null ? Component.literal(gear.module()) : Component.translatable("module." + id.getNamespace() + "." + path);
			boolean ready = gear.charges() > 0;
			int moduleColor = ready ? Ui.CYAN : Ui.DIM;
			Ui.icon(graphics, MODULE_ICONS.contains(path) ? path : "module", left, row - 1, moduleColor);
			int moduleKey = Ui.key(graphics, ClientGear.moduleKey().getTranslatedKeyMessage(), left + Ui.ICON + 3, row, ready ? Ui.CYAN : Ui.FAINT);
			int chargesWidth = Math.max(0, gear.maxCharges()) * 6;
			Ui.boxes(graphics, right - chargesWidth + 1, row + 2, gear.maxCharges(), gear.charges(), 4, Ui.CYAN);
			Ui.text(graphics, Ui.fit(name, right - left - Ui.ICON - 3 - moduleKey - 4 - chargesWidth - 2), left + Ui.ICON + 3 + moduleKey + 3, row,
					ready ? Ui.INK : Ui.DIM);

			if (gear.cooldown() > 0 && gear.cooldownTotal() > 0) {
				float done = 1.0F - gear.cooldown() / (float) gear.cooldownTotal();
				graphics.fill(left, row + 9, right, row + 10, Ui.withAlpha(Ui.AMBER, 0.2F));
				graphics.fill(left, row + 9, left + Math.round((right - left) * Math.clamp(done, 0.0F, 1.0F)), row + 10, Ui.AMBER);
			}
		} else {
			Ui.icon(graphics, "module", left, row - 1, Ui.FAINT);
			Ui.text(graphics, Ui.fit(Component.translatable("hud.polnoch.module.none"), right - left - Ui.ICON - 3), left + Ui.ICON + 3, row, Ui.FAINT);
		}

		row += ROW;

		if (gear.clouded() > 0) {
			Ui.icon(graphics, "clouding", left, row - 1, Ui.VIOLET);
			Ui.text(graphics, Ui.fit(Component.translatable("hud.polnoch.clouded", (gear.clouded() + 19) / 20), right - left - Ui.ICON - 3),
					left + Ui.ICON + 3, row, Ui.VIOLET);
		}
	}
}
