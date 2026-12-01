package tr.lumsmp.client.mixin;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tr.lumsmp.client.hud.HudConfig;
import tr.lumsmp.client.hud.HudMenuKey;
import tr.lumsmp.client.hud.HudOverlay;
import tr.lumsmp.client.hud.Module;

/** Oyun içi LumSMP HUD parçalarını ve özel nişangâhı çizer. */
@Mixin(Hud.class)
public abstract class HudMixin {
	@Inject(method = "extractRenderState", at = @At("HEAD"))
	private void lumsmp$pollMenuKey(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
		HudMenuKey.poll();
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void lumsmp$renderHud(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
		Hud hud = (Hud) (Object) this;
		// F1 (arayüz gizli) ve F3 ekranında HUD parçaları da gizlenir.
		if (hud.isHidden() || hud.getDebugOverlay().showDebugScreen()) return;
		HudOverlay.render(graphics);
	}

	@Inject(method = "extractCrosshair", at = @At("HEAD"), cancellable = true)
	private void lumsmp$customCrosshair(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
		HudConfig.load();
		// Üçüncü şahıs ve izleyici kuralları vanilya nişangâhındakiyle aynı kalsın.
		if (Module.CROSSHAIR.on && Minecraft.getInstance().options.getCameraType().isFirstPerson()
				&& !Minecraft.getInstance().player.isSpectator()) {
			ci.cancel();
			HudOverlay.renderCrosshair(graphics);
		}
	}
}
