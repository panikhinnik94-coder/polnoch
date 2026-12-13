package dev.polnoch.institute;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import dev.polnoch.data.Checks;
import dev.polnoch.data.ContentManager;
import dev.polnoch.data.PolnochCodecs;

/**
 * «Набор зоны» (stage 23): content type {@code zone_set}, files {@code data/<ns>/polnoch/zone_set/<id>.json} — what the
 * maps of a zone are built of. The map plans (tools/map_*.py) name the roles of the palette ({@code "zone:wall"},
 * {@code "zone:floor_corridor"}...) and tools/dress.py wears them out by the {@code wear} shares; the editor gives the
 * person who edits one of the {@code maps} the blocks of its palette, each as the state of its role.
 *
 * @param maps    the maps built of this set
 * @param palette role → block state (as in commands), in the order the editor hands them out
 * @param wear    the shares of worn and ruined surfaces before a room's own factor (tools/dress.py)
 */
public record ZoneSet(List<Identifier> maps, Map<String, BlockState> palette, Weathering wear) {
	public static final Codec<ZoneSet> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<ZoneSet>mapCodec(instance -> instance.group(
			PolnochCodecs.field("maps", Identifier.CODEC.listOf()).forGetter(ZoneSet::maps),
			PolnochCodecs.field("palette", Codec.unboundedMap(Codec.STRING, PolnochCodecs.BLOCK_STATE)).forGetter(ZoneSet::palette),
			PolnochCodecs.field("wear", Weathering.CODEC).forGetter(ZoneSet::wear)
	).apply(instance, ZoneSet::new)));

	public ZoneSet {
		maps = List.copyOf(maps);
		palette = Collections.unmodifiableMap(new LinkedHashMap<>(palette));
	}

	/** Rules a codec cannot express. Every message starts with the JSON path of the field. */
	public List<String> validate() {
		Checks checks = new Checks();
		checks.require(!this.maps.isEmpty(), "maps", "must name at least one map");
		checks.require(!this.palette.isEmpty(), "palette", "must not be empty");
		checks.range("wear.worn", this.wear.worn(), 0, 1).range("wear.ruined", this.wear.ruined(), 0, 1);
		checks.require(this.wear.worn() + this.wear.ruined() <= 1.0, "wear", "worn and ruined together are at most 1");

		for (String role : this.palette.keySet()) {
			checks.require(role.matches("[a-z0-9_]+"), "palette." + role, "a role is lower case letters, digits and _");
		}

		return checks.problems();
	}

	/** The set the map {@code map} is built of, if one names it. */
	public static Optional<ZoneSet> of(Identifier map) {
		return ContentManager.ZONE_SET.entries().values().stream().filter(set -> set.maps().contains(map)).findFirst();
	}

	/** The palette as items to place: each block's item with the state of its role (component {@code block_state}). */
	public List<ItemStack> items() {
		List<ItemStack> items = new ArrayList<>();

		for (BlockState state : this.palette.values()) {
			ItemStack stack = new ItemStack(state.getBlock().asItem());

			if (stack.isEmpty()) {
				continue;
			}

			Map<String, String> properties = new LinkedHashMap<>();

			for (Property<?> property : state.getProperties()) {
				properties.put(property.getName(), valueName(state, property));
			}

			if (!properties.isEmpty()) {
				stack.set(DataComponents.BLOCK_STATE, new BlockItemStateProperties(properties));
			}

			items.add(stack);
		}

		return items;
	}

	private static <T extends Comparable<T>> String valueName(BlockState state, Property<T> property) {
		return property.getName(state.getValue(property));
	}

	/**
	 * @param worn   the share of worn surfaces
	 * @param ruined the share of ruined ones
	 */
	public record Weathering(double worn, double ruined) {
		public static final Codec<Weathering> CODEC = PolnochCodecs.strict(RecordCodecBuilder.<Weathering>mapCodec(instance -> instance.group(
				PolnochCodecs.field("worn", Codec.DOUBLE).forGetter(Weathering::worn),
				PolnochCodecs.field("ruined", Codec.DOUBLE).forGetter(Weathering::ruined)
		).apply(instance, Weathering::new)));
	}
}
