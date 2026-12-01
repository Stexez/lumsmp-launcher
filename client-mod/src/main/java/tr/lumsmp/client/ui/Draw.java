package tr.lumsmp.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** HUD ve menünün ortak çizimi: yuvarlak köşeler, simgeler, keskin yazı ve toplu saydamlık. */
public final class Draw {
	private static final Identifier CIRCLE = Identifier.fromNamespaceAndPath("lumsmp", "textures/gui/circle.png");
	private static final Identifier ICONS = Identifier.fromNamespaceAndPath("lumsmp", "textures/gui/icons.png");

	/** Menü açılırken her şeyin saydamlığı buradan çarpılır. */
	public static float opacity = 1f;
	/** Arka planı olmayan HUD parçalarında yazı gölgeli çizilir. */
	public static boolean shadow = false;

	private Draw() {}

	public static int fade(int color) {
		if (opacity >= 1f) return color;
		return Math.round((color >>> 24) * Math.max(0f, opacity)) << 24 | (color & 0xFFFFFF);
	}

	public static int mix(int a, int b, float t) {
		t = Math.clamp(t, 0f, 1f);
		int out = 0;
		for (int shift = 0; shift <= 24; shift += 8) {
			int from = a >>> shift & 255, to = b >>> shift & 255;
			out |= Math.round(from + (to - from) * t) << shift;
		}
		return out;
	}

	public static void rect(GuiGraphicsExtractor g, int x, int y, int w, int h, int color) {
		int faded = fade(color);
		if (w > 0 && h > 0 && faded >>> 24 != 0) g.fill(x, y, x + w, y + h, faded);
	}

	public static void rounded(GuiGraphicsExtractor g, int x, int y, int w, int h, int r, int color) {
		int faded = fade(color);
		if (w < 1 || h < 1 || faded >>> 24 == 0) return;
		r = Math.min(r, Math.min(w, h) / 2);
		if (r < 1) {
			g.fill(x, y, x + w, y + h, faded);
			return;
		}
		if (w > r * 2) g.fill(x + r, y, x + w - r, y + h, faded);
		if (h > r * 2) {
			g.fill(x, y + r, x + r, y + h - r, faded);
			g.fill(x + w - r, y + r, x + w, y + h - r, faded);
		}
		corner(g, x, y, r, 0, 0, faded);
		corner(g, x + w - r, y, r, 64, 0, faded);
		corner(g, x, y + h - r, r, 0, 64, faded);
		corner(g, x + w - r, y + h - r, r, 64, 64, faded);
	}

	private static void corner(GuiGraphicsExtractor g, int x, int y, int r, int u, int v, int color) {
		g.blit(RenderPipelines.GUI_TEXTURED, CIRCLE, x, y, u, v, r, r, 64, 64, 128, 128, color);
	}

	public static void icon(GuiGraphicsExtractor g, Icon icon, int x, int y, int size, int color) {
		int faded = fade(color);
		if (faded >>> 24 == 0) return;
		int index = icon.ordinal();
		g.blit(RenderPipelines.GUI_TEXTURED, ICONS, x, y, index % 8 * 48, index / 8 * 48, size, size, 48, 48, 384, 144, faded);
	}

	/** Menü ve HUD, oyunun (LumSMP'nin) piksel yazısını kullanır. */
	private static Component plain(String value) {
		return Component.literal(value);
	}

	private static Component heavy(String value) {
		return Component.literal(value).withStyle(style -> style.withBold(true));
	}

	public static int width(String value) {
		return Minecraft.getInstance().font.width(plain(value));
	}

	public static int titleWidth(String value) {
		return Minecraft.getInstance().font.width(heavy(value));
	}

	public static void text(GuiGraphicsExtractor g, String value, int x, int y, int color) {
		draw(g, plain(value), x, y, color);
	}

	public static void title(GuiGraphicsExtractor g, String value, int x, int y, int color) {
		draw(g, heavy(value), x, y, color);
	}

	public static void center(GuiGraphicsExtractor g, String value, int middle, int y, int color) {
		text(g, value, middle - width(value) / 2, y, color);
	}

	private static void draw(GuiGraphicsExtractor g, Component value, int x, int y, int color) {
		int faded = fade(color);
		// Neredeyse saydam yazıyı oyun opak çizer; o karede hiç çizilmez.
		if (faded >>> 24 < 8) return;
		Font font = Minecraft.getInstance().font;
		g.text(font, value, x, y, faded, shadow);
	}

	/** Sığmayan yazıyı "…" ile keser. */
	public static String fit(String value, int pixels) {
		if (width(value) <= pixels) return value;
		int end = value.length();
		while (end > 0 && width(value.substring(0, end) + "…") > pixels) end--;
		return value.substring(0, end) + "…";
	}

	/**
	 * Piksel yazı kesirli büyütmede harf kaybeder: istenen ölçeği, ekranda tam piksel katı olan en yakın değere
	 * çevirir.
	 */
	public static float crisp(float scale) {
		float gui = (float) Minecraft.getInstance().getWindow().getGuiScale();
		return Math.max(1, Math.round(gui * scale)) / gui;
	}
}
