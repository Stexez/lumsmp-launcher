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
	public static final int RIGHT_SHIFT = 344;
	private static final long COOLDOWN_MS = 250;
	private static long lastToggle;
	private static boolean wasDown;

	private HudMenuKey() {}

	/** Tuş basıldı olayı (keyPress başı). */
	public static void pressed() {
		toggle();
	}

	/** Her karede çağrılır: tuş olay kaçırılsa bile basışı yakalar. */
	public static void poll() {
		boolean down = InputConstants.isKeyDown(RIGHT_SHIFT);
		if (down && !wasDown) toggle();
		wasDown = down;
	}

	private static void toggle() {
		long now = System.currentTimeMillis();
		if (now - lastToggle < COOLDOWN_MS) return;
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null) return;
		if (mc.gui.screen() == null) {
			lastToggle = now;
			ZoomController.setZooming(false);
			mc.gui.setScreen(new HudConfigScreen());
		} else if (mc.gui.screen() instanceof HudConfigScreen) {
			lastToggle = now;
			mc.gui.setScreen(null);
		}
	}
}
