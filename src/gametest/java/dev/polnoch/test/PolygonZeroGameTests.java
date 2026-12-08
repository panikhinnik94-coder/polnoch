package dev.polnoch.test;

import java.util.Objects;

import net.minecraft.gametest.framework.GameTestHelper;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.PolygonZero;

/**
 * Stage 12 moved «Полигон-0» from the mod's code to a map package like every other map. Thirty server tests stand on its
 * blocks, so the package must be the old map exactly: every block state, every spawn, object, slot, zone, route, search
 * point and forbidden zone. The old code is kept in the tests ({@link PolygonZeroCode}) for this comparison only.
 */
public class PolygonZeroGameTests {
	@GameTest
	public void packageIsTheOldMap(GameTestHelper helper) {
		MapTemplate code = PolygonZeroCode.build();
		MapTemplate pack = PolygonZero.build();
		helper.assertValueEqual(pack.sizeX() + "x" + pack.sizeY() + "x" + pack.sizeZ(), code.sizeX() + "x" + code.sizeY() + "x" + code.sizeZ(), "size");
		int differ = 0;
		StringBuilder first = new StringBuilder();

		for (int y = 0; y < code.sizeY(); y++) {
			for (int z = 0; z < code.sizeZ(); z++) {
				for (int x = 0; x < code.sizeX(); x++) {
					if (!Objects.equals(code.getState(x, y, z), pack.getState(x, y, z))) {
						if (differ++ < 8) {
							first.append(" ").append(x).append(' ').append(y).append(' ').append(z).append(": ").append(code.getState(x, y, z))
									.append(" / ").append(pack.getState(x, y, z)).append(';');
						}
					}
				}
			}
		}

		helper.assertTrue(differ == 0, differ + " blocks differ (code / package):" + first);
		helper.assertValueEqual(pack.nonAirBlocks(), code.nonAirBlocks(), "blocks that are not air");
		helper.assertValueEqual(pack.spawns(), code.spawns(), "spawns");
		helper.assertValueEqual(pack.objects(), code.objects(), "objects");
		helper.assertValueEqual(pack.slots(), code.slots(), "slots");
		helper.assertValueEqual(pack.zones(), code.zones(), "zones");
		helper.assertValueEqual(pack.routes(), code.routes(), "routes");
		helper.assertValueEqual(pack.searchPoints(), code.searchPoints(), "search points");
		helper.assertValueEqual(pack.forbidden(), code.forbidden(), "forbidden zones");
		helper.assertValueEqual(pack.tripwires(), code.tripwires(), "tripwire places");
		helper.assertTrue(pack.rooms().isEmpty(), "Полигон-0 has no rooms: its ways and noises go over blocks");
		helper.succeed();
	}
}
