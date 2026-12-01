package tr.lumsmp.client.hud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import tr.lumsmp.client.ui.Draw;

/**
 * HUD düzeni: parçayı sürükle (kenarlara, ortaya ve diğer parçalara yapışır), tekerlekle büyüt/küçült,
 * sağ tıkla kapat.
 */
public final class HudDragScreen extends Screen {
	private static final int SNAP = 5, ACCENT = 0xFFFFB627;
	private final Screen parent;
	private Module dragged;
	private int offsetX, offsetY;
	private Integer guideX, guideY;

	public HudDragScreen(Screen parent) {
		super(Component.literal("HUD düzeni"));
		this.parent = parent;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		HudConfig.save();
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		g.fill(0, 0, width, height, 0x73050509);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		if (guideX != null) g.fill(guideX, 0, guideX + 1, height, 0xB0FFB627);
		if (guideY != null) g.fill(0, guideY, width, guideY + 1, 0xB0FFB627);
		HudOverlay.elements(g, true);
		for (Module module : Module.values()) {
			int[] box = HudOverlay.bounds(module);
			if (box == null) continue;
			boolean active = module == dragged || dragged == null && inside(mouseX, mouseY, box);
			g.outline(box[0] - 1, box[1] - 1, box[2] + 2, box[3] + 2, active ? ACCENT : 0x70FFFFFF);
			if (active) {
				String label = module.label + "  %" + Math.round(module.scale * 100);
				int labelY = box[1] > 14 ? box[1] - 13 : box[1] + box[3] + 3;
				int labelX = Math.min(box[0], width - Draw.width(label) - 10);
				Draw.rounded(g, labelX, labelY, Draw.width(label) + 8, 11, 4, ACCENT);
				Draw.text(g, label, labelX + 4, labelY + 1, 0xFF1A1300);
			}
		}
		String hint = "Sürükle · Tekerlek: boyut · Sağ tık: kapat";
		Draw.rounded(g, width / 2 - Draw.width(hint) / 2 - 8, height / 2 - 30, Draw.width(hint) + 16, 16, 8, 0xE0111118);
		Draw.center(g, hint, width / 2, height / 2 - 26, 0xFFF5F5F7);
		button(g, width / 2 - 78, height / 2 - 8, "Sıfırla", false, mouseX, mouseY);
		button(g, width / 2 + 4, height / 2 - 8, "Bitti", true, mouseX, mouseY);
	}

	private void button(GuiGraphicsExtractor g, int x, int y, String label, boolean primary, int mouseX, int mouseY) {
		boolean hover = mouseX >= x && mouseX < x + 74 && mouseY >= y && mouseY < y + 20;
		Draw.rounded(g, x, y, 74, 20, 7, primary ? hover ? 0xFFFFC654 : ACCENT : hover ? 0xFF2D2D3A : 0xF01B1B25);
		Draw.center(g, label, x + 37, y + 6, primary ? 0xFF1A1300 : 0xFFF5F5F7);
	}

	private static boolean inside(double x, double y, int[] box) {
		return x >= box[0] && x < box[0] + box[2] && y >= box[1] && y < box[1] + box[3];
	}

	private Module under(double x, double y) {
		Module found = null;
		for (Module module : Module.values()) {
			int[] box = HudOverlay.bounds(module);
			if (box != null && inside(x, y, box)) found = module;
		}
		return found;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double x = event.x(), y = event.y();
		if (event.button() == 0 && y >= height / 2.0 - 8 && y < height / 2.0 + 12) {
			if (x >= width / 2.0 - 78 && x < width / 2.0 - 4) {
				HudConfig.resetLayout();
				return true;
			}
			if (x >= width / 2.0 + 4 && x < width / 2.0 + 78) {
				onClose();
				return true;
			}
		}
		Module module = under(x, y);
		if (module == null) return false;
		if (event.button() == 1) {
			module.on = false;
			HudConfig.save();
		} else if (event.button() == 0) {
			int[] box = HudOverlay.bounds(module);
			dragged = module;
			offsetX = (int) x - box[0];
			offsetY = (int) y - box[1];
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		int[] box = dragged == null ? null : HudOverlay.bounds(dragged);
		if (box == null) return false;
		guideX = null;
		guideY = null;
		int x = Math.clamp(snap((int) event.x() - offsetX, box[2], width, true), 0, Math.max(0, width - box[2]));
		int y = Math.clamp(snap((int) event.y() - offsetY, box[3], height, false), 0, Math.max(0, height - box[3]));
		// Parçanın ortası hangi üçte birdeyse o kenara bağlanır.
		dragged.anchorX = third(x + box[2] / 2, width);
		dragged.anchorY = third(y + box[3] / 2, height);
		dragged.dx = x - Math.round(dragged.anchorX * (width - box[2]));
		dragged.dy = y - Math.round(dragged.anchorY * (height - box[3]));
		return true;
	}

	private static float third(int middle, int screen) {
		return middle < screen / 3 ? 0f : middle > screen * 2 / 3 ? 1f : .5f;
	}

	/** Sol/üst kenarı, ortayı ya da sağ/alt kenarı bir kılavuz çizgisine yaklaştırır. */
	private int snap(int start, int size, int screen, boolean horizontal) {
		java.util.List<Integer> lines = new java.util.ArrayList<>(java.util.List.of(HudOverlay.MARGIN, screen / 2, screen - HudOverlay.MARGIN));
		for (Module module : Module.values()) {
			int[] box = module == dragged ? null : HudOverlay.bounds(module);
			if (box == null) continue;
			int from = horizontal ? box[0] : box[1], length = horizontal ? box[2] : box[3];
			lines.add(from);
			lines.add(from + length);
		}
		for (int line : lines) {
			for (int part : new int[] {0, size / 2, size}) {
				if (Math.abs(start + part - line) > SNAP) continue;
				if (horizontal) guideX = Math.min(line, screen - 1);
				else guideY = Math.min(line, screen - 1);
				return line - part;
			}
		}
		return start;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragged == null) return false;
		dragged = null;
		guideX = null;
		guideY = null;
		HudConfig.save();
		return true;
	}

	/** Boyut ekran pikseli adımlarıyla değişir (piksel yazı bozulmasın). */
	static float step(float scale, int direction) {
		float gui = (float) net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScale();
		int pixels = Math.round(Draw.crisp(scale) * gui) + direction;
		return Math.clamp(pixels / gui, .6f, 2f);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		Module module = under(mouseX, mouseY);
		if (module == null || scrollY == 0) return false;
		module.scale = step(module.scale, scrollY > 0 ? 1 : -1);
		HudConfig.save();
		return true;
	}
}
