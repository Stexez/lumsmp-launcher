package tr.lumsmp.client.hud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import tr.lumsmp.client.ui.Draw;
import tr.lumsmp.client.ui.Icon;

/**
 * Sağ Shift ile açılan LumSMP menüsü: solda sayfalar, ortada aç-kapa kartları (OneClient düzeni).
 * Karta tıklamak açar/kapatır; çarka ya da sağ tıka basmak ayarlarını gösterir.
 */
public final class HudConfigScreen extends Screen {
	private static final int W = 430, H = 260, SIDE = 108;
	private static final int BACK = 0xF4111118, SIDEBAR = 0xFF0C0C12, CARD = 0xFF1B1B25, CARD_HOVER = 0xFF252532,
			ACCENT = 0xFFFFB627, ON_ACCENT = 0xFF1A1300, INK = 0xFFF5F5F7, MUTED = 0xFF8E8E9C, LINE = 0xFF262633;
	private static final String[] FILTERS = {"Tümü", "Ekran", "Oyun"};

	private enum Page { MODULES, CROSSHAIR, MUSIC, OPTIONS }

	private record Hit(int x, int y, int w, int h, Runnable action, Runnable secondary) {
		boolean contains(double px, double py) {
			return px >= x && px < x + w && py >= y && py < y + h;
		}
	}

	private final List<Hit> hits = new ArrayList<>();
	private final Map<String, Float> anim = new HashMap<>();
	private final long opened = System.nanoTime();
	private Page page = Page.MODULES;
	private Module selected = Module.FPS;
	private int filter;
	private long pageAt = System.nanoTime();
	private long lastFrame = System.nanoTime();
	private float delta;
	private float left, top, fit;
	private int mx, my;

	public HudConfigScreen() {
		super(Component.literal("LumSMP"));
		HudConfig.load();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		HudConfig.save();
		super.onClose();
	}

	private static float ease(float t) {
		t = Math.clamp(t, 0f, 1f);
		return 1 - (1 - t) * (1 - t) * (1 - t);
	}

	/** Bir değeri hedefe doğru yumuşakça yaklaştırır (kart renkleri, üzerine gelme). */
	private float approach(String key, float target) {
		float value = anim.getOrDefault(key, target);
		value += (target - value) * Math.min(1f, delta * 14f);
		anim.put(key, value);
		return value;
	}

	private void go(Page next) {
		page = next;
		pageAt = System.nanoTime();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, width, height, Math.round(0x96 * ease((System.nanoTime() - opened) / 220_000_000f)) << 24 | 0x05050A);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		long now = System.nanoTime();
		delta = Math.min(.1f, (now - lastFrame) / 1_000_000_000f);
		lastFrame = now;
		MediaWatcher.require(Module.MUSIC.on);

		float open = ease((now - opened) / 220_000_000f);
		// Menü her ekranda tam piksel katında çizilir; sığmıyorsa bir kat küçülür.
		float gui = (float) minecraft.getWindow().getGuiScale();
		int pixels = (int) Math.max(1, Math.min(gui, Math.floor(Math.min(width * gui / (W + 8), height * gui / (H + 8)))));
		fit = pixels / gui * (.9f + .1f * open);
		left = (width - W * fit) / 2f;
		top = (height - H * fit) / 2f + (1 - open) * 14;
		mx = (int) ((mouseX - left) / fit);
		my = (int) ((mouseY - top) / fit);
		hits.clear();

		g.pose().pushMatrix().translate(left, top).scale(fit);
		Draw.opacity = open;
		Draw.rounded(g, -1, -1, W + 2, H + 2, 13, 0x40FFFFFF);
		Draw.rounded(g, 0, 0, W, H, 12, BACK);
		sidebar(g);

		float enter = ease((now - pageAt) / 200_000_000f);
		g.enableScissor(SIDE, 0, W, H);
		g.pose().pushMatrix().translate(0, (1 - enter) * 10);
		Draw.opacity = open * enter;
		switch (page) {
			case MODULES -> modules(g);
			case CROSSHAIR -> crosshairPage(g);
			case MUSIC -> musicPage(g);
			case OPTIONS -> options(g);
		}
		g.pose().popMatrix();
		g.disableScissor();
		Draw.opacity = 1f;
		g.pose().popMatrix();
	}

	private boolean over(int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private void hit(int x, int y, int w, int h, Runnable action) {
		hits.add(new Hit(x, y, w, h, action, null));
	}

	private void sidebar(GuiGraphicsExtractor g) {
		Draw.rounded(g, 0, 0, SIDE + 12, H, 12, SIDEBAR);
		Draw.rect(g, SIDE, 0, 12, H, BACK);
		Draw.rect(g, SIDE, 0, 1, H, LINE);
		Draw.title(g, "Lum", 14, 14, ACCENT);
		Draw.title(g, "SMP", 14 + Draw.titleWidth("Lum"), 14, INK);
		nav(g, 44, Icon.GRID, "Modüller", page == Page.MODULES || page == Page.OPTIONS, () -> go(Page.MODULES));
		nav(g, 66, Icon.CROSSHAIR, "Nişangâh", page == Page.CROSSHAIR, () -> go(Page.CROSSHAIR));
		nav(g, 88, Icon.NOTE, "Müzik", page == Page.MUSIC, () -> go(Page.MUSIC));
		nav(g, 110, Icon.MOVE, "HUD düzeni", false, () -> minecraft.gui.setScreen(new HudDragScreen(this)));
		Draw.text(g, "Sağ Shift: kapat", 14, H - 20, MUTED);
	}

	private void nav(GuiGraphicsExtractor g, int y, Icon icon, String label, boolean active, Runnable action) {
		boolean hover = over(8, y, SIDE - 16, 19);
		float glow = approach("nav" + y, active ? 1f : hover ? .45f : 0f);
		Draw.rounded(g, 8, y, SIDE - 16, 19, 6, Draw.mix(0x001B1B25, 0xFF23232F, glow));
		if (active) Draw.rounded(g, 8, y + 4, 2, 11, 1, ACCENT);
		Draw.icon(g, icon, 15, y + 4, 11, active ? ACCENT : MUTED);
		Draw.text(g, label, 32, y + 5, active || hover ? INK : MUTED);
		hit(8, y, SIDE - 16, 19, action);
	}

	private void header(GuiGraphicsExtractor g, String title) {
		Draw.title(g, title, SIDE + 14, 14, INK);
	}

	private void modules(GuiGraphicsExtractor g) {
		header(g, "Modüller");
		int chip = W - 14;
		for (int i = FILTERS.length - 1; i >= 0; i--) {
			int index = i, size = Draw.width(FILTERS[i]) + 16;
			chip -= size;
			boolean active = filter == i;
			Draw.rounded(g, chip, 13, size, 16, 8, active ? ACCENT : over(chip, 13, size, 16) ? CARD_HOVER : CARD);
			Draw.center(g, FILTERS[i], chip + size / 2, 17, active ? ON_ACCENT : MUTED);
			hit(chip, 13, size, 16, () -> {
				filter = index;
				pageAt = System.nanoTime();
			});
			chip -= 5;
		}
		int shown = 0;
		for (Module module : Module.values()) {
			if (filter == 1 && !module.element || filter == 2 && module.element) continue;
			int column = shown % 4, row = shown / 4;
			card(g, module, SIDE + 12 + column * 77, 40 + row * 72);
			shown++;
		}
	}

	private void card(GuiGraphicsExtractor g, Module module, int x, int y) {
		int w = 71, h = 66;
		boolean hover = over(x, y, w, h);
		float lift = approach("hover" + module, hover ? 1f : 0f);
		float on = approach("on" + module, module.on ? 1f : 0f);
		int rise = Math.round(lift * 2);
		y -= rise;
		Draw.rounded(g, x - 1, y - 1, w + 2, h + 2, 9, Draw.mix(LINE, 0xFF4A4A5C, lift));
		Draw.rounded(g, x, y, w, h, 8, Draw.mix(CARD, CARD_HOVER, lift));
		Draw.icon(g, module.icon, x + w / 2 - 12, y + 11, 24, Draw.mix(MUTED, INK, on));
		int bar = Draw.mix(0xFF22222D, ACCENT, on);
		Draw.rounded(g, x, y + h - 20, w, 20, 8, bar);
		Draw.rect(g, x, y + h - 20, w, 10, bar);
		Draw.center(g, Draw.fit(module.label, w - 6), x + w / 2, y + h - 14, Draw.mix(MUTED, ON_ACCENT, on));
		boolean settings = module.element || module == Module.CROSSHAIR;
		if (settings && hover) {
			boolean gear = over(x + w - 16, y + 2, 14, 14);
			Draw.icon(g, Icon.GEAR, x + w - 14, y + 4, 10, gear ? INK : MUTED);
		}
		Runnable open = settings ? () -> options(module) : null;
		if (settings) hit(x + w - 16, y + 2, 14, 14, open);
		hits.add(new Hit(x, y, w, h + rise, () -> {
			module.on = !module.on;
			HudConfig.save();
		}, open));
	}

	private void options(Module module) {
		if (module == Module.CROSSHAIR) go(Page.CROSSHAIR);
		else if (module == Module.MUSIC) go(Page.MUSIC);
		else {
			selected = module;
			go(Page.OPTIONS);
		}
	}

	private void toggleRow(GuiGraphicsExtractor g, String key, String label, int y, boolean value, Runnable action) {
		int x = SIDE + 14, w = W - SIDE - 28;
		Draw.rounded(g, x, y, w, 26, 7, over(x, y, w, 26) ? CARD_HOVER : CARD);
		Draw.text(g, label, x + 11, y + 9, INK);
		float on = approach(key, value ? 1f : 0f);
		Draw.rounded(g, x + w - 38, y + 6, 28, 14, 7, Draw.mix(0xFF3A3A48, ACCENT, on));
		Draw.rounded(g, x + w - 36 + Math.round(on * 14), y + 8, 10, 10, 5, 0xFFFFFFFF);
		hit(x, y, w, 26, action);
	}

	private void button(GuiGraphicsExtractor g, int x, int y, int w, String label, boolean primary, Runnable action) {
		boolean hover = over(x, y, w, 20);
		Draw.rounded(g, x, y, w, 20, 7, primary ? hover ? 0xFFFFC654 : ACCENT : hover ? CARD_HOVER : CARD);
		Draw.center(g, label, x + w / 2, y + 6, primary ? ON_ACCENT : INK);
		hit(x, y, w, 20, action);
	}

	private void options(GuiGraphicsExtractor g) {
		Module module = selected;
		header(g, module.label);
		int x = SIDE + 14, w = W - SIDE - 28;
		toggleRow(g, "opt-on", "Ekranda göster", 40, module.on, () -> {
			module.on = !module.on;
			HudConfig.save();
		});
		toggleRow(g, "opt-bg", "Arka plan", 70, module.background, () -> {
			module.background = !module.background;
			HudConfig.save();
		});
		Draw.rounded(g, x, 100, w, 26, 7, CARD);
		Draw.text(g, "Boyut", x + 11, 109, INK);
		button(g, x + w - 82, 103, 20, "-", false, () -> resize(module, -1));
		Draw.center(g, "%" + Math.round(Draw.crisp(module.scale) * 100), x + w - 45, 109, INK);
		button(g, x + w - 28, 103, 20, "+", false, () -> resize(module, 1));
		button(g, x, 138, 110, "Konumu sürükle", true, () -> minecraft.gui.setScreen(new HudDragScreen(this)));
		button(g, x + 118, 138, 110, "Varsayılana dön", false, () -> {
			module.reset();
			module.on = true;
			HudConfig.save();
		});
		button(g, x, H - 34, 70, "Geri", false, () -> go(Page.MODULES));
	}

	private static void resize(Module module, int direction) {
		module.scale = HudDragScreen.step(module.scale, direction);
		HudConfig.save();
	}

	private void crosshairPage(GuiGraphicsExtractor g) {
		header(g, "Nişangâh");
		int x = SIDE + 14, w = W - SIDE - 28;
		toggleRow(g, "cross-on", "LumSMP nişangâhını kullan", 40, Module.CROSSHAIR.on, () -> {
			Module.CROSSHAIR.on = !Module.CROSSHAIR.on;
			HudConfig.save();
		});
		int each = (w - 18) / 4;
		for (int i = 0; i < HudConfig.CROSSHAIR_STYLES.length; i++) {
			int style = i, cx = x + i * (each + 6);
			boolean active = HudConfig.crosshairStyle == i;
			Draw.rounded(g, cx - 1, 77, each + 2, 62, 9, active ? ACCENT : LINE);
			Draw.rounded(g, cx, 78, each, 60, 8, over(cx, 78, each, 60) ? CARD_HOVER : CARD);
			g.pose().pushMatrix().translate(cx + each / 2f, 100).scale(2f);
			HudOverlay.crosshair(g, 0, 0, i, HudConfig.CROSSHAIR_COLORS[HudConfig.crosshairColor]);
			g.pose().popMatrix();
			Draw.center(g, HudConfig.CROSSHAIR_STYLES[i], cx + each / 2, 124, active ? INK : MUTED);
			hit(cx, 78, each, 60, () -> {
				HudConfig.crosshairStyle = style;
				Module.CROSSHAIR.on = true;
				HudConfig.save();
			});
		}
		Draw.text(g, "Renk", x, 152, MUTED);
		for (int i = 0; i < HudConfig.CROSSHAIR_COLORS.length; i++) {
			int color = i, cx = x + i * 30;
			if (HudConfig.crosshairColor == i) Draw.rounded(g, cx - 2, 164, 24, 24, 12, INK);
			Draw.rounded(g, cx, 166, 20, 20, 10, HudConfig.CROSSHAIR_COLORS[i]);
			hit(cx, 166, 20, 20, () -> {
				HudConfig.crosshairColor = color;
				HudConfig.save();
			});
		}
	}

	private void musicPage(GuiGraphicsExtractor g) {
		header(g, "Müzik");
		int x = SIDE + 14, w = W - SIDE - 28;
		MediaWatcher.Track track = MediaWatcher.track();
		Draw.rounded(g, x, 40, w, 104, 10, CARD);
		if (track != null && MediaWatcher.hasArt()) {
			g.blit(RenderPipelines.GUI_TEXTURED, MediaWatcher.ART, x + 12, 52, 0, 0, 80, 80, 96, 96, 96, 96);
		} else {
			Draw.rounded(g, x + 12, 52, 80, 80, 8, 0xFF2A2A36);
			Draw.icon(g, Icon.NOTE, x + 36, 76, 32, ACCENT);
		}
		int tx = x + 104, room = w - 116;
		Draw.title(g, Draw.fit(track == null ? "Çalan şarkı yok" : track.title(), room - 20), tx, 54, INK);
		Draw.text(g, Draw.fit(track == null ? "Spotify, Spotifast ya da başka bir oynatıcı aç" : track.artist(), room), tx, 72, MUTED);
		double duration = track == null ? 0 : track.duration();
		double position = track == null ? 0 : track.now();
		Draw.rounded(g, tx, 90, room, 3, 1, 0x40FFFFFF);
		if (duration > 0) Draw.rounded(g, tx, 90, Math.max(2, (int) (room * Math.clamp(position / duration, 0, 1))), 3, 1, ACCENT);
		Draw.text(g, clock(position), tx, 97, MUTED);
		Draw.text(g, clock(duration), tx + room - Draw.width(clock(duration)), 97, MUTED);
		int middle = tx + room / 2;
		control(g, middle - 40, 112, 20, Icon.PREVIOUS, MediaWatcher::previous);
		control(g, middle - 12, 110, 24, track != null && track.playing() ? Icon.PAUSE : Icon.PLAY, MediaWatcher::playPause);
		control(g, middle + 20, 112, 20, Icon.NEXT, MediaWatcher::next);
		toggleRow(g, "music-on", "Şarkı kartını ekranda göster", 152, Module.MUSIC.on, () -> {
			Module.MUSIC.on = !Module.MUSIC.on;
			HudConfig.save();
		});
		toggleRow(g, "music-bg", "Kartın arka planı", 182, Module.MUSIC.background, () -> {
			Module.MUSIC.background = !Module.MUSIC.background;
			HudConfig.save();
		});
		if (!Module.MUSIC.on) Draw.text(g, "Kart kapalıyken şarkı okunmaz.", x, 214, MUTED);
	}

	private void control(GuiGraphicsExtractor g, int x, int y, int size, Icon icon, Runnable action) {
		boolean hover = over(x, y, size, size);
		Draw.rounded(g, x, y, size, size, size / 2, hover ? ACCENT : 0xFF30303E);
		Draw.icon(g, icon, x + size / 4, y + size / 4, size / 2, hover ? ON_ACCENT : INK);
		hit(x, y, size, size, action);
	}

	private static String clock(double seconds) {
		long total = Math.max(0, Math.round(seconds));
		return total / 60 + ":" + (total % 60 < 10 ? "0" : "") + total % 60;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double x = (event.x() - left) / fit, y = (event.y() - top) / fit;
		// İlk eklenen alan önceliklidir: kartın çarkı kartın kendisinden önce eklenir.
		for (Hit hit : hits) {
			if (!hit.contains(x, y)) continue;
			if (event.button() == 1) {
				if (hit.secondary() != null) hit.secondary().run();
			} else if (event.button() == 0) {
				hit.action().run();
			}
			return true;
		}
		return false;
	}
}
