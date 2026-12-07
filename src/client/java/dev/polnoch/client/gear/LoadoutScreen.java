package dev.polnoch.client.gear;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.gear.Loadout;
import dev.polnoch.net.LoadoutPayload;
import dev.polnoch.net.LoadoutScreenPayload;

/**
 * The temporary loadout screen before a round (stage 5; the real one comes with the hub at stage 13): a module and its
 * level, up to three habits, the consumables to start with (one per slot). Everything is open until unlocking comes at
 * stage 14. «Готово» sends the choice to the server, which checks it and keeps it until the round starts.
 */
public final class LoadoutScreen extends Screen {
	private static final int SELECTED = 0xFFE8C547;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int MUTED = 0xFFA0A0A0;
	private static final int ROW = 18;
	/** Below the title and the column headers. */
	private static final int TOP = 34;

	private final LoadoutScreenPayload options;
	/** The screen to come back to (the lobby, stage 6); null for none. */
	private final Screen parent;
	private Identifier module;
	private int level;
	private final List<Identifier> habits;
	private final List<Identifier> consumables;
	private final Map<Identifier, Button> moduleButtons = new LinkedHashMap<>();
	private final List<Button> levelButtons = new ArrayList<>();
	private final Map<Identifier, Button> habitButtons = new LinkedHashMap<>();
	private final Map<Identifier, Button> consumableButtons = new LinkedHashMap<>();

	public LoadoutScreen(LoadoutScreenPayload options) {
		this(options, null);
	}

	public LoadoutScreen(LoadoutScreenPayload options, Screen parent) {
		super(Component.translatable("screen.polnoch.loadout.title"));
		this.options = options;
		this.parent = parent;
		this.module = options.current().module().orElse(null);
		this.level = options.current().level();
		this.habits = new ArrayList<>(options.current().habits());
		this.consumables = new ArrayList<>(options.current().consumables());
	}

	@Override
	protected void init() {
		this.moduleButtons.clear();
		this.levelButtons.clear();
		this.habitButtons.clear();
		this.consumableButtons.clear();
		int moduleX = 8;
		int habitX = 120;
		int consumableX = this.width - 146;

		for (int i = 0; i < this.options.modules().size(); i++) {
			LoadoutScreenPayload.ModuleOption option = this.options.modules().get(i);
			Button button = addRenderableWidget(Button.builder(Component.translatable(option.name()), pressed -> this.module = option.id())
					.bounds(moduleX, TOP + i * ROW, 110, 16)
					.tooltip(Tooltip.create(Component.translatable(option.description())))
					.build());
			this.moduleButtons.put(option.id(), button);
		}

		int levelY = TOP + this.options.modules().size() * ROW + 4;

		for (int i = 0; i < 4; i++) {
			int chosen = i;
			this.levelButtons.add(addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.loadout.level." + i), pressed -> this.level = chosen)
					.bounds(moduleX + i * 28, levelY, 26, 16)
					.build()));
		}

		for (int i = 0; i < this.options.habits().size(); i++) {
			LoadoutScreenPayload.HabitOption option = this.options.habits().get(i);
			int column = i / 6;
			int row = i % 6;
			Button button = addRenderableWidget(Button.builder(Component.translatable(option.name()), pressed -> toggleHabit(option.id()))
					.bounds(habitX + column * 78, TOP + row * ROW, 76, 16)
					.tooltip(Tooltip.create(Component.translatable(option.description())))
					.build());
			this.habitButtons.put(option.id(), button);
		}

		for (int i = 0; i < this.options.consumables().size(); i++) {
			Identifier id = this.options.consumables().get(i);
			Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);

			if (item.isEmpty()) {
				continue;
			}

			Component name = new ItemStack(item.get()).getHoverName();
			Button button = addRenderableWidget(Button.builder(name, pressed -> addConsumable(id))
					.bounds(consumableX + 18, TOP + i * ROW, 104, 16)
					.build());
			this.consumableButtons.put(id, button);
		}

		int bottom = this.height - 24;
		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.loadout.clear"), pressed -> this.consumables.clear())
				.bounds(this.width / 2 - 124, bottom, 80, 18)
				.build());
		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.loadout.done"), pressed -> done())
				.bounds(this.width / 2 - 40, bottom, 80, 18)
				.build());
		addRenderableWidget(Button.builder(Component.translatable("screen.polnoch.loadout.cancel"), pressed -> onClose())
				.bounds(this.width / 2 + 44, bottom, 80, 18)
				.build());
	}

	/** Consumable slots with the chosen habits. */
	private int slots() {
		int slots = this.options.baseSlots();

		for (LoadoutScreenPayload.HabitOption option : this.options.habits()) {
			if (this.habits.contains(option.id())) {
				slots += option.extraSlots();
			}
		}

		return slots;
	}

	private void toggleHabit(Identifier habit) {
		if (!this.habits.remove(habit) && this.habits.size() < this.options.maxHabits()) {
			this.habits.add(habit);
		}

		while (this.consumables.size() > slots()) {
			this.consumables.removeLast();
		}
	}

	private void addConsumable(Identifier item) {
		if (this.consumables.size() < slots()) {
			this.consumables.add(item);
		}
	}

	private void done() {
		Loadout loadout = new Loadout(Optional.ofNullable(this.module), this.level, List.copyOf(this.habits), List.copyOf(this.consumables));

		if (ClientPlayNetworking.canSend(LoadoutPayload.TYPE)) {
			ClientPlayNetworking.send(new LoadoutPayload(loadout));
		}

		onClose();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		graphics.centeredText(this.font, this.title, this.width / 2, 8, TEXT);
		graphics.text(this.font, Component.translatable("screen.polnoch.loadout.modules"), 8, TOP - 11, MUTED, true);
		graphics.text(this.font, Component.translatable("screen.polnoch.loadout.habits", this.habits.size(), this.options.maxHabits()), 120, TOP - 11,
				MUTED, true);
		int consumableX = this.width - 146;
		graphics.text(this.font, Component.translatable("screen.polnoch.loadout.consumables", this.consumables.size(), slots()), consumableX, TOP - 11,
				MUTED, true);

		if (this.module != null) {
			highlight(graphics, this.moduleButtons.get(this.module));
		}

		if (this.level >= 0 && this.level < this.levelButtons.size()) {
			highlight(graphics, this.levelButtons.get(this.level));
		}

		for (Identifier habit : this.habits) {
			highlight(graphics, this.habitButtons.get(habit));
		}

		for (Map.Entry<Identifier, Button> entry : this.consumableButtons.entrySet()) {
			Button button = entry.getValue();
			BuiltInRegistries.ITEM.getOptional(entry.getKey()).ifPresent(item -> graphics.item(new ItemStack(item), button.getX() - 18, button.getY()));
			long count = this.consumables.stream().filter(entry.getKey()::equals).count();

			if (count > 0) {
				highlight(graphics, button);
				graphics.text(this.font, Component.literal("×" + count), button.getX() + button.getWidth() + 3, button.getY() + 4, SELECTED, true);
			}
		}

		// What the chosen module does, and its cooldown and charges at the chosen level.
		int infoY = TOP + this.options.modules().size() * ROW + 26;
		this.options.modules().stream().filter(option -> option.id().equals(this.module)).findFirst().ifPresent(option -> {
			int cooldown = option.cooldowns().isEmpty() ? 0 : option.cooldowns().get(Math.min(this.level, option.cooldowns().size() - 1));
			int charges = option.charges().isEmpty() ? 1 : option.charges().get(Math.min(this.level, option.charges().size() - 1));
			graphics.text(this.font, Component.translatable("screen.polnoch.loadout.module_info", cooldown, charges), 8, infoY, TEXT, true);
			graphics.textWithWordWrap(this.font, Component.translatable(option.description()), 8, infoY + 11, 250, MUTED);
		});
	}

	private static void highlight(GuiGraphicsExtractor graphics, Button button) {
		if (button != null) {
			graphics.outline(button.getX() - 1, button.getY() - 1, button.getWidth() + 2, button.getHeight() + 2, SELECTED);
		}
	}

	@Override
	public void onClose() {
		if (this.parent != null) {
			this.minecraft.gui.setScreen(this.parent);
		} else {
			super.onClose();
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
