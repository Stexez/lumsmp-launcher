package tr.lumsmp.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tr.lumsmp.client.hud.HudMenuKey;
import tr.lumsmp.client.hud.ZoomController;

/** Sağ Shift ile HUD menüsünü açar/kapatır; C ile akıcı yakınlaştırma yapar. */
// Düşük öncelik sayısı = önce çalışır: başka modların kancası tuşu yutmadan biz de görürüz.
@Mixin(value = KeyboardHandler.class, priority = 100)
public abstract class KeyboardHandlerMixin {
	private static final int GLFW_RELEASE = 0;
	private static final int GLFW_PRESS = 1;
	// Minecraft 26.x, GLFW yerine SDL3 kullanır: tuş kodları SDL tarama kodlarıdır (Sağ Shift 229, C 6).
	// Sabitler oyunun kendisinden alınır; sayı yazılırsa eski GLFW kodlarıyla (344, 67) hiçbir zaman eşleşmez.
	private static final int KEY_RIGHT_SHIFT = InputConstants.KEY_RSHIFT;
	private static final int KEY_C = InputConstants.KEY_C;

	@Inject(method = "keyPress", at = @At("HEAD"))
	private void lumsmp$onKeyPress(long window, int action, KeyEvent event, CallbackInfo ci) {
		if (event == null) return;
		Minecraft mc = Minecraft.getInstance();
		int key = event.key();
		if (key == KEY_RIGHT_SHIFT && action == GLFW_PRESS) HudMenuKey.sawKey(mc.level != null);
		if (mc.level == null) return;

		if (key == KEY_C) {
			if (action == GLFW_PRESS && mc.gui.screen() == null) {
				ZoomController.setZooming(true);
			} else if (action == GLFW_RELEASE) {
				ZoomController.setZooming(false);
			}
			return;
		}

		if (action == GLFW_PRESS && key == KEY_RIGHT_SHIFT) HudMenuKey.pressed();
	}
}
