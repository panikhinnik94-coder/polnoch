package dev.polnoch.gear;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;
import dev.polnoch.interaction.Interaction;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.objective.UseResult;
import dev.polnoch.player.Stat;
import dev.polnoch.registry.PolnochItems;
import dev.polnoch.stealth.NoiseKind;
import dev.polnoch.trial.Participant;
import dev.polnoch.trial.Round;
import dev.polnoch.trial.RoundGear;
import dev.polnoch.trial.TrialDefinition;

/**
 * The loot of a round (stage 5): every container of the map ({@link LootContainerBlock}) and what it holds. A container
 * is searched by holding the use button for its table's {@code search_seconds} («Собиратель» faster); meanwhile the
 * player rummages — a noise twice a second ({@code noise}, «Собиратель» quieter). What it holds is rolled the first
 * time it is searched, from the round's seed and the container's place: the same seed fills every container the same
 * way whatever the order. What does not fit the player's slots stays inside and is taken with a click later.
 */
public final class Loot {
	/** A rummaging noise this often while searching. */
	static final int NOISE_EVERY = 10;

	private final Round round;
	private final Map<BlockPos, Container> containers = new LinkedHashMap<>();
	private int searched;

	public Loot(Round round) {
		this.round = round;
	}

	/** A container of the map: its kind, whether it was searched, what is left in it. */
	public static final class Container {
		private final ContainerKind kind;
		private List<ItemStack> items;
		private boolean searched;

		Container(ContainerKind kind) {
			this.kind = kind;
		}

		public ContainerKind kind() {
			return this.kind;
		}

		public boolean searched() {
			return this.searched;
		}

		/** What is left inside (empty until searched). */
		public List<ItemStack> items() {
			return this.items == null ? List.of() : List.copyOf(this.items);
		}
	}

	/** Finds every container of the map once it stands. */
	public void setUp() {
		this.containers.clear();
		MapTemplate map = this.round.map();

		for (int y = 0; y < map.sizeY(); y++) {
			for (int z = 0; z < map.sizeZ(); z++) {
				for (int x = 0; x < map.sizeX(); x++) {
					BlockState state = map.getState(x, y, z);

					if (state.getBlock() instanceof LootContainerBlock block) {
						this.containers.put(this.round.toWorld(new BlockPos(x, y, z)), new Container(block.kind()));
					}
				}
			}
		}
	}

	public Map<BlockPos, Container> containers() {
		return Map.copyOf(this.containers);
	}

	/** Containers searched in this round. */
	public int searched() {
		return this.searched;
	}

	/** Containers that may still hold something: not searched yet, or with something left. */
	public List<BlockPos> withLoot() {
		List<BlockPos> found = new ArrayList<>();
		this.containers.forEach((pos, container) -> {
			if (!container.searched || container.items != null && !container.items.isEmpty()) {
				found.add(pos);
			}
		});
		return found;
	}

	/** The loot table of a kind of container in this trial. */
	public Optional<LootTable> table(ContainerKind kind) {
		TrialDefinition.Loot loot = this.round.definition().loot();
		Identifier id = loot.tables().get(kind);
		return id == null ? Optional.empty() : ContentManager.LOOT.get(id);
	}

	/**
	 * What the container at {@code pos} holds, rolled now if it was not yet: its table's pool of the trial's difficulty,
	 * with the round's seed and the container's place. Tests read it without searching.
	 */
	public List<ItemStack> contents(BlockPos pos) {
		Container container = this.containers.get(pos);

		if (container == null) {
			return List.of();
		}

		if (container.items == null) {
			RandomSource random = RandomSource.create(this.round.seed() ^ pos.asLong() * 0x2545F4914F6CDD1DL);
			container.items = new ArrayList<>(table(container.kind).map(table -> table.roll(this.round.definition().loot().difficulty(), random))
					.orElse(List.of()));
		}

		return container.items();
	}

	/** What a player can do with a container: search it (held), take what is left (a click), or nothing. */
	public Optional<Interaction> interaction(ServerPlayer player, Participant participant, BlockPos pos) {
		Container container = this.containers.get(pos);

		if (container == null) {
			return Optional.empty();
		}

		Component name = Component.translatable(container.kind.langKey());
		String key = "loot:" + pos.toShortString();

		if (StrongboxBlock.locked(this.round.level(), pos)) {
			// The padlock first: with a lock pick, its little game; without one, the box only rattles.
			if (RoundGear.carries(player, PolnochItems.LOCKPICK)) {
				return Interaction.instant("lockpick:" + pos.toShortString(), Component.translatable("hud.polnoch.hint.loot.pick", name), clicker -> {
					this.round.gear().startLockpick(clicker, participant, pos);
					return UseResult.CONSUME;
				}).optional();
			}

			return Interaction.instant(key, Component.translatable("hud.polnoch.hint.loot.locked", name), clicker -> {
				this.round.level().playSound(null, pos, SoundEvents.CHEST_LOCKED, SoundSource.BLOCKS, 0.7F, 1.0F);
				clicker.sendOverlayMessage(Component.translatable("message.polnoch.loot.locked"));
				return UseResult.CONSUME;
			}).optional();
		}

		if (!container.searched) {
			LootTable table = table(container.kind).orElse(null);
			double seconds = (table == null ? 2.0 : table.searchSeconds()) * participant.body().stat(Stat.SEARCH_TIME);
			double noise = (table == null ? 4.0 : table.noise()) * participant.body().stat(Stat.SEARCH_NOISE);
			int ticks = Math.max(1, (int) Math.round(seconds * 20));
			return Interaction.hold(key, Component.translatable("hud.polnoch.hint.loot.search", name), Component.translatable("hud.polnoch.action.loot.search"),
							ticks, holder -> search(holder, pos, container))
					.progress((holder, fraction) -> {
						int done = (int) Math.round(fraction * ticks);

						if (done % NOISE_EVERY == 1) {
							rummage(holder, pos, noise);
						}
					})
					.valid(holder -> !container.searched)
					.range(3.5)
					.optional();
		}

		if (container.items != null && !container.items.isEmpty()) {
			// What is left inside is named: a player with full pockets knows what they leave or come back for.
			return Interaction.instant(key, Component.translatable("hud.polnoch.hint.loot.take", name, named(container.items)), clicker -> {
				take(clicker, pos, container);
				return UseResult.CONSUME;
			}).optional();
		}

		return Interaction.instant(key, Component.translatable("hud.polnoch.hint.loot.empty", name), clicker -> UseResult.CONSUME).optional();
	}

	/** «Бинт ×1, Отмычка ×2»: the stacks by their names. */
	public static Component named(List<ItemStack> stacks) {
		MutableComponent names = Component.empty();

		for (int i = 0; i < stacks.size(); i++) {
			if (i > 0) {
				names.append(", ");
			}

			names.append(Component.translatable("message.polnoch.loot.item", stacks.get(i).getHoverName(), stacks.get(i).getCount()));
		}

		return names;
	}

	/** The rummaging: a sound for everyone near and a noise for enemies. */
	private void rummage(ServerPlayer player, BlockPos pos, double noise) {
		ServerLevel world = this.round.level();
		world.playSound(null, pos, player.getRandom().nextBoolean() ? SoundEvents.BOOK_PAGE_TURN : SoundEvents.BUNDLE_DROP_CONTENTS, SoundSource.BLOCKS,
				0.6F, 0.8F + player.getRandom().nextFloat() * 0.3F);

		if (noise > 0) {
			this.round.noise(net.minecraft.world.phys.Vec3.atCenterOf(pos), NoiseKind.SEARCH, noise, Optional.of(player.getUUID()));
		}
	}

	/** Searched: it opens, what it holds is rolled and taken (what fits). */
	private void search(ServerPlayer player, BlockPos pos, Container container) {
		contents(pos);
		container.searched = true;
		this.searched++;
		LootContainerBlock.setOpen(this.round.level(), pos, true);
		this.round.level().playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.6F, 1.2F);
		Polnoch.LOGGER.info("Round #{}: {} searched {} at {}: {}", this.round.id(), player.getName().getString(), container.kind.id(),
				pos.toShortString(), container.items());
		take(player, pos, container);
	}

	/** Takes what fits the player's slots; the rest stays. The action bar says what was found. */
	private void take(ServerPlayer player, BlockPos pos, Container container) {
		if (container.items == null || container.items.isEmpty()) {
			player.sendOverlayMessage(Component.translatable("message.polnoch.loot.empty"));
			return;
		}

		MutableComponent found = Component.empty();
		List<ItemStack> left = new ArrayList<>();
		boolean any = false;

		for (ItemStack stack : container.items) {
			ItemStack rest = this.round.gear().give(player, stack);
			int taken = stack.getCount() - rest.getCount();

			if (taken > 0) {
				if (any) {
					found.append(", ");
				}

				found.append(Component.translatable("message.polnoch.loot.item", stack.getHoverName(), taken));
				any = true;
			}

			if (!rest.isEmpty()) {
				left.add(rest);
			}
		}

		container.items = left;

		if (any) {
			player.level().playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.4F, 1.2F);
		}

		player.sendOverlayMessage(any ? left.isEmpty() ? Component.translatable("message.polnoch.loot.found", found)
				: Component.translatable("message.polnoch.loot.found_full", found) : Component.translatable("message.polnoch.loot.no_room"));
	}
}
