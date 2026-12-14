package dev.polnoch.client.fx;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * The numbers of the post effects (stage 9), written every frame into a small texture the shaders read
 * ({@code polnoch:fx_params}, {@code shaders/include/fx.glsl}): a post pass of the game keeps the uniform values of its
 * file, so what changes from frame to frame — how wounded the player is, how close a chase is, the battery of the
 * device — goes through a texture, the way the game's own passes get theirs. Every value is 0..1, a channel of a pixel
 * of the first row:
 *
 * <table>
 * <tr><th>Pixel</th><th>R</th><th>G</th><th>B</th><th>A</th></tr>
 * <tr><td>{@link #WORLD}</td><td>darkness</td><td>saturation / 1.5</td><td>vignette</td><td>grain</td></tr>
 * <tr><td>{@link #GRADE}</td><td colspan="3">the zone's colour</td><td>its share</td></tr>
 * <tr><td>{@link #EMERGENCY}</td><td colspan="3">colour of the emergency light</td><td>how much of it is near</td></tr>
 * <tr><td>{@link #SENSES}</td><td>desaturation (wounds)</td><td>chase</td><td>tunnel (breath)</td><td>the heart's beat</td></tr>
 * <tr><td>{@link #SHOCK}</td><td>flash</td><td>its red share</td><td>red edges of the heart</td><td>down</td></tr>
 * <tr><td>{@link #NIGHT}</td><td>on</td><td>interference</td><td>dropout</td><td>grain</td></tr>
 * <tr><td>{@link #NIGHT_2}</td><td>bloom</td><td>flicker</td><td>scan lines</td><td>eyepiece</td></tr>
 * <tr><td>{@link #HIDING}</td><td>kind / 3</td><td>how shut</td><td></td><td></td></tr>
 * <tr><td>{@link #CLOUD}</td><td>clouded</td><td>wobble</td><td>double vision</td><td>trail</td></tr>
 * <tr><td>{@link #CLOUD_2}</td><td>colours apart</td><td>sick tint</td><td>breath of it</td><td></td></tr>
 * <tr><td>{@link #SIGHT}</td><td>the darkest kept</td><td>glints of light</td><td>edges of the dim</td><td></td></tr>
 * </table>
 *
 * The chains read the texture through the location {@code polnoch:fx_params}, which the game resolves to
 * {@link #ID}; the client registers its own texture there before any chain of the mod loads. A placeholder of zeros is
 * shipped at the same path: should the texture ever be missing, every effect reads "off".
 */
public final class FxParams {
	public static final Identifier ID = Polnoch.id("textures/effect/fx_params.png");
	public static final int WIDTH = 16;
	public static final int HEIGHT = 2;

	public static final int WORLD = 0;
	public static final int GRADE = 1;
	public static final int EMERGENCY = 2;
	public static final int SENSES = 3;
	public static final int SHOCK = 4;
	public static final int NIGHT = 5;
	public static final int NIGHT_2 = 6;
	public static final int HIDING = 7;
	public static final int CLOUD = 8;
	public static final int CLOUD_2 = 9;
	/** v0.5.1: what the eyes still make out in the dark (the zone's {@code Atmosphere.Sight}). */
	public static final int SIGHT = 10;

	private static final int[] VALUES = new int[WIDTH];
	private static DynamicTexture texture;
	private static int uploads;

	private FxParams() {
	}

	/** Registers the texture (once the game has its texture manager). */
	static void register(Minecraft minecraft) {
		TextureManager textures = minecraft.getTextureManager();

		if (texture == null) {
			texture = new DynamicTexture(() -> "polnoch fx params", WIDTH, HEIGHT, true);
		}

		textures.register(ID, texture);
	}

	/** Whether the texture registered under {@link #ID} is still ours (a resource reload may not keep it). */
	static boolean registered(Minecraft minecraft) {
		if (texture == null) {
			return false;
		}

		AbstractTexture current = minecraft.getTextureManager().getTexture(ID);
		return current == texture;
	}

	/** Sets a pixel: four values 0..1. */
	static void set(int pixel, float r, float g, float b, float a) {
		VALUES[pixel] = channel(a) << 24 | channel(r) << 16 | channel(g) << 8 | channel(b);
	}

	/** Sets a pixel: a colour {@code 0xRRGGBB} and a value 0..1. */
	static void set(int pixel, int rgb, float a) {
		VALUES[pixel] = channel(a) << 24 | rgb & 0xFFFFFF;
	}

	static void clear() {
		java.util.Arrays.fill(VALUES, 0);
	}

	/** The value of a channel as the shader reads it (0..1), for the client test. 0 R, 1 G, 2 B, 3 A. */
	public static float get(int pixel, int channel) {
		int shift = switch (channel) {
			case 0 -> 16;
			case 1 -> 8;
			case 2 -> 0;
			default -> 24;
		};
		return (VALUES[pixel] >>> shift & 0xFF) / 255.0F;
	}

	/** Writes the values into the texture and sends it to the GPU. On the render thread. */
	static void upload() {
		if (texture == null) {
			return;
		}

		var pixels = texture.getPixels();

		if (pixels == null) {
			return;
		}

		for (int x = 0; x < WIDTH; x++) {
			pixels.setPixel(x, 0, VALUES[x]);
			pixels.setPixel(x, 1, 0);
		}

		texture.upload();
		uploads++;
	}

	/** How many times the values went to the GPU (the client test waits for it). */
	public static int uploads() {
		return uploads;
	}

	private static int channel(float value) {
		return Math.clamp(Math.round(value * 255.0F), 0, 255);
	}
}
