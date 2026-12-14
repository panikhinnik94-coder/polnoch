package dev.polnoch.client.gear;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import dev.polnoch.client.ui.CrtButton;
import dev.polnoch.client.ui.CrtScreen;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.gear.Loadout;
import dev.polnoch.net.LoadoutPayload;
import dev.polnoch.net.LoadoutScreenPayload;

/**
 * «СНАРЯЖЕНИЕ» before a round (stage 5; the control room's look since stage 11): the panels of a desk —
 *
 * <ul>
 * <li><b>«МОДУЛЬ»</b>: the six modules with their icons, the track of upgrades under them — the base and three levels —
 *     with what every level adds (lit up to the chosen one), the cooldown and the charges at the chosen level;</li>
 * <li><b>«ПРИВЫЧКИ»</b>: the habits as cards, up to three of them;</li>
 * <li><b>«СКЛАД»</b>: the consumables to take, one a slot, and a row of slots with what is packed. Until the
 *     distributor opens (talons, stage 14) the store hands out everything free.</li>
 * </ul>
 * When the three panels do not fit side by side — the store as wide as its longest name, two columns of habits — the
 * habits and the store share one panel with two tabs, and the module's panel gets the room its texts need. «Готово»
 * sends the choice to the server, which checks it and keeps it until the round starts.
 */
public final class LoadoutScreen extends CrtScreen {
	/** The habits' panel is never narrower than this (two columns of cards); otherwise the habits and the store share one. */
	private static final int HABITS_MIN = 160;
	private static final int MODULE_ROW = 15;
	private static final int STORE_ROW = 16;
	private static final int TAB_HEIGHT = 16;
	private static final int LEVELS = 4;
	private static final Set<String> MODULE_ICONS = Set.of("spark", "vigor", "echo", "fog", "cricket", "snare");

	private final LoadoutScreenPayload options;
	private Identifier module;
	private int level;
	private final List<Identifier> habits;
	private final List<Identifier> consumables;
	/** On a narrow screen: whether the shared panel shows the store (otherwise the habits). */
	private boolean storeTab;
	/** How wide the store's panel has to be: the item, its longest name on a key, the edges. */
	private int storeNeeded = 140;

	public LoadoutScreen(LoadoutScreenPayload options) {
		this(options, null);
	}

	public LoadoutScreen(LoadoutScreenPayload options, Screen parent) {
		super(Component.translatable("screen.polnoch.loadout.title"), parent);
		this.options = options;
		this.module = options.current().module().orElse(null);
		this.level = options.current().level();
		this.habits = new ArrayList<>(options.current().habits());
		this.consumables = new ArrayList<>(options.current().consumables());
	}

	@Override
	protected Component mark() {
		return Component.translatable("screen.polnoch.loadout.mark");
	}

	@Override
	protected Component footer() {
		return Component.translatable("screen.polnoch.loadout.footer");
	}

	// --- The geometry -------------------------------------------------------------------------------------------------------

	private boolean wide() {
		return contentWidth() - wideModuleWidth() - this.storeNeeded - 12 >= HABITS_MIN;
	}

	/** Whether the habits and the store share a panel with two tabs on this screen (the client test asks). */
	public boolean tabbed() {
		return !wide();
	}

	private int wideModuleWidth() {
		return Math.min(130, contentWidth() * 26 / 100);
	}

	private int panelsTop() {
		return top() + 8;
	}

	private int panelsBottom() {
		return bottom() - 26;
	}

	private int moduleX() {
		return contentLeft();
	}

	private int moduleWidth() {
		return wide() ? wideModuleWidth() : Math.min(180, contentWidth() * 42 / 100);
	}

	private int habitX() {
		return moduleX() + moduleWidth() + 6;
	}

	private int habitWidth() {
		return wide() ? Math.min(200, contentWidth() - moduleWidth() - this.storeNeeded - 12) : contentRight() - habitX();
	}

	private int storeX() {
		return wide() ? habitX() + habitWidth() + 6 : habitX();
	}

	private int storeWidth() {
		return contentRight() - storeX();
	}

	/** Where the lists of the habits and the store begin: under the tabs on a narrow screen. */
	private int listTop() {
		return panelsTop() + 8 + (wide() ? 0 : TAB_HEIGHT + 4);
	}

	private boolean showHabits() {
		return wide() || !this.storeTab;
	}

	private boolean showStore() {
		return wide() || this.storeTab;
	}

	private int levelTop() {
		return panelsTop() + 8 + this.options.modules().size() * MODULE_ROW + 2;
	}

	/** The rows of the store that fit in its panel. */
	private int storeRows() {
		return Math.max(0, Math.min(this.options.consumables().size(), (panelsBottom() - listTop() - 2) / STORE_ROW));
	}

	private int slotsTop() {
		return listTop() + storeRows() * STORE_ROW + 4;
	}

	@Override
	protected void init() {
		int widest = 0;

		for (Identifier id : this.options.consumables()) {
			Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);

			if (item.isPresent()) {
				widest = Math.max(widest, Ui.width(new ItemStack(item.get()).getHoverName()));
			}
		}

		this.storeNeeded = 22 + widest + 12 + 4;
		int x = moduleX() + 4;

		for (int i = 0; i < this.options.modules().size(); i++) {
			LoadoutScreenPayload.ModuleOption option = this.options.modules().get(i);
			String path = option.id().getPath();
			addRenderableWidget(CrtButton.of(Component.translatable(option.name()), pressed -> this.module = option.id(), x,
					panelsTop() + 8 + i * MODULE_ROW, moduleWidth() - 8, MODULE_ROW - 1).icon(MODULE_ICONS.contains(path) ? path : "module").accent(Ui.CYAN)
					.selected(() -> option.id().equals(this.module)).tooltip(Component.translatable(option.description())));
		}

		// The track of upgrades: the base and three levels.
		int levelWidth = (moduleWidth() - 8 - (LEVELS - 1) * 2) / LEVELS;

		for (int i = 0; i < LEVELS; i++) {
			int chosen = i;
			addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.loadout.level." + i), pressed -> this.level = chosen,
					x + i * (levelWidth + 2), levelTop(), levelWidth, MODULE_ROW - 1).accent(Ui.AMBER).selected(() -> this.level == chosen));
		}

		if (!wide()) {
			int tabWidth = (habitWidth() - 10) / 2;
			addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.loadout.tab.habits"), pressed -> tab(false), habitX() + 4,
					panelsTop() + 7, tabWidth, TAB_HEIGHT).accent(Ui.GREEN).selected(() -> !this.storeTab));
			addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.loadout.tab.store"), pressed -> tab(true), habitX() + 6 + tabWidth,
					panelsTop() + 7, tabWidth, TAB_HEIGHT).accent(Ui.AMBER).selected(() -> this.storeTab));
		}

		if (showHabits()) {
			// Two columns of cards; three when a name does not fit a card of two columns in a line and the cards are too
			// low for two lines («Санитарная подготовка» in the window of the test).
			int count = this.options.habits().size();
			int columns = 2;
			int twoWidth = (habitWidth() - 8 - 2) / 2;
			int twoRow = count == 0 ? 0 : (panelsBottom() - listTop() - 2) / ((count + 1) / 2);
			boolean oneLine = this.options.habits().stream().allMatch(option -> Ui.width(Component.translatable(option.name())) <= twoWidth - 16);

			if (!oneLine && twoRow < 22 && (habitWidth() - 8 - 4) / 3 >= 64) {
				columns = 3;
			}

			int rows = (count + columns - 1) / columns;
			int row = rows == 0 ? 0 : Math.clamp((panelsBottom() - listTop() - 2) / rows, 12, 32);
			int width = (habitWidth() - 8 - 2 * (columns - 1)) / columns;

			for (int i = 0; i < this.options.habits().size(); i++) {
				LoadoutScreenPayload.HabitOption option = this.options.habits().get(i);
				int y = listTop() + (i % rows) * row;

				if (y + row - 2 > panelsBottom()) {
					continue;
				}

				addRenderableWidget(CrtButton.of(Component.translatable(option.name()), pressed -> toggleHabit(option.id()),
						habitX() + 4 + (i / rows) * (width + 2), y, width, row - 2).accent(Ui.GREEN).wrap().selected(() -> this.habits.contains(option.id()))
						.tooltip(Component.translatable(option.description())));
			}
		}

		if (showStore()) {
			for (int i = 0; i < storeRows(); i++) {
				Identifier id = this.options.consumables().get(i);
				Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);

				if (item.isEmpty()) {
					continue;
				}

				String description = "screen.polnoch.loadout.item." + id.getPath();
				CrtButton button = addRenderableWidget(CrtButton.of(new ItemStack(item.get()).getHoverName(), pressed -> addConsumable(id), storeX() + 22,
						listTop() + i * STORE_ROW, storeWidth() - 26, STORE_ROW - 1).accent(Ui.AMBER).selected(() -> this.consumables.contains(id)));

				if (Language.getInstance().has(description)) {
					button.tooltip(Component.translatable(description));
				}
			}
		}

		int bottom = bottom() - 20;
		int width = Math.min(96, (contentWidth() - 16) / 3);
		int left = this.width / 2 - (width * 3 + 16) / 2;
		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.loadout.clear"), pressed -> this.consumables.clear(), left, bottom, width, 18));
		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.loadout.done"), pressed -> done(), left + width + 8, bottom, width, 18)
				.accent(Ui.GREEN));
		addRenderableWidget(CrtButton.of(Component.translatable("screen.polnoch.loadout.cancel"), pressed -> onClose(), left + (width + 8) * 2, bottom, width, 18));
	}

	private void tab(boolean store) {
		if (this.storeTab != store) {
			this.storeTab = store;
			rebuildWidgets();
		}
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

	// --- Drawing ----------------------------------------------------------------------------------------------------------

	private Component habitsLabel() {
		return Component.translatable("screen.polnoch.loadout.habits", this.habits.size(), this.options.maxHabits());
	}

	private Component storeLabel() {
		return Component.translatable("screen.polnoch.loadout.consumables", this.consumables.size(), slots());
	}

	@Override
	protected void extractPanels(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		int top = panelsTop();
		int height = panelsBottom() - top;
		panel(graphics, moduleX(), top, moduleWidth(), height, Component.translatable("screen.polnoch.loadout.modules"));

		if (wide()) {
			panel(graphics, habitX(), top, habitWidth(), height, habitsLabel());
			panel(graphics, storeX(), top, storeWidth(), height, storeLabel());
		} else {
			panel(graphics, habitX(), top, habitWidth(), height, this.storeTab ? storeLabel() : habitsLabel());
		}
	}

	@Override
	protected void extractForeground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		extractModule(graphics);

		if (showStore()) {
			extractStore(graphics);
		}
	}

	/** The chosen module at the chosen level: the cooldown and the charges, and the upgrades lit up to the level. */
	private void extractModule(GuiGraphicsExtractor graphics) {
		int x = moduleX() + 5;
		int width = moduleWidth() - 10;
		int y = levelTop() + MODULE_ROW + 2;
		int limit = panelsBottom() - 2;
		Optional<LoadoutScreenPayload.ModuleOption> chosen = this.options.modules().stream().filter(option -> option.id().equals(this.module)).findFirst();

		if (chosen.isEmpty()) {
			Ui.paragraph(graphics, Component.translatable("screen.polnoch.loadout.no_module"), x, y, width, Ui.DIM, limit);
			return;
		}

		LoadoutScreenPayload.ModuleOption option = chosen.get();
		int cooldown = option.cooldowns().isEmpty() ? 0 : option.cooldowns().get(Math.min(this.level, option.cooldowns().size() - 1));
		int charges = option.charges().isEmpty() ? 1 : option.charges().get(Math.min(this.level, option.charges().size() - 1));
		List<Component> entries = new ArrayList<>();
		List<Integer> colors = new ArrayList<>();
		entries.add(Component.translatable("screen.polnoch.loadout.module_info", cooldown, charges));
		colors.add(Ui.INK);

		for (int upgrade = 1; upgrade < LEVELS; upgrade++) {
			String key = option.name() + ".upgrade." + upgrade;

			if (Language.getInstance().has(key)) {
				entries.add(Component.literal("+" + upgrade + " ").append(Component.translatable(key)));
				colors.add(upgrade <= this.level ? Ui.AMBER : Ui.FAINT);
			}
		}

		// Each in two lines when it is long and the panel has room for all of them so; otherwise one line each.
		int rows = (limit - y) / Ui.LINE;
		List<List<Component>> lines = new ArrayList<>();
		int total = 0;

		for (Component entry : entries) {
			List<Component> wrapped = Ui.wrap(entry, width, width - 12, 2);
			lines.add(wrapped);
			total += wrapped.size();
		}

		for (int i = 0; i < entries.size() && y + Ui.LINE <= limit; i++) {
			List<Component> entry = total <= rows ? lines.get(i) : List.of(Ui.fit(entries.get(i), width));

			for (int j = 0; j < entry.size() && y + Ui.LINE <= limit; j++) {
				Ui.text(graphics, entry.get(j), j == 0 ? x : x + 12, y, colors.get(i));
				y += Ui.LINE;
			}
		}
	}

	/** The items of the store with how many of each are packed, and the packed slots under them. */
	private void extractStore(GuiGraphicsExtractor graphics) {
		for (int i = 0; i < storeRows(); i++) {
			Identifier id = this.options.consumables().get(i);
			int y = listTop() + i * STORE_ROW;
			BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> graphics.item(new ItemStack(item), storeX() + 4, y - 1));
			long count = this.consumables.stream().filter(id::equals).count();

			if (count > 0) {
				Ui.right(graphics, Component.literal("×" + count), storeX() + 21, y + 7, Ui.AMBER);
			}
		}

		int slotsTop = slotsTop();

		if (slotsTop + 18 > panelsBottom() - 2) {
			return;
		}

		int slots = slots();
		int step = Math.min(20, (storeWidth() - 8) / Math.max(1, slots));

		for (int i = 0; i < slots; i++) {
			int x = storeX() + 4 + i * step;
			graphics.fill(x, slotsTop, x + 18, slotsTop + 18, 0xD0080D0A);
			graphics.outline(x, slotsTop, 18, 18, Ui.withAlpha(Ui.AMBER, i < this.consumables.size() ? 0.85F : 0.35F));

			if (i < this.consumables.size()) {
				BuiltInRegistries.ITEM.getOptional(this.consumables.get(i)).ifPresent(item -> graphics.item(new ItemStack(item), x + 1, slotsTop + 1));
			}
		}

		Ui.paragraph(graphics, Component.translatable("screen.polnoch.loadout.store_note"), storeX() + 5, slotsTop + 22, storeWidth() - 10, Ui.FAINT,
				panelsBottom() - 2);
	}
}
