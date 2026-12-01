package tr.lumsmp.client.hud;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import tr.lumsmp.client.LumsmpClient;

/**
 * HUD ayarları (config/lumsmp-client.properties). Eski sürümün dosyası bilerek okunmaz: orada otomatik koşu
 * herkeste açık geliyordu.
 */
public final class HudConfig {
	public static final int[] CROSSHAIR_COLORS = {0xFFFFFFFF, 0xFFFFC94D, 0xFFC084FC, 0xFF4ADE80, 0xFFF87171, 0xFF38BDF8};
	public static final String[] CROSSHAIR_STYLES = {"Nokta", "Artı", "Halka", "Kare"};

	public static int crosshairStyle = 1;      // 0..3
	public static int crosshairColor = 0;

	private static boolean loaded;

	private HudConfig() {}

	private static Path file() {
		return Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("lumsmp-client.properties");
	}

	public static void load() {
		if (loaded) return;
		loaded = true;
		Path path = file();
		if (!Files.exists(path)) return;
		Properties props = new Properties();
		try (InputStream in = Files.newInputStream(path)) {
			props.load(in);
		} catch (Exception e) {
			LumsmpClient.LOG.warn("HUD ayarları okunamadı: {}", e.getMessage());
			return;
		}
		for (Module module : Module.values()) {
			String key = module.name().toLowerCase(Locale.ROOT);
			module.on = Boolean.parseBoolean(props.getProperty(key + ".on", String.valueOf(module.defaultOn)));
			module.anchorX = Math.round(number(props, key + ".anchorX", module.anchorX, 0, 1) * 2) / 2f;
			module.anchorY = Math.round(number(props, key + ".anchorY", module.anchorY, 0, 1) * 2) / 2f;
			module.dx = Math.round(number(props, key + ".dx", module.dx, -4000, 4000));
			module.dy = Math.round(number(props, key + ".dy", module.dy, -4000, 4000));
			module.scale = number(props, key + ".scale", 1, 0.6f, 2);
			module.background = Boolean.parseBoolean(props.getProperty(key + ".background", "true"));
		}
		crosshairStyle = (int) number(props, "crosshair.style", 1, 0, CROSSHAIR_STYLES.length - 1);
		crosshairColor = (int) number(props, "crosshair.color", 0, 0, CROSSHAIR_COLORS.length - 1);
	}

	private static float number(Properties props, String key, float fallback, float min, float max) {
		try {
			float value = Float.parseFloat(props.getProperty(key, String.valueOf(fallback)));
			return Float.isFinite(value) ? Math.clamp(value, min, max) : fallback;
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	public static void save() {
		Properties props = new Properties();
		for (Module module : Module.values()) {
			String key = module.name().toLowerCase(Locale.ROOT);
			props.setProperty(key + ".on", String.valueOf(module.on));
			props.setProperty(key + ".anchorX", String.valueOf(module.anchorX));
			props.setProperty(key + ".anchorY", String.valueOf(module.anchorY));
			props.setProperty(key + ".dx", String.valueOf(module.dx));
			props.setProperty(key + ".dy", String.valueOf(module.dy));
			props.setProperty(key + ".scale", String.valueOf(module.scale));
			props.setProperty(key + ".background", String.valueOf(module.background));
		}
		props.setProperty("crosshair.style", String.valueOf(crosshairStyle));
		props.setProperty("crosshair.color", String.valueOf(crosshairColor));
		try {
			Path path = file();
			Files.createDirectories(path.getParent());
			try (OutputStream out = Files.newOutputStream(path)) {
				props.store(out, "LumSMP HUD");
			}
		} catch (Exception e) {
			LumsmpClient.LOG.warn("HUD ayarları kaydedilemedi: {}", e.getMessage());
		}
	}

	public static void resetLayout() {
		for (Module module : Module.values()) module.resetPlace();
		save();
	}
}
