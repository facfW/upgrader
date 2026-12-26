package dev.upgrader.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;

import dev.upgrader.UpgradeMath;
import dev.upgrader.UpgradeRequestPayload;
import dev.upgrader.ValueTable;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Экран рулетки. Все линии и фигуры рисуются на "мелкой сетке" (4 деления на 1 пиксель GUI),
 * поэтому края получаются тонкими и плавными, а не крупными пикселями.
 *
 * Управление: ЛКМ — выбрать/перетащить предмет, ПКМ — закрыть (в поиске — назад).
 * В Minecraft 26.3 кнопки мыши нумеруются по SDL: левая = 1, правая = 3.
 */
public class UpgraderScreen extends Screen {
	static UpgraderScreen current;

	// ---------- цвета (ARGB) ----------
	private static final int C_PANEL_TOP = 0xFF121E1A;
	private static final int C_PANEL_BOT = 0xFF080D0B;
	private static final int C_EDGE = 0xFF2A3F37;
	private static final int C_CORNER = 0xFF8FD84C;
	private static final int C_FRAME_EDGE = 0xFF22342E;
	private static final int C_FRAME_TOP = 0xFF131F1B;
	private static final int C_FRAME_BOT = 0xFF0C1411;
	private static final int C_BOX_EDGE = 0xFF33453F;
	private static final int C_ORN = 0xFF1C2D27;
	private static final int C_CELL_EDGE = 0xFF1B2923;
	private static final int C_CELL = 0xFF0D1512;
	private static final int C_GREEN = 0xFF6FE07A;
	private static final int C_SELECT = 0xFF7FE05A;
	private static final int C_TEXT = 0xFFE6F2EC;
	private static final int C_DIM = 0xFF8BA89B;
	private static final int C_LOSE = 0xFFE5534B;
	private static final int C_TRACK = 0xFF16211D;
	private static final int C_DISC = 0xFF0A100E;
	private static final int C_ARC_A = 0xFFC9D43A;
	private static final int C_ARC_B = 0xFF4FD66F;
	private static final int C_BTN_EDGE = 0xFF2A3A34;
	private static final int C_BTN_TOP = 0xFF182420;
	private static final int C_BTN_BOT = 0xFF0F1815;
	private static final int C_BTN_HTOP = 0xFF22332D;
	private static final int C_BTN_HBOT = 0xFF172420;
	private static final int C_BTN_OFF_TXT = 0xFF55655E;
	private static final int C_PRI_EDGE = 0xFFC2D43A;
	private static final int C_PRI_TOP = 0xFFA3B52C;
	private static final int C_PRI_BOT = 0xFF7D8E1F;
	private static final int C_PRI_HTOP = 0xFFB6C93A;
	private static final int C_PRI_HBOT = 0xFF8FA226;
	private static final int C_PRI_OFF_EDGE = 0xFF3A3F18;
	private static final int C_PRI_OFF_TOP = 0xFF454B1A;
	private static final int C_PRI_OFF_BOT = 0xFF30350F;

	// ---------- геометрия окна (локальные координаты) ----------
	private static final int W = 250;
	private static final int H = 232;

	private static final int F_W = 66;
	private static final int F_H = 76;
	private static final int F_Y = 22;
	private static final int LF_X = 10;
	private static final int RF_X = W - 10 - F_W;
	private static final int BOX = 24;

	private static final int CX = W / 2;
	private static final int CY = 62;

	private static final int INV_X = (W - 9 * 18) / 2;
	private static final int INV_Y = 146;

	// поиск
	private static final int COLS = 11;
	private static final int ROWS = 7;
	private static final int GRID_X = 16;
	private static final int GRID_Y = 52;
	private static final int SB_X = GRID_X + COLS * 18 + 5;
	private static final int SB_W = 10;

	// масштаб и положение окна на экране (считаются в init)
	private double s = 1.0;
	private double ox;
	private double oy;

	// ---------- состояние ----------
	private boolean searchMode = false;

	private int srcSlot = -1;
	private Item srcItem = null;
	private ItemStack srcSnapshot = ItemStack.EMPTY;
	private int srcCount = 1;

	private Item target = null;
	private int tgtCount = 1;

	private String searchText = "";
	private EditBox searchBox;
	private final List<Entry> all = buildEntries();
	private List<Entry> filtered = new ArrayList<>();
	private int scrollRow = 0;

	private final List<Btn> buttons = new ArrayList<>();

	// перетаскивание
	private int dragSlot = -1;

	// ---------- анимация ----------
	private static final int PH_IDLE = 0;
	private static final int PH_WAIT = 1;
	private static final int PH_SETTLE = 2;
	private static final int PH_DONE = 3;
	private int phase = PH_IDLE;
	private long t0;
	private double a0;
	private double dist;
	private double finalAngle;
	private double lockedChance;
	private boolean lastSuccess;

	private record Entry(Item item, ItemStack stack, String name, String lower, String path) {
	}

	private static class Btn {
		final int x, y, w, h;
		final String label;
		final Runnable action;
		final BooleanSupplier enabled;
		final boolean primary;
		final int textColor;

		Btn(int x, int y, int w, int h, String label, boolean primary, int textColor,
				BooleanSupplier enabled, Runnable action) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.label = label;
			this.primary = primary;
			this.textColor = textColor;
			this.enabled = enabled;
			this.action = action;
		}

		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	public UpgraderScreen() {
		super(Component.literal("Item Upgrader"));
		refilter();
	}

	/** Левая кнопка мыши (в 26.3 нумерация SDL: левая = 1, правая = 3). */
	private static boolean isLeft(int button) {
		return button == 1;
	}

	// =====================================================================
	// Построение интерфейса
	// =====================================================================

	private int holeH() {
		return (int) Math.ceil(16.0 / s);
	}

	@Override
	protected void init() {
		current = this;

		// окно занимает не больше ~70% высоты экрана
		s = Math.min(1.0, Math.min(0.70 * this.height / H, 0.95 * this.width / W));
		s = Math.max(0.75, s);
		ox = (this.width - W * s) / 2.0;
		oy = (this.height - H * s) / 2.0;

		if (searchMode) {
			int sx = (int) Math.round(ox + 32 * s);
			int sy = (int) Math.round(oy + 22 * s);
			int sw = (int) Math.round((W - 10 - 18 - 32) * s);
			searchBox = new EditBox(this.font, sx, sy, sw, 16, Component.literal("Поиск"));
			searchBox.setMaxLength(40);
			searchBox.setValue(searchText);
			searchBox.setHint(Component.literal("Поиск предмета"));
			searchBox.setResponder(str -> {
				searchText = str;
				refilter();
			});
			this.addRenderableWidget(searchBox);
			searchBox.setFocused(true);
		}
		buildButtons();
	}

	private void buildButtons() {
		buttons.clear();

		if (searchMode) {
			int hh = holeH();
			buttons.add(new Btn(W - 10 - 16, 21, 14, hh + 2, "x", false, C_TEXT, () -> true, () -> {
				if (searchBox != null) {
					searchBox.setValue("");
				}
			}));
			// стрелки полосы прокрутки
			buttons.add(new Btn(SB_X, GRID_Y, SB_W, 10, "^", false, C_TEXT, () -> scrollRow > 0, () -> scrollRow--));
			buttons.add(new Btn(SB_X, GRID_Y + ROWS * 18 - 10, SB_W, 10, "v", false, C_TEXT,
					() -> scrollRow < maxScroll(), () -> scrollRow++));
			// низ: назад и страницы
			int by = GRID_Y + ROWS * 18 + 6;
			buttons.add(new Btn(10, by, 54, 14, "< Назад", false, C_TEXT, () -> true, () -> {
				searchMode = false;
				this.rebuildWidgets();
			}));
			buttons.add(new Btn(CX - 40, by, 16, 14, "<", false, C_TEXT, () -> scrollRow > 0,
					() -> scrollRow = Math.max(0, scrollRow - ROWS)));
			buttons.add(new Btn(CX + 24, by, 16, 14, ">", false, C_TEXT, () -> scrollRow < maxScroll(),
					() -> scrollRow = Math.min(maxScroll(), scrollRow + ROWS)));
			return;
		}

		// счётчики под слотами
		int by = F_Y + 60;
		int lx = LF_X + 4;
		buttons.add(new Btn(lx, by, 14, 12, "-", false, C_TEXT, () -> !busy() && srcItem != null,
				() -> srcCount = Math.max(1, srcCount - 1)));
		buttons.add(new Btn(lx + 16, by, 14, 12, "+", false, C_TEXT, () -> !busy() && srcItem != null,
				() -> srcCount = Math.min(srcMax(), srcCount + 1)));
		buttons.add(new Btn(lx + 32, by, 26, 12, "Все", false, C_TEXT, () -> !busy() && srcItem != null,
				() -> srcCount = srcMax()));

		int rx = RF_X + 4;
		buttons.add(new Btn(rx, by, 14, 12, "-", false, C_TEXT, () -> !busy() && target != null,
				() -> tgtCount = Math.max(1, tgtCount - 1)));
		buttons.add(new Btn(rx + 16, by, 14, 12, "+", false, C_TEXT, () -> !busy() && target != null,
				() -> tgtCount = Math.min(tgtMax(), tgtCount + 1)));
		buttons.add(new Btn(rx + 32, by, 26, 12, "Макс", false, C_TEXT, () -> !busy() && target != null,
				() -> tgtCount = tgtMax()));

		// главная кнопка и быстрые кнопки
		int y = 113;
		buttons.add(new Btn(10, y, 100, 16, "УЛУЧШИТЬ", true, 0xFFF3F7DA, this::canUpgrade, this::startUpgrade));
		int x0 = 114;
		String[] mult = { "x2", "x4", "x8" };
		int[] mv = { 2, 4, 8 };
		for (int i = 0; i < 3; i++) {
			final int n = mv[i];
			buttons.add(new Btn(x0 + i * 21, y, 19, 16, mult[i], false, C_TEXT, () -> !busy() && target != null,
					() -> tgtCount = Math.min(tgtMax(), n)));
		}
		String[] pl = { "30%", "50%", "70%" };
		int[] pv = { 30, 50, 70 };
		int[] pc = { 0xFFFF6A4D, 0xFFE8E8E8, 0xFF6BE06B };
		for (int i = 0; i < 3; i++) {
			final int p = pv[i];
			buttons.add(new Btn(x0 + (3 + i) * 21, y, 19, 16, pl[i], false, pc[i],
					() -> !busy() && srcItem != null && target != null, () -> setChanceTarget(p / 100.0)));
		}
	}

	/** Подбирает количество ставки так, чтобы шанс был около p (если хватает предметов). */
	private void setChanceTarget(double p) {
		ItemStack st = stackAt(srcSlot);
		if (st.isEmpty() || target == null) {
			return;
		}
		double unit = ValueTable.valueOf(st);
		if (unit <= 0) {
			return;
		}
		double need = p * getValue() / (UpgradeMath.HOUSE_FACTOR * unit);
		srcCount = Math.max(1, Math.min(srcMax(), (int) Math.ceil(need)));
	}

	// =====================================================================
	// Логика
	// =====================================================================

	private boolean busy() {
		return phase == PH_WAIT || phase == PH_SETTLE;
	}

	private int srcMax() {
		Inventory inv = inventory();
		if (inv == null || srcSlot < 0) {
			return 1;
		}
		return Math.max(1, inv.getItem(srcSlot).getCount());
	}

	private int tgtMax() {
		return target == null ? 1 : Math.max(1, new ItemStack(target).getMaxStackSize());
	}

	private Inventory inventory() {
		return this.minecraft != null && this.minecraft.player != null ? this.minecraft.player.getInventory() : null;
	}

	private double giveValue() {
		Inventory inv = inventory();
		if (inv == null || srcSlot < 0) {
			return 0;
		}
		return ValueTable.valueOf(inv.getItem(srcSlot)) * srcCount;
	}

	private double getValue() {
		return target == null ? 0 : ValueTable.valueOf(target) * tgtCount;
	}

	private double currentChance() {
		if (srcItem == null || target == null) {
			return 0;
		}
		return UpgradeMath.chance(giveValue(), getValue());
	}

	private boolean canUpgrade() {
		return !busy() && srcItem != null && target != null && srcItem != target && srcSlot >= 0;
	}

	private void selectSource(int slot) {
		ItemStack st = stackAt(slot);
		if (!ValueTable.isAllowedSource(st)) {
			return;
		}
		srcSlot = slot;
		srcItem = st.getItem();
		srcCount = 1;
		phase = PH_IDLE;
	}

	private void clearSource() {
		srcSlot = -1;
		srcItem = null;
		srcCount = 1;
		phase = PH_IDLE;
	}

	private void selectTarget(Item item) {
		if (item == null || !ValueTable.isAllowedTarget(item)) {
			return;
		}
		target = item;
		tgtCount = 1;
		phase = PH_IDLE;
	}

	private void startUpgrade() {
		if (!canUpgrade()) {
			return;
		}
		Inventory inv = inventory();
		srcSnapshot = inv.getItem(srcSlot).copy();
		lockedChance = currentChance();
		phase = PH_WAIT;
		t0 = System.currentTimeMillis();
		ClientPlayNetworking.send(new UpgradeRequestPayload(
				srcSlot, srcCount, BuiltInRegistries.ITEM.getKey(target).toString(), tgtCount));
	}

	/** Вызывается, когда сервер прислал результат. chancePermille < 0 — сервер отклонил запрос. */
	void onResult(boolean success, int chancePermille) {
		if (chancePermille < 0) {
			phase = PH_IDLE;
			return;
		}
		lockedChance = chancePermille / 1000.0;
		lastSuccess = success;
		double now = pointerAngle();
		double lo = 0.12;
		double hi = 0.88;
		double frac = lo + Math.random() * (hi - lo);
		if (success) {
			finalAngle = frac * lockedChance * 360.0;
		} else {
			finalAngle = (lockedChance + frac * (1.0 - lockedChance)) * 360.0;
		}
		a0 = now;
		dist = (((finalAngle - a0) % 360.0) + 360.0) % 360.0 + 720.0;
		t0 = System.currentTimeMillis();
		phase = PH_SETTLE;
	}

	private double pointerAngle() {
		long now = System.currentTimeMillis();
		switch (phase) {
			case PH_WAIT:
				return ((now - t0) * 0.7) % 360.0;
			case PH_SETTLE: {
				double t = Math.min(1.0, (now - t0) / 2400.0);
				double e = 1.0 - Math.pow(1.0 - t, 3);
				if (t >= 1.0) {
					phase = PH_DONE;
				}
				return (a0 + dist * e) % 360.0;
			}
			case PH_DONE:
				return finalAngle;
			default:
				return 0;
		}
	}

	private void validateSelection() {
		if (busy() || srcSlot < 0) {
			return;
		}
		Inventory inv = inventory();
		if (inv == null) {
			return;
		}
		ItemStack st = inv.getItem(srcSlot);
		if (st.isEmpty() || st.getItem() != srcItem) {
			if (phase != PH_DONE) {
				srcSlot = -1;
				srcItem = null;
				srcCount = 1;
			}
		} else {
			srcCount = Math.max(1, Math.min(srcCount, st.getCount()));
		}
	}

	private void refilter() {
		String q = searchText.trim().toLowerCase(Locale.ROOT);
		filtered = new ArrayList<>();
		for (Entry e : all) {
			if (q.isEmpty() || e.lower.contains(q) || e.path.contains(q)) {
				filtered.add(e);
			}
		}
		scrollRow = 0;
	}

	private int totalRows() {
		return (filtered.size() + COLS - 1) / COLS;
	}

	private int maxScroll() {
		return Math.max(0, totalRows() - ROWS);
	}

	private static List<Entry> buildEntries() {
		List<Entry> list = new ArrayList<>();
		for (Item item : BuiltInRegistries.ITEM) {
			if (!ValueTable.isAllowedTarget(item)) {
				continue;
			}
			ItemStack st = new ItemStack(item);
			String name = st.getHoverName().getString();
			String path = BuiltInRegistries.ITEM.getKey(item).getPath();
			list.add(new Entry(item, st, name, name.toLowerCase(Locale.ROOT), path));
		}
		list.sort(Comparator.comparing(Entry::lower));
		return list;
	}

	// =====================================================================
	// Координаты
	// =====================================================================

	private double lx(double screenX) {
		return (screenX - ox) / s;
	}

	private double ly(double screenY) {
		return (screenY - oy) / s;
	}

	private static boolean inRect(double x, double y, int rx, int ry, int rw, int rh) {
		return x >= rx && x < rx + rw && y >= ry && y < ry + rh;
	}

	private boolean overLeftSlot(double x, double y) {
		return inRect(x, y, LF_X, F_Y, F_W, F_H - 16);
	}

	private boolean overRightSlot(double x, double y) {
		return inRect(x, y, RF_X, F_Y, F_W, F_H - 16);
	}

	/** Номер слота инвентаря под точкой (локальные координаты) или -1. */
	private int invSlotAt(double x, double y) {
		for (int r = 0; r < 4; r++) {
			for (int c = 0; c < 9; c++) {
				int sx = INV_X + c * 18;
				int sy = INV_Y + r * 18 + (r == 3 ? 4 : 0);
				if (inRect(x, y, sx, sy, 18, 18)) {
					return r < 3 ? 9 + r * 9 + c : c;
				}
			}
		}
		return -1;
	}

	// =====================================================================
	// Рисование на мелкой сетке (1 деление = 1/4 пикселя GUI)
	// =====================================================================

	private static int lerp(int a, int b, double t) {
		t = Math.max(0, Math.min(1, t));
		int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
		int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
		int r = (int) Math.round(ar + (br - ar) * t);
		int gg = (int) Math.round(ag + (bg - ag) * t);
		int bl = (int) Math.round(ab + (bb - ab) * t);
		return 0xFF000000 | (r << 16) | (gg << 8) | bl;
	}

	private static int q(double v) {
		return (int) Math.round(v * 4.0);
	}

	/** Прямоугольник с дробными координатами (в пикселях GUI). */
	private void rect(GuiGraphicsExtractor g, double x, double y, double w, double h, int col) {
		var p = g.pose();
		p.pushMatrix();
		p.scale(0.25f, 0.25f);
		g.fill(q(x), q(y), q(x + w), q(y + h), col);
		p.popMatrix();
	}

	/** Скруглённый прямоугольник одним цветом. */
	private void rrect(GuiGraphicsExtractor g, double x, double y, double w, double h, double r, int col) {
		var p = g.pose();
		p.pushMatrix();
		p.scale(0.25f, 0.25f);
		int X = q(x), Y = q(y), Wd = q(w), Hd = q(h);
		int R = Math.max(0, Math.min(q(r), Math.min(Wd, Hd) / 2));
		if (R == 0) {
			g.fill(X, Y, X + Wd, Y + Hd, col);
		} else {
			g.fill(X, Y + R, X + Wd, Y + Hd - R, col);
			for (int i = 0; i < R; i++) {
				double dy = R - i - 0.5;
				int inset = R - (int) Math.round(Math.sqrt(R * R - dy * dy));
				g.fill(X + inset, Y + i, X + Wd - inset, Y + i + 1, col);
				g.fill(X + inset, Y + Hd - 1 - i, X + Wd - inset, Y + Hd - i, col);
			}
		}
		p.popMatrix();
	}

	/** Скруглённый прямоугольник с вертикальным градиентом; hole = {x,y,w,h} в мелких единицах или null. */
	private void rrectGrad(GuiGraphicsExtractor g, double x, double y, double w, double h, double r,
			int c1, int c2, int[] hole) {
		var p = g.pose();
		p.pushMatrix();
		p.scale(0.25f, 0.25f);
		int X = q(x), Y = q(y), Wd = q(w), Hd = q(h);
		int R = Math.max(0, Math.min(q(r), Math.min(Wd, Hd) / 2));
		int row = 0;
		while (row < Hd) {
			boolean corner = row < R || row >= Hd - R;
			int step = corner ? 1 : Math.max(1, Math.min(4, Hd - R - row));
			int inset = 0;
			if (row < R) {
				double dy = R - row - 0.5;
				inset = R - (int) Math.round(Math.sqrt(R * R - dy * dy));
			} else if (row >= Hd - R) {
				int i = Hd - 1 - row;
				double dy = R - i - 0.5;
				inset = R - (int) Math.round(Math.sqrt(R * R - dy * dy));
			}
			int col = lerp(c1, c2, Hd <= 1 ? 0 : (row + step / 2.0) / Hd);
			int y0 = Y + row;
			int y1 = y0 + step;
			int x0 = X + inset;
			int x1 = X + Wd - inset;
			if (hole != null && y1 > hole[1] && y0 < hole[1] + hole[3]) {
				if (hole[0] > x0) {
					g.fill(x0, y0, Math.min(hole[0], x1), y1, col);
				}
				if (hole[0] + hole[2] < x1) {
					g.fill(Math.max(hole[0] + hole[2], x0), y0, x1, y1, col);
				}
			} else {
				g.fill(x0, y0, x1, y1, col);
			}
			row += step;
		}
		p.popMatrix();
	}

	/** Рамка + градиентная заливка. */
	private void panel(GuiGraphicsExtractor g, double x, double y, double w, double h, double r,
			int edge, int top, int bot, int[] hole) {
		rrectGrad(g, x, y, w, h, r, edge, edge, hole);
		rrectGrad(g, x + 0.5, y + 0.5, w - 1, h - 1, Math.max(0, r - 0.5), top, bot, hole);
	}

	private void diamond(GuiGraphicsExtractor g, double cx, double cy, int col) {
		var p = g.pose();
		p.pushMatrix();
		p.translate((float) cx, (float) cy);
		p.rotate((float) (Math.PI / 4));
		p.scale(0.25f, 0.25f);
		g.fill(-5, -5, 5, 5, col);
		p.popMatrix();
	}

	/** Кольцо из повёрнутых полосок. color(i) для i=0..steps-1, 0 — не рисовать. */
	private void ringSegments(GuiGraphicsExtractor g, double cx, double cy, double rIn, double rOut,
			int steps, IntUnaryOperator color) {
		var p = g.pose();
		p.pushMatrix();
		p.translate((float) cx, (float) cy);
		p.scale(0.25f, 0.25f);
		double thick = Math.max(2.0, Math.ceil(rOut * 4.0 * 2.0 * Math.PI / steps) + 1);
		int hi = (int) Math.ceil(thick / 2.0);
		for (int i = 0; i < steps; i++) {
			int col = color.applyAsInt(i);
			if (col == 0) {
				continue;
			}
			p.pushMatrix();
			p.rotate((float) (2.0 * Math.PI * i / steps - Math.PI / 2));
			g.fill(q(rIn), -hi, q(rOut), hi, col);
			p.popMatrix();
		}
		p.popMatrix();
	}

	private void magnifier(GuiGraphicsExtractor g, double cx, double cy, int col) {
		ringSegments(g, cx, cy, 3.0, 4.2, 48, i -> col);
		var p = g.pose();
		p.pushMatrix();
		p.translate((float) (cx + 3.0), (float) (cy + 3.0));
		p.rotate((float) (Math.PI / 4));
		p.scale(0.25f, 0.25f);
		g.fill(0, -2, 14, 2, col);
		p.popMatrix();
	}

	// =====================================================================
	// Отрисовка
	// =====================================================================

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		validateSelection();

		// если сервер не ответил за 5 секунд — не зависаем, сбрасываем ожидание
		if (phase == PH_WAIT && System.currentTimeMillis() - t0 > 5000) {
			phase = PH_IDLE;
		}

		// фон экрана и строка поиска (вне масштаба)
		super.extractRenderState(g, mouseX, mouseY, partialTick);

		var pose = g.pose();
		pose.pushMatrix();
		pose.translate((float) ox, (float) oy);
		pose.scale((float) s, (float) s);

		int mx = (int) Math.floor(lx(mouseX));
		int my = (int) Math.floor(ly(mouseY));

		int[] hole = null;
		if (searchMode) {
			hole = new int[] { q(32), q(22), q(W - 10 - 18 - 32), q(holeH()) };
		}
		panel(g, 0, 0, W, H, 5, C_EDGE, C_PANEL_TOP, C_PANEL_BOT, hole);
		if (searchMode) {
			drawSearchBar(g);
		}
		drawCorners(g);

		centered(g, searchMode ? "ПОИСК ПРЕДМЕТОВ" : "ITEM UPGRADER", CX, 7, C_TEXT);

		String hover = searchMode ? drawSearch(g, mx, my) : drawMain(g, mx, my);

		for (Btn b : buttons) {
			boolean en = b.enabled.getAsBoolean();
			boolean hov = en && b.contains(mx, my);
			int edge, top, bot, txt;
			if (b.primary) {
				edge = en ? C_PRI_EDGE : C_PRI_OFF_EDGE;
				top = !en ? C_PRI_OFF_TOP : (hov ? C_PRI_HTOP : C_PRI_TOP);
				bot = !en ? C_PRI_OFF_BOT : (hov ? C_PRI_HBOT : C_PRI_BOT);
				txt = en ? b.textColor : 0xFF7C8450;
			} else {
				edge = C_BTN_EDGE;
				top = hov ? C_BTN_HTOP : C_BTN_TOP;
				bot = hov ? C_BTN_HBOT : C_BTN_BOT;
				txt = en ? b.textColor : C_BTN_OFF_TXT;
			}
			panel(g, b.x, b.y, b.w, b.h, 2.5, edge, top, bot, null);
			centered(g, b.label, b.x + b.w / 2, b.y + (b.h - 8) / 2, txt);
		}

		if (searchMode) {
			if (hover != null) {
				centered(g, hover, CX, GRID_Y + ROWS * 18 + 24, C_TEXT);
			}
			centered(g, ((scrollRow / ROWS) + 1) + " / " + Math.max(1, (totalRows() + ROWS - 1) / ROWS),
					CX, GRID_Y + ROWS * 18 + 9, C_DIM);
		}

		// перетаскиваемый предмет рисуем поверх всего
		if (dragSlot >= 0) {
			ItemStack st = stackAt(dragSlot);
			if (!st.isEmpty()) {
				g.item(st, mx - 8, my - 8);
			}
		}

		pose.popMatrix();
	}

	private void drawCorners(GuiGraphicsExtractor g) {
		double in = 4.5;
		double len = 10;
		double t = 0.75;
		// левый верх
		rect(g, in, in, len, t, C_CORNER);
		rect(g, in, in, t, len, C_CORNER);
		// правый верх
		rect(g, W - in - len, in, len, t, C_CORNER);
		rect(g, W - in - t, in, t, len, C_CORNER);
		// левый низ
		rect(g, in, H - in - t, len, t, C_CORNER);
		rect(g, in, H - in - len, t, len, C_CORNER);
		// правый низ
		rect(g, W - in - len, H - in - t, len, t, C_CORNER);
		rect(g, W - in - t, H - in - len, t, len, C_CORNER);
	}

	private void drawFrame(GuiGraphicsExtractor g, int fx, int fy) {
		panel(g, fx, fy, F_W, F_H, 3.5, C_FRAME_EDGE, C_FRAME_TOP, C_FRAME_BOT, null);
		diamond(g, fx + 5, fy + 5, C_ORN);
		diamond(g, fx + F_W - 5, fy + 5, C_ORN);
		diamond(g, fx + 5, fy + F_H - 5, C_ORN);
		diamond(g, fx + F_W - 5, fy + F_H - 5, C_ORN);
	}

	private void drawItemBox(GuiGraphicsExtractor g, int bx, int by, int edge) {
		panel(g, bx, by, BOX, BOX, 3, edge, 0xFF0B1210, 0xFF070C0A, null);
	}

	private void cell(GuiGraphicsExtractor g, int x, int y, boolean selected) {
		rrect(g, x, y, 18, 18, 2, selected ? C_SELECT : C_CELL_EDGE);
		rrect(g, x + 0.5, y + 0.5, 17, 17, 1.6, C_CELL);
	}

	private String drawMain(GuiGraphicsExtractor g, int mx, int my) {
		String hover = null;

		// ----- левая рамка -----
		drawFrame(g, LF_X, F_Y);
		int lbx = LF_X + (F_W - BOX) / 2;
		boolean dropHover = dragSlot >= 0 && overLeftSlot(mx, my);
		drawItemBox(g, lbx, F_Y + 7, dropHover ? C_SELECT : C_BOX_EDGE);
		if (srcItem != null) {
			ItemStack shown = busy() || phase == PH_DONE ? srcSnapshot : stackAt(srcSlot);
			if (!shown.isEmpty()) {
				g.item(shown, lbx + 4, F_Y + 11);
			}
			centered(g, "Цена: " + fmt(giveValue()), LF_X + F_W / 2, F_Y + 36, C_TEXT);
			centered(g, "x" + srcCount, LF_X + F_W / 2, F_Y + 47, C_DIM);
		} else {
			rect(g, lbx + 11, F_Y + 13, 2, 10, C_DIM);
			rect(g, lbx + 7, F_Y + 17, 10, 2, C_DIM);
			centered(g, "перетащи", LF_X + F_W / 2, F_Y + 36, C_DIM);
			centered(g, "сюда", LF_X + F_W / 2, F_Y + 47, C_DIM);
		}

		// ----- правая рамка -----
		drawFrame(g, RF_X, F_Y);
		int rbx = RF_X + (F_W - BOX) / 2;
		boolean rHover = !busy() && overRightSlot(mx, my);
		drawItemBox(g, rbx, F_Y + 7, (rHover || (dragSlot >= 0 && overRightSlot(mx, my))) ? C_SELECT : C_BOX_EDGE);
		if (target != null) {
			g.item(new ItemStack(target), rbx + 4, F_Y + 11);
			centered(g, "Цена: " + fmt(getValue()), RF_X + F_W / 2, F_Y + 36, C_TEXT);
			centered(g, "x" + tgtCount, RF_X + F_W / 2, F_Y + 47, C_DIM);
		} else {
			magnifier(g, rbx + 11, F_Y + 17, C_GREEN);
			centered(g, "нажми для", RF_X + F_W / 2, F_Y + 36, C_DIM);
			centered(g, "поиска", RF_X + F_W / 2, F_Y + 47, C_DIM);
		}

		// ----- кольцо шанса -----
		boolean ready = srcItem != null && target != null;
		double chance = busy() || phase == PH_DONE ? lockedChance : currentChance();
		drawRing(g, ready ? chance : 0.0, pointerAngle(), phase != PH_IDLE);
		String pct = ready ? String.format(Locale.ROOT, "%.2f%%", chance * 100.0) : "--";
		centered(g, pct, CX, CY - 8, ready ? C_GREEN : C_DIM);
		centered(g, "шанс", CX, CY + 3, C_DIM);

		// ----- инвентарь -----
		g.text(this.font, "Инвентарь", INV_X, INV_Y - 11, C_DIM, false);
		Inventory inv = inventory();
		for (int r = 0; r < 4; r++) {
			for (int c = 0; c < 9; c++) {
				int slot = r < 3 ? 9 + r * 9 + c : c;
				int x = INV_X + c * 18;
				int y = INV_Y + r * 18 + (r == 3 ? 4 : 0);
				cell(g, x, y, slot == srcSlot);
				ItemStack st = inv == null ? ItemStack.EMPTY : inv.getItem(slot);
				if (!st.isEmpty() && slot != dragSlot) {
					g.item(st, x + 1, y + 1);
					g.itemDecorations(this.font, st, x + 1, y + 1);
				}
				if (inRect(mx, my, x, y, 18, 18)) {
					rrect(g, x + 0.5, y + 0.5, 17, 17, 1.6, 0x35FFFFFF);
					if (!st.isEmpty() && dragSlot < 0) {
						hover = st.getHoverName().getString() + "  (цена " + fmt(ValueTable.valueOf(st)) + ")";
					}
				}
			}
		}

		// ----- строка статуса -----
		if (hover != null) {
			centered(g, hover, CX, 102, C_TEXT);
		} else if (phase == PH_DONE) {
			centered(g, lastSuccess ? "ПОБЕДА!" : "Не повезло...", CX, 102, lastSuccess ? C_GREEN : C_LOSE);
		} else if (busy()) {
			centered(g, "Крутим...", CX, 102, C_DIM);
		} else if (!ready) {
			centered(g, "Перетащи предмет в левый слот", CX, 102, C_DIM);
		}
		return null;
	}

	private void drawSearchBar(GuiGraphicsExtractor g) {
		int hh = holeH();
		double top = 19;
		double bottom = 19 + hh + 6;
		int dark = 0xFF070C0A;
		// фон вокруг выреза и рамка
		rrect(g, 10, top, W - 20, bottom - top, 3, C_FRAME_EDGE);
		// заливка вокруг выреза (вырез остаётся прозрачным для виджета)
		rect(g, 10.5, top + 0.5, 21.5, bottom - top - 1, dark);
		rect(g, W - 28, top + 0.5, 17.5, bottom - top - 1, dark);
		rect(g, 32, top + 0.5, W - 28 - 32, 22 - top - 0.5, dark);
		rect(g, 32, 22 + hh, W - 28 - 32, bottom - 0.5 - (22 + hh), dark);
		magnifier(g, 21, 22 + hh / 2.0 - 1, 0xFFB9C9C1);
	}

	private String drawSearch(GuiGraphicsExtractor g, int mx, int my) {
		String hover = null;
		int startIdx = scrollRow * COLS;
		for (int i = 0; i < ROWS * COLS; i++) {
			int col = i % COLS;
			int row = i / COLS;
			int x = GRID_X + col * 18;
			int y = GRID_Y + row * 18;
			int idx = startIdx + i;
			Entry e = idx < filtered.size() ? filtered.get(idx) : null;
			cell(g, x, y, e != null && e.item == target);
			if (e != null) {
				g.item(e.stack, x + 1, y + 1);
				if (inRect(mx, my, x, y, 18, 18)) {
					rrect(g, x + 0.5, y + 0.5, 17, 17, 1.6, 0x35FFFFFF);
					hover = e.name + "  (цена " + fmt(ValueTable.valueOf(e.item)) + ")";
				}
			}
		}

		// полоса прокрутки
		int trackY = GRID_Y + 11;
		int trackH = ROWS * 18 - 22;
		rrect(g, SB_X, trackY, SB_W, trackH, 2.5, C_CELL_EDGE);
		rrect(g, SB_X + 0.5, trackY + 0.5, SB_W - 1, trackH - 1, 2.0, 0xFF0A100E);
		int total = Math.max(1, totalRows());
		int thumbH = Math.max(10, trackH * Math.min(ROWS, total) / total);
		int free = trackH - thumbH;
		int thumbY = trackY + (maxScroll() == 0 ? 0 : free * scrollRow / maxScroll());
		panel(g, SB_X + 1, thumbY, SB_W - 2, thumbH, 2, 0xFF3C524A, 0xFF2C3E37, 0xFF22312C, null);
		return hover;
	}

	/** Кольцо шанса: тёмный диск, дорожка, градиентная дуга, маркер сверху и вращающаяся стрелка. */
	private void drawRing(GuiGraphicsExtractor g, double chance, double pointerDeg, boolean showPointer) {
		var p = g.pose();
		p.pushMatrix();
		p.translate((float) CX, (float) CY);
		p.scale(0.25f, 0.25f);

		// диск (радиус 26 пикселей GUI = 104 мелких единицы)
		for (int dy = -104; dy < 104; dy += 2) {
			int half = (int) Math.round(Math.sqrt(104.0 * 104.0 - (dy + 1.0) * (dy + 1.0)));
			g.fill(-half, dy, half, dy + 2, C_DISC);
		}

		// дорожка и дуга шанса: 360 повёрнутых полосок
		int steps = 360;
		for (int i = 0; i < steps; i++) {
			double frac = (i + 0.5) / steps;
			int col = frac < chance ? lerp(C_ARC_A, C_ARC_B, chance <= 0 ? 0 : frac / chance) : C_TRACK;
			p.pushMatrix();
			p.rotate((float) (2.0 * Math.PI * i / steps - Math.PI / 2));
			g.fill(108, -2, 136, 2, col);
			g.fill(105, -2, 108, 2, 0xFF1C2B26);
			g.fill(136, -2, 139, 2, 0xFF1C2B26);
			p.popMatrix();
		}

		// маркер сверху: треугольник остриём вниз, прилегает к кольцу
		for (int k = 0; k < 24; k++) {
			double hw = (23 - k) * 0.55 + 1.0;
			g.fill((int) Math.round(-hw), -165 + k, (int) Math.round(hw), -164 + k, C_CORNER);
		}

		// вращающаяся стрелка: остриём к центру, снаружи кольца
		if (showPointer) {
			p.pushMatrix();
			p.rotate((float) (Math.toRadians(pointerDeg) - Math.PI / 2));
			for (int x = 142; x <= 178; x++) {
				int hw = (int) Math.round((x - 142) * 0.38);
				g.fill(x, -hw - 1, x + 1, hw + 1, 0xFFFFFFFF);
			}
			p.popMatrix();
		}
		p.popMatrix();
	}

	private void centered(GuiGraphicsExtractor g, String str, int cx, int y, int color) {
		g.text(this.font, str, cx - this.font.width(str) / 2, y, color, false);
	}

	private static String fmt(double v) {
		if (v >= 100) {
			return String.format(Locale.ROOT, "%.0f", v);
		}
		return String.format(Locale.ROOT, "%.1f", v);
	}

	private ItemStack stackAt(int slot) {
		Inventory inv = inventory();
		return inv == null || slot < 0 ? ItemStack.EMPTY : inv.getItem(slot);
	}

	// =====================================================================
	// Мышь
	// =====================================================================

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// любая кнопка, кроме левой: из поиска — назад, из главного окна — закрыть
		if (!isLeft(event.button())) {
			if (searchMode) {
				searchMode = false;
				this.rebuildWidgets();
			} else {
				this.onClose();
			}
			return true;
		}

		// строка поиска (координаты экрана, без пересчёта)
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		double mx = lx(event.x());
		double my = ly(event.y());

		for (Btn b : buttons) {
			if (b.contains(mx, my)) {
				if (b.enabled.getAsBoolean()) {
					b.action.run();
				}
				return true;
			}
		}
		if (busy()) {
			return true;
		}

		if (searchMode) {
			if (inRect(mx, my, GRID_X, GRID_Y, COLS * 18, ROWS * 18)) {
				int col = (int) ((mx - GRID_X) / 18);
				int row = (int) ((my - GRID_Y) / 18);
				int idx = (scrollRow + row) * COLS + col;
				if (idx < filtered.size()) {
					selectTarget(filtered.get(idx).item());
					searchMode = false;
					this.rebuildWidgets();
				}
			} else if (inRect(mx, my, SB_X, GRID_Y + 10, SB_W, ROWS * 18 - 20)) {
				// клик по дорожке прокрутки
				double f = (my - (GRID_Y + 10)) / (ROWS * 18 - 20);
				scrollRow = (int) Math.round(f * maxScroll());
			}
			return true;
		}

		// правый слот: открыть поиск
		if (overRightSlot(mx, my)) {
			searchMode = true;
			this.rebuildWidgets();
			return true;
		}

		// левый слот: клик очищает выбор
		if (overLeftSlot(mx, my)) {
			if (srcItem != null) {
				clearSource();
			}
			return true;
		}

		// инвентарь: начинаем перетаскивание (или обычный клик)
		int slot = invSlotAt(mx, my);
		if (slot >= 0 && ValueTable.isAllowedSource(stackAt(slot))) {
			dragSlot = slot;
		}
		return true;
	}

	/** Отпускание кнопки мыши: завершает перетаскивание предмета. */
	public boolean mouseReleased(MouseButtonEvent event) {
		if (isLeft(event.button()) && dragSlot >= 0) {
			double mx = lx(event.x());
			double my = ly(event.y());
			int slot = dragSlot;
			dragSlot = -1;
			if (!busy() && !searchMode) {
				if (overLeftSlot(mx, my) || invSlotAt(mx, my) == slot) {
					selectSource(slot);
				} else if (overRightSlot(mx, my)) {
					ItemStack st = stackAt(slot);
					if (!st.isEmpty()) {
						selectTarget(st.getItem());
					}
				}
			}
			return true;
		}
		return false;
	}

	/** Колесо мыши листает результаты поиска. */
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (searchMode && scrollY != 0) {
			scrollRow = Math.max(0, Math.min(maxScroll(), scrollRow - (int) Math.signum(scrollY)));
			return true;
		}
		return false;
	}

	/** Экран не должен ставить игру на паузу — иначе в одиночке сервер не ответит. */
	public boolean isPauseScreen() {
		return false;
	}

	public void removed() {
		if (current == this) {
			current = null;
		}
	}
}
