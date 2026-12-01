package tr.lumsmp.client.hud;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import tr.lumsmp.client.ui.Draw;
import tr.lumsmp.client.ui.Icon;

/** Ekrandaki HUD parçaları. Her parça ayrı yer, ölçek ve arka plan ayarına sahiptir. */
public final class HudOverlay {
	static final int MARGIN = 4;
	private static final int PANEL = 0xB4101018, VALUE = 0xFFF5F5F7, LABEL = 0xFF9D9DAA, ACCENT = 0xFFFFC94D;
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
	private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
	private static final Deque<Long> LEFT = new ArrayDeque<>();
	private static final Deque<Long> RIGHT = new ArrayDeque<>();
	private static final Map<Module, int[]> BOUNDS = new EnumMap<>(Module.class);
	private static boolean sprinting;

	private HudOverlay() {}

	public static synchronized void recordClick(int button) {
		if (button == 0) LEFT.addLast(System.currentTimeMillis());
		else if (button == 1) RIGHT.addLast(System.currentTimeMillis());
	}

	private static synchronized int[] cps() {
		long cutoff = System.currentTimeMillis() - 1000;
		while (!LEFT.isEmpty() && LEFT.peekFirst() < cutoff) LEFT.pollFirst();
		while (!RIGHT.isEmpty() && RIGHT.peekFirst() < cutoff) RIGHT.pollFirst();
		return new int[] {LEFT.size(), RIGHT.size()};
	}

	/** Parçanın ekrandaki yeri (x, y, genişlik, yükseklik) — düzenleyici için. */
	static int[] bounds(Module module) {
		return BOUNDS.get(module);
	}

	/** Oyunun HUD'u çizilirken. Düzenleyici açıkken parçaları ekranın kendisi çizer. */
	public static void render(GuiGraphicsExtractor g) {
		HudConfig.load();
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) return;
		autoSprint(mc);
		MediaWatcher.require(Module.MUSIC.on);
		var screen = mc.gui.screen();
		if (screen != null && !(screen instanceof net.minecraft.client.gui.screens.ChatScreen)) return;
		elements(g, false);
	}

	private static void autoSprint(Minecraft mc) {
		boolean wanted = Module.SPRINT.on && mc.gui.screen() == null && mc.options.keyUp.isDown();
		// Koşu tuşunu basılı tutar: açlık, eğilme ve su kurallarını oyun kendisi uygular.
		if (wanted) mc.options.keySprint.setDown(true);
		else if (sprinting) mc.options.keySprint.setDown(false);
		sprinting = wanted;
	}

	static void elements(GuiGraphicsExtractor g, boolean editing) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer player = mc.player;
		if (player == null) return;
		BOUNDS.clear();
		for (Module module : Module.values()) {
			if (!module.element || !module.on) continue;
			int[] size = measure(module, player, editing);
			if (size == null) continue;
			float scale = Draw.crisp(module.scale);
			int width = Math.round(size[0] * scale), height = Math.round(size[1] * scale);
			int x = Math.clamp(Math.round(module.anchorX * (g.guiWidth() - width)) + module.dx, 0, Math.max(0, g.guiWidth() - width));
			int y = Math.clamp(Math.round(module.anchorY * (g.guiHeight() - height)) + module.dy, 0, Math.max(0, g.guiHeight() - height));
			BOUNDS.put(module, new int[] {x, y, width, height});
			g.pose().pushMatrix().translate(x, y).scale(scale);
			Draw.shadow = !module.background;
			paint(g, module, player, size[0], size[1], editing);
			Draw.shadow = false;
			g.pose().popMatrix();
		}
	}

	private static List<String[]> lines(Module module, LocalPlayer player) {
		Minecraft mc = Minecraft.getInstance();
		List<String[]> lines = new ArrayList<>();
		switch (module) {
			case FPS -> lines.add(new String[] {String.valueOf(mc.getFps()), "FPS"});
			case PING -> {
				int ping = ping(mc, player);
				lines.add(new String[] {ping < 0 ? "—" : String.valueOf(ping), "ms"});
			}
			case COORDS -> lines.add(new String[] {(int) Math.floor(player.getX()) + "  " + (int) Math.floor(player.getY()) + "  "
					+ (int) Math.floor(player.getZ()), direction(player.getYRot())});
			case CPS -> {
				int[] clicks = cps();
				lines.add(new String[] {clicks[0] + " · " + clicks[1], "CPS"});
			}
			case CLOCK -> lines.add(new String[] {LocalTime.now().format(TIME), ""});
			default -> { }
		}
		return lines;
	}

	private static int[] measure(Module module, LocalPlayer player, boolean editing) {
		return switch (module) {
			case MUSIC -> MediaWatcher.track() != null || editing ? new int[] {150, 40} : null;
			case ARMOR -> {
				int count = armor(player).size();
				if (count == 0) count = editing ? 4 : 0;
				yield count == 0 ? null : new int[] {50, count * 18 + 6};
			}
			case KEYS -> new int[] {64, 80};
			default -> {
				String[] line = lines(module, player).get(0);
				yield new int[] {Draw.width(line[0]) + (line[1].isEmpty() ? 0 : Draw.width(line[1]) + 5) + 11, 15};
			}
		};
	}

	private static void paint(GuiGraphicsExtractor g, Module module, LocalPlayer player, int w, int h, boolean editing) {
		if (module.background && module != Module.KEYS) Draw.rounded(g, 0, 0, w, h, module == Module.MUSIC ? 7 : 5, PANEL);
		switch (module) {
			case MUSIC -> music(g, w);
			case ARMOR -> armorList(g, player, editing);
			case KEYS -> keys(g, module.background);
			default -> {
				String[] line = lines(module, player).get(0);
				Draw.text(g, line[0], 6, 4, VALUE);
				if (!line[1].isEmpty()) Draw.text(g, line[1], 11 + Draw.width(line[0]), 4, LABEL);
			}
		}
	}

	private static void music(GuiGraphicsExtractor g, int w) {
		MediaWatcher.Track track = MediaWatcher.track();
		// Yeni şarkıda kart içeriği sağdan kayarak gelir.
		float enter = Math.clamp((System.currentTimeMillis() - MediaWatcher.changedAt()) / 350f, 0f, 1f);
		enter = 1 - (1 - enter) * (1 - enter) * (1 - enter);
		if (track != null && MediaWatcher.hasArt()) {
			g.blit(RenderPipelines.GUI_TEXTURED, MediaWatcher.ART, 5, 5, 0, 0, 30, 30, 96, 96, 96, 96);
		} else {
			Draw.rounded(g, 5, 5, 30, 30, 5, 0xFF2A2A36);
			Draw.icon(g, Icon.NOTE, 11, 11, 18, ACCENT);
		}
		String title = track == null ? "Şarkı adı" : track.title();
		String artist = track == null ? "Sanatçı" : track.artist();
		int shift = Math.round((1 - enter) * 12);
		float before = Draw.opacity;
		Draw.opacity *= .2f + .8f * enter;
		g.enableScissor(40, 0, w - 4, 40);
		Draw.text(g, Draw.fit(title, w - 48), 41 + shift, 7, VALUE);
		Draw.text(g, Draw.fit(artist, w - 48), 41 + shift, 18, LABEL);
		g.disableScissor();
		Draw.opacity = before;
		double duration = track == null ? 1 : track.duration();
		double part = track == null ? .4 : duration > 0 ? Math.clamp(track.now() / duration, 0, 1) : 0;
		int bar = w - 48;
		Draw.rounded(g, 41, 31, bar, 3, 1, 0x40FFFFFF);
		Draw.rounded(g, 41, 31, Math.max(2, (int) (bar * part)), 3, 1, track == null || track.playing() ? ACCENT : LABEL);
	}

	private static List<ItemStack> armor(LocalPlayer player) {
		List<ItemStack> list = new ArrayList<>();
		for (EquipmentSlot slot : ARMOR) {
			ItemStack stack = player.getItemBySlot(slot);
			if (!stack.isEmpty()) list.add(stack);
		}
		return list;
	}

	private static void armorList(GuiGraphicsExtractor g, LocalPlayer player, boolean editing) {
		List<ItemStack> list = armor(player);
		if (list.isEmpty() && editing) {
			for (int i = 0; i < 4; i++) {
				Draw.icon(g, Icon.SHIELD, 6, 5 + i * 18, 12, LABEL);
				Draw.text(g, "100", 24, 6 + i * 18, VALUE);
			}
			return;
		}
		int y = 4;
		for (ItemStack stack : list) {
			g.item(stack, 3, y);
			if (stack.isDamageableItem()) {
				int left = stack.getMaxDamage() - stack.getDamageValue();
				float part = left / (float) stack.getMaxDamage();
				Draw.text(g, String.valueOf(left), 23, y + 3, part > .5f ? 0xFF4ADE80 : part > .2f ? 0xFFFACC15 : 0xFFF87171);
			}
			y += 18;
		}
	}

	private static void keys(GuiGraphicsExtractor g, boolean background) {
		var options = Minecraft.getInstance().options;
		key(g, 22, 0, 20, 20, "W", options.keyUp.isDown(), background);
		key(g, 0, 22, 20, 20, "A", options.keyLeft.isDown(), background);
		key(g, 22, 22, 20, 20, "S", options.keyDown.isDown(), background);
		key(g, 44, 22, 20, 20, "D", options.keyRight.isDown(), background);
		key(g, 0, 44, 31, 20, "Sol", options.keyAttack.isDown(), background);
		key(g, 33, 44, 31, 20, "Sağ", options.keyUse.isDown(), background);
		key(g, 0, 66, 64, 14, "", options.keyJump.isDown(), background);
		Draw.rounded(g, 20, 72, 24, 2, 1, options.keyJump.isDown() ? 0xFF15151D : VALUE);
	}

	private static void key(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean down, boolean background) {
		if (down) Draw.rounded(g, x, y, w, h, 5, 0xF0F5F5F7);
		else if (background) Draw.rounded(g, x, y, w, h, 5, PANEL);
		if (!label.isEmpty()) Draw.center(g, label, x + w / 2, y + 5, down ? 0xFF15151D : VALUE);
	}

	public static void renderCrosshair(GuiGraphicsExtractor g) {
		if (Minecraft.getInstance().gui.screen() != null) return;
		crosshair(g, g.guiWidth() / 2, g.guiHeight() / 2, HudConfig.crosshairStyle,
				HudConfig.CROSSHAIR_COLORS[HudConfig.crosshairColor]);
	}

	static void crosshair(GuiGraphicsExtractor g, int cx, int cy, int style, int color) {
		int shadow = 0x90000000;
		switch (style) {
			case 0 -> {
				Draw.rect(g, cx - 2, cy - 2, 4, 4, shadow);
				Draw.rect(g, cx - 1, cy - 1, 2, 2, color);
			}
			case 1 -> {
				Draw.rect(g, cx - 5, cy, 4, 1, color);
				Draw.rect(g, cx + 2, cy, 4, 1, color);
				Draw.rect(g, cx, cy - 5, 1, 4, color);
				Draw.rect(g, cx, cy + 2, 1, 4, color);
			}
			case 2 -> {
				Draw.rect(g, cx - 2, cy - 4, 5, 1, color);
				Draw.rect(g, cx - 2, cy + 4, 5, 1, color);
				Draw.rect(g, cx - 4, cy - 2, 1, 5, color);
				Draw.rect(g, cx + 4, cy - 2, 1, 5, color);
				for (int[] d : new int[][] {{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) Draw.rect(g, cx + d[0], cy + d[1], 1, 1, color);
				Draw.rect(g, cx, cy, 1, 1, color);
			}
			default -> {
				Draw.rect(g, cx - 3, cy - 3, 7, 1, color);
				Draw.rect(g, cx - 3, cy + 3, 7, 1, color);
				Draw.rect(g, cx - 3, cy - 2, 1, 5, color);
				Draw.rect(g, cx + 3, cy - 2, 1, 5, color);
			}
		}
	}

	private static int ping(Minecraft mc, LocalPlayer player) {
		ClientPacketListener connection = mc.getConnection();
		PlayerInfo info = connection == null ? null : connection.getPlayerInfo(player.getUUID());
		return info == null ? -1 : info.getLatency();
	}

	private static String direction(float yaw) {
		String[] names = {"Güney", "Güneybatı", "Batı", "Kuzeybatı", "Kuzey", "Kuzeydoğu", "Doğu", "Güneydoğu"};
		return names[Math.floorMod(Math.round(yaw / 45f), 8)];
	}
}
