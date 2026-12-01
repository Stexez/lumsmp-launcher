package tr.lumsmp.client.hud;

import tr.lumsmp.client.ui.Icon;

/**
 * Menüde açılıp kapatılan her şey. {@code element} olanların ekranda sürüklenebilir bir yeri vardır: bir çapa
 * (yatayda ve dikeyde baş / orta / son) ve ona piksel uzaklığı. Çözünürlük değişince parça kenarında kalır,
 * komşuları da üst üste binmez.
 */
public enum Module {
	FPS("FPS", Icon.GAUGE, true, true, 0f, 0f, 4, 4),
	PING("Ping", Icon.PING, true, true, 0f, 0f, 4, 21),
	COORDS("Koordinat", Icon.PIN, true, true, 0f, 0f, 4, 38),
	CPS("Tık/sn", Icon.MOUSE, true, false, 0f, 0f, 4, 55),
	CLOCK("Saat", Icon.CLOCK, true, false, .5f, 0f, 0, 4),
	MUSIC("Müzik", Icon.NOTE, true, true, 1f, 0f, -4, 4),
	ARMOR("Zırh", Icon.SHIELD, true, false, 1f, .5f, -4, -36),
	KEYS("Tuşlar", Icon.KEYS, true, false, 1f, .5f, -4, 48),
	CROSSHAIR("Nişangâh", Icon.CROSSHAIR, false, false, 0f, 0f, 0, 0),
	ZOOM("Yakınlaş (C)", Icon.ZOOM, false, true, 0f, 0f, 0, 0),
	SPRINT("Oto koşu", Icon.SPRINT, false, false, 0f, 0f, 0, 0);

	public final String label;
	public final Icon icon;
	public final boolean element, defaultOn;
	private final float defaultAnchorX, defaultAnchorY;
	private final int defaultDx, defaultDy;

	public boolean on;
	public float anchorX, anchorY, scale = 1f;
	public int dx, dy;
	public boolean background = true;

	Module(String label, Icon icon, boolean element, boolean defaultOn, float anchorX, float anchorY, int dx, int dy) {
		this.label = label;
		this.icon = icon;
		this.element = element;
		this.defaultOn = defaultOn;
		this.defaultAnchorX = anchorX;
		this.defaultAnchorY = anchorY;
		this.defaultDx = dx;
		this.defaultDy = dy;
		reset();
	}

	public void reset() {
		on = defaultOn;
		resetPlace();
		background = true;
	}

	public void resetPlace() {
		anchorX = defaultAnchorX;
		anchorY = defaultAnchorY;
		dx = defaultDx;
		dy = defaultDy;
		scale = 1f;
	}
}
