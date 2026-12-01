package tr.lumsmp.client.hud;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

/**
 * Sağ Shift ile HUD menüsünü açar/kapatır. Tuş iki yoldan izlenir, çünkü bazı modlar (ör. Xaero's, JEI)
 * Sağ Shift'i kendi kısayolu yapıp tuş olayını erken bitirebilir:
 * 1) KeyboardHandler.keyPress başında gelen olay, 2) her karede tuşun gerçek durumuna bakan yoklama.
 * İkisi aynı basışı iki kez saymasın diye kısa bir bekleme süresi ortaktır.
 */
public final class HudMenuKey {
	/** SDL tarama kodu (229); eski GLFW kodu 344 Minecraft 26.x'te hiçbir tuşla eşleşmez. */
	public static final int RIGHT_SHIFT = InputConstants.KEY_RSHIFT;
	private static final long COOLDOWN_MS = 250;
	private static long lastToggle;
	private static boolean wasDown;

	private HudMenuKey() {}

	/** Sağ Shift olayı keyPress'e ulaştı (dünya yokken bile günlüğe yazılır). */
	public static void sawKey(boolean worldLoaded) {
		note("keyPress'e Sağ Shift ulaştı, dünya " + (worldLoaded ? "var" : "yok"));
	}

	/** Tuş basıldı olayı (keyPress başı). */
	public static void pressed() {
		note("keyPress olayı geldi");
		toggle();
	}

	/** Her karede çağrılır: tuş olay kaçırılsa bile basışı yakalar. */
	public static void poll() {
		boolean down = InputConstants.isKeyDown(RIGHT_SHIFT);
		if (down && !wasDown) {
			note("kare yoklaması: tuş basılı");
			toggle();
		}
		wasDown = down;
	}

	private static void toggle() {
		long now = System.currentTimeMillis();
		if (now - lastToggle < COOLDOWN_MS) {
			note("atlandı: bekleme süresi");
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) {
			note("atlandı: dünya yok");
			return;
		}
		if (mc.gui.screen() == null) {
			lastToggle = now;
			ZoomController.setZooming(false);
			mc.gui.setScreen(new HudConfigScreen());
		} else if (mc.gui.screen() instanceof HudConfigScreen) {
			lastToggle = now;
			mc.gui.setScreen(null);
		} else {
			note("atlandı: başka ekran açık: " + mc.gui.screen().getClass().getName());
		}
	}

	/** Sağ Shift sorunlarını oyun günlüğünden okuyabilmek için; yalnızca ilk 40 kayıt yazılır. */
	private static int logged;

	private static void note(String text) {
		if (logged++ < 40) tr.lumsmp.client.LumsmpClient.LOG.info("[SağShift] {}", text);
	}
}
