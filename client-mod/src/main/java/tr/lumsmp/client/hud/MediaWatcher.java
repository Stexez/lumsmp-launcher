package tr.lumsmp.client.hud;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import tr.lumsmp.client.LumsmpClient;

/**
 * Çalan şarkı: Windows'un medya oturumunu okuyan tek bir arka plan PowerShell süreci (assets/lumsmp/media.ps1).
 * Yalnız Müzik parçası açıkken çalışır; oyun kapanınca stdin kapanır ve süreç kendiliğinden biter.
 */
public final class MediaWatcher {
	public static final Identifier ART = Identifier.fromNamespaceAndPath("lumsmp", "media_art");
	private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

	public record Track(String title, String artist, boolean playing, double position, double duration, long readAt) {
		/** Son okumadan beri geçen süre eklenmiş konum. */
		public double now() {
			double elapsed = playing ? (System.currentTimeMillis() - readAt) / 1000.0 : 0;
			return duration > 0 ? Math.min(duration, position + elapsed) : position + elapsed;
		}
	}

	private static volatile Track track;
	private static volatile boolean hasArt;
	private static volatile long changedAt;
	private static Process process;
	private static long lastStart;

	private MediaWatcher() {}

	public static Track track() {
		return track;
	}

	public static boolean hasArt() {
		return hasArt;
	}

	/** Şarkının en son değiştiği an (giriş animasyonu için). */
	public static long changedAt() {
		return changedAt;
	}

	/** Her karede çağrılır: gerekiyorsa okuyucuyu başlatır, gerekmiyorsa kapatır. */
	public static synchronized void require(boolean wanted) {
		if (!WINDOWS) return;
		if (!wanted) {
			stop();
			return;
		}
		if (process != null && process.isAlive() || System.currentTimeMillis() - lastStart < 30_000) return;
		lastStart = System.currentTimeMillis();
		Thread starter = new Thread(MediaWatcher::run, "LumSMP-Media");
		starter.setDaemon(true);
		starter.start();
	}

	private static synchronized void stop() {
		if (process == null) return;
		process.destroy();
		process = null;
		lastStart = 0;
		track = null;
	}

	private static void run() {
		try {
			Path script = Minecraft.getInstance().gameDirectory.toPath().resolve("config").resolve("lumsmp-media.ps1");
			Files.createDirectories(script.getParent());
			try (InputStream in = MediaWatcher.class.getResourceAsStream("/assets/lumsmp/media.ps1")) {
				if (in == null) return;
				Files.copy(in, script, StandardCopyOption.REPLACE_EXISTING);
			}
			Process started = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
					"-ExecutionPolicy", "Bypass", "-File", script.toAbsolutePath().toString())
					.redirectError(ProcessBuilder.Redirect.DISCARD).start();
			synchronized (MediaWatcher.class) {
				process = started;
			}
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8))) {
				String line;
				while ((line = reader.readLine()) != null) accept(line);
			}
		} catch (Exception e) {
			LumsmpClient.LOG.warn("Müzik bilgisi okunamıyor: {}", e.getMessage());
		} finally {
			track = null;
		}
	}

	private static void accept(String line) {
		try {
			int start = line.indexOf('{');
			if (start < 0) return;
			JsonObject data = JsonParser.parseString(line.substring(start)).getAsJsonObject();
			String title = text(data, "title");
			if (title.isEmpty()) {
				track = null;
				return;
			}
			Track previous = track;
			if (previous == null || !previous.title().equals(title)) changedAt = System.currentTimeMillis();
			track = new Track(title, text(data, "artist"), data.has("playing") && data.get("playing").getAsBoolean(),
					data.has("position") ? data.get("position").getAsDouble() : 0,
					data.has("duration") ? data.get("duration").getAsDouble() : 0, System.currentTimeMillis());
			if (data.has("art") && !data.get("art").isJsonNull()) setArt(data.get("art").getAsString());
		} catch (RuntimeException ignored) {
			// Bozuk satır: sonraki saniyede yenisi gelir.
		}
	}

	private static String text(JsonObject data, String key) {
		return data.has(key) && !data.get(key).isJsonNull() ? data.get(key).getAsString().strip() : "";
	}

	private static void setArt(String encoded) {
		if (encoded.isEmpty()) {
			hasArt = false;
			return;
		}
		if (encoded.length() > 200_000) return;
		byte[] png = Base64.getDecoder().decode(encoded);
		Minecraft.getInstance().execute(() -> {
			try {
				NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
				Minecraft.getInstance().getTextureManager().register(ART, new DynamicTexture(() -> "LumSMP album art", image));
				hasArt = true;
			} catch (IOException e) {
				hasArt = false;
			}
		});
	}

	public static void playPause() {
		send("toggle");
	}

	public static void next() {
		send("next");
	}

	public static void previous() {
		send("prev");
	}

	private static synchronized void send(String command) {
		if (process == null || !process.isAlive()) return;
		try {
			OutputStream out = process.getOutputStream();
			out.write((command + "\n").getBytes(StandardCharsets.US_ASCII));
			out.flush();
		} catch (IOException ignored) {
			// Süreç kapanmış; bir sonraki karede yeniden başlar.
		}
	}
}
