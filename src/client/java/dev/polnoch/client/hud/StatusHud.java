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
import dev.polnoch.client.sound.MicInput;
import dev.polnoch.client.sound.SoundHud;
import dev.polnoch.client.sound.SoundSettings;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.gear.GearState;

/**
 * The body and the gear (stage 11; since v0.6.2, Issue #22, one line over the kit in place of the panel «СОСТОЯНИЕ» of the
 * bottom left corner — icons and colours, no words):
 *
 * <ul>
 * <li><b>health</b>: the heart and three lamps (unhurt — three, wounded — two, badly wounded — one, unconscious — none, the
 *     heart blinking red);</li>
 * <li><b>stamina</b>: a bar, orange when low, red and blinking while the player is out of breath;</li>
 * <li><b>the night vision device</b>: lit while it is on, the charge of its battery (a warning colour from 30 %, red from
 *     10 %, blinking while it flickers);</li>
 * <li><b>the module</b>: its icon, a lamp a charge, the cooldown of the next charge as a thin line under them;</li>
 * <li><b>clouding</b>, while it lasts: the seconds left; <b>the microphone</b>, while it is on: its meter.</li>
 * </ul>
 * The keys are in the overview (Tab).
 */
public final class StatusHud {
	public static final Identifier ID = Polnoch.id("status_hud");
	private static final Set<String> MODULE_ICONS = Set.of("spark", "vigor", "echo", "fog", "cricket", "snare");
	/** The gap between the groups of the line, and the width of the stamina's bar and of the microphone's meter. */
	private static final int GAP = 10;
	private static final int STAMINA = 44;
	private static final int MIC = 24;

	private StatusHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(StatusHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;

		if (!VanillaHud.inPlay() || ResultsHud.results() != null || player == null) {
			return;
		}

		Optional<BodyState> body = ClientBody.state(player);
		GearState gear = ClientGear.state(player);
		StaminaState stamina = ClientBody.stamina(player);
		HealthStage stage = body.map(BodyState::stage).orElse(HealthStage.INTACT);
		boolean downed = body.map(BodyState::downed).orElse(false);
		int battery = Math.clamp(gear.battery(), 0, 100);
		Component charge = Component.literal(battery + "%");
		Component clouded = Component.literal(Integer.toString((gear.clouded() + 19) / 20));
		boolean microphone = SoundSettings.microphone();
		int charges = gear.hasModule() ? Math.max(0, gear.maxCharges()) : 0;

		// The width of the line, group by group.
		int health = Ui.ICON + 2 + 3 * 7 - 2;
		int staminaWidth = Ui.ICON + 3 + STAMINA;
		int device = Ui.ICON + 2 + Ui.width(charge);
		int module = gear.hasModule() ? Ui.ICON + 2 + charges * 6 - 2 : 0;
		int clouding = gear.clouded() > 0 ? Ui.ICON + 2 + Ui.width(clouded) : 0;
		int mic = microphone ? Ui.ICON + 2 + MIC : 0;
		int width = health + GAP + staminaWidth + GAP + device + (module > 0 ? GAP + module : 0) + (clouding > 0 ? GAP + clouding : 0)
				+ (mic > 0 ? GAP + mic : 0);
		int y = HudLayout.statusTop(graphics.guiHeight());
		int x = graphics.guiWidth() / 2 - width / 2;
		graphics.fill(x - 4, y - 1, x + width + 4, y + HudLayout.STATUS_ROW, 0x90000000);
		int row = y + 1;

		// Health: the heart and three lamps.
		int healthColor = downed ? Ui.RED : switch (stage) {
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
		Ui.icon(graphics, "health", x, row - 1, pulse && !Ui.blink(450) ? Ui.RED_DIM : healthColor);
		Ui.boxes(graphics, x + Ui.ICON + 2, row + 1, 3, lamps, 5, healthColor);
		x += health + GAP;

		// Stamina.
		int percent = Math.clamp(stamina.percent(), 0, 100);
		int staminaColor = stamina.exhausted() ? (Ui.blink(250) ? Ui.RED : Ui.RED_DIM) : percent < 30 ? Ui.ORANGE : Ui.AMBER;
		Ui.icon(graphics, "stamina", x, row - 1, staminaColor);
		Ui.bar(graphics, x + Ui.ICON + 3, row + 2, STAMINA, 3, percent / 100.0F, staminaColor);
		x += staminaWidth + GAP;

		// The night vision device: lit while on, its charge.
		int batteryColor = battery > 30 ? Ui.GREEN : battery > 10 ? Ui.AMBER : Ui.RED;

		if (gear.flicker() && !Ui.blink(300)) {
			batteryColor = Ui.RED_DIM;
		}

		Ui.icon(graphics, "night_vision", x, row - 1, gear.nightVision() ? Ui.GREEN : Ui.DIM);
		Ui.text(graphics, charge, x + Ui.ICON + 2, row, gear.nightVision() || battery <= 30 ? batteryColor : Ui.DIM);
		x += device;

		// The module: its icon, a lamp a charge, the cooldown under them.
		if (gear.hasModule()) {
			x += GAP;
			Identifier id = Identifier.tryParse(gear.module());
			String path = id == null ? "" : id.getPath();
			boolean ready = gear.charges() > 0;
			Ui.icon(graphics, MODULE_ICONS.contains(path) ? path : "module", x, row - 1, ready ? Ui.CYAN : Ui.DIM);
			Ui.boxes(graphics, x + Ui.ICON + 2, row + 2, charges, gear.charges(), 4, Ui.CYAN);

			if (gear.cooldown() > 0 && gear.cooldownTotal() > 0) {
				float done = 1.0F - gear.cooldown() / (float) gear.cooldownTotal();
				graphics.fill(x, row + 8, x + module, row + 9, Ui.withAlpha(Ui.AMBER, 0.2F));
				graphics.fill(x, row + 8, x + Math.round(module * Math.clamp(done, 0.0F, 1.0F)), row + 9, Ui.AMBER);
			}

			x += module;
		}

		// Clouding, while it lasts.
		if (clouding > 0) {
			x += GAP;
			Ui.icon(graphics, "clouding", x, row - 1, Ui.VIOLET);
			Ui.text(graphics, clouded, x + Ui.ICON + 2, row, Ui.VIOLET);
			x += clouding;
		}

		// The microphone, while it is on.
		if (microphone) {
			x += GAP;
			boolean heard = MicInput.heard();
			Ui.icon(graphics, "mic", x, row - 1, heard ? Ui.ORANGE : Ui.DIM);
			SoundHud.meter(graphics, x + Ui.ICON + 2, row + 2, MIC, 3, MicInput.level(), SoundSettings.threshold(), heard);
		}
	}
}
