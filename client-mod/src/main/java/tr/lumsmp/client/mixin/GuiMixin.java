package tr.lumsmp.client.mixin;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tr.lumsmp.client.LumsmpClient;
import tr.lumsmp.client.LumsmpScreen;

/** Bağlantı kesilince LumSMP'ye özel bir ekran gösterir. Ana menü, tek oyunculu ve sunucu
 * listesi artık kısıtlanmıyor; oyuncu bunları dilediği gibi kullanabilir. */
@Mixin(Gui.class)
public abstract class GuiMixin {
	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
	private void lumsmp$setScreen(Screen screen, CallbackInfo ci) {
		if (!LumsmpClient.active()) return;
		if (screen instanceof DisconnectedScreen disconnected) {
			LumsmpClient.LOG.info("Bağlantı kesildi, LumSMP ekranı açılıyor");
			ci.cancel();
			((Gui) (Object) this).setScreen(new LumsmpScreen(((DisconnectedScreenAccessor) disconnected).lumsmp$details().reason()));
		}
	}
}
