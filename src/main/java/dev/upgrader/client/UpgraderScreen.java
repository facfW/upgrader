package dev.upgrader.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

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
 * Экран рулетки в стиле референса: тёмная панель с зелёными уголками, кольцо шанса,
 * слоты слева и справа, кнопки x2/x4/x8 и 30%/50%/70%, поиск с прокруткой.
 *
 * Всё рисуется в локальных координатах окна (0..W, 0..H), окно масштабируется под экран.
 * Управление: ЛКМ — выбрать/перетащить предмет, ПКМ — закрыть (в поиске — назад).
 */
public class UpgraderScreen extends Screen {
	static UpgraderScreen current;

	// ---------- цвета (ARGB) ----------
	private static final int C_BG = 0xF00B1210;
	private static final int C_EDGE = 0xFF1B2A25;
	private static final int C_CORNER = 0xFF8FD84C;
	private static final int C_FRAME_BG = 0xFF0F1815;
	private static final int C_FRAME_EDGE = 0xFF1E2E28;
	private static final int C_BOX_EDGE = 0xFF33453F;
	private static final int C_ORN = 0xFF182621;
	private static final int C_SLOT = 0xFF111B17;
	private static final int C_SLOT_EDGE = 0xFF1F2F29;
	private static final int C_GREEN = 0xFF6FE07A;
	private static final int C_SELECT = 0xFF7FE05A;
	private static final int C_HOVER = 0x50FFFFFF;
	private static final int C_TEXT = 0xFFE6F2EC;
	private static final int C_DIM = 0xFF8BA89B;
	private static final int C_LOSE = 0xFFE5534B;
	private static final int C_TRACK = 0xFF18211E;
	private static final int C_DISC = 0xFF0A100E;
	private static final int C_ARC_A = 0xFFC9D43A;
	private static final int C_ARC_B = 0xFF4FD66F;
	private static final int C_BTN = 0xFF121B18;
	private static final int C_BTN_HOV = 0xFF1B2823;
	private static final int C_BTN_EDGE = 0xFF2A3833;
	private static final int C_BTN_OFF_TXT = 0xFF55655E;
	private static final int C_PRI = 0xFF8C9A23;
	private static final int C_PRI_HOV = 0xFFA0AF2A;
	private static final int C_PRI_OFF = 0xFF3B4116;
	private static final int C_PRI_EDGE = 0xFFB4C434;

	// ---------- геометрия окна (локальные координаты) ----------
	private static final int W = 250;
	private static final int H = 226;

	private static final int F_W = 66;
	private static final int F_H = 76;
	private static final int F_Y = 20;
	private static final int LF_X = 10;
	private static final int RF_X = W - 10 - F_W;
	private static final int BOX = 24;

	private static final int CX = W / 2;
	private static final int CY = 57;

	private static final int INV_X = (W - 9 * 18) / 2;
	private static final int INV_Y = 140;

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
		int y = 108;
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
		srcCount = st.getCount();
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

	/** Вызывается, когда сервер прислал результат. */
	void onResult(boolean success) {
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
	// Отрисовка
	// =====================================================================

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		validateSelection();

		// фон экрана и строка поиска (вне масштаба)
		super.extractRenderState(g, mouseX, mouseY, partialTick);

		var pose = g.pose();
		pose.pushMatrix();
		pose.translate((float) ox, (float) oy);
		pose.scale((float) s, (float) s);

		int mx = (int) Math.floor(lx(mouseX));
		int my = (int) Math.floor(ly(mouseY));

		if (searchMode) {
			panelWithHole(g, 32, 22, W - 10 - 18 - 32, holeH());
			drawSearchBar(g);
		} else {
			g.fill(0, 0, W, H, C_EDGE);
			g.fill(1, 1, W - 1, H - 1, C_BG);
		}
		drawCorners(g);

		centered(g, searchMode ? "ПОИСК ПРЕДМЕТОВ" : "ITEM UPGRADER", CX, 8, C_TEXT);

		String hover = searchMode ? drawSearch(g, mx, my) : drawMain(g, mx, my);

		for (Btn b : buttons) {
			boolean en = b.enabled.getAsBoolean();
			boolean hov = en && b.contains(mx, my);
			int bg;
			int edge;
			int txt;
			if (b.primary) {
				bg = !en ? C_PRI_OFF : (hov ? C_PRI_HOV : C_PRI);
				edge = en ? C_PRI_EDGE : 0xFF2A2F10;
				txt = en ? b.textColor : 0xFF7C8450;
			} else {
				bg = !en ? C_BTN : (hov ? C_BTN_HOV : C_BTN);
				edge = C_BTN_EDGE;
				txt = en ? b.textColor : C_BTN_OFF_TXT;
			}
			g.fill(b.x, b.y, b.x + b.w, b.y + b.h, edge);
			g.fill(b.x + 1, b.y + 1, b.x + b.w - 1, b.y + b.h - 1, bg);
			centered(g, b.label, b.x + b.w / 2, b.y + (b.h - 8) / 2, txt);
		}

		if (searchMode) {
			if (hover != null) {
				centered(g, hover, CX, GRID_Y + ROWS * 18 + 26, C_TEXT);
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
		int in = 3;
		int len = 9;
		// левый верх
		g.fill(in, in, in + len, in + 1, C_CORNER);
		g.fill(in, in, in + 1, in + len, C_CORNER);
		// правый верх
		g.fill(W - in - len, in, W - in, in + 1, C_CORNER);
		g.fill(W - in - 1, in, W - in, in + len, C_CORNER);
		// левый низ
		g.fill(in, H - in - 1, in + len, H - in, C_CORNER);
		g.fill(in, H - in - len, in + 1, H - in, C_CORNER);
		// правый низ
		g.fill(W - in - len, H - in - 1, W - in, H - in, C_CORNER);
		g.fill(W - in - 1, H - in - len, W - in, H - in, C_CORNER);
	}

	private void drawFrame(GuiGraphicsExtractor g, int fx, int fy) {
		g.fill(fx, fy, fx + F_W, fy + F_H, C_FRAME_EDGE);
		g.fill(fx + 1, fy + 1, fx + F_W - 1, fy + F_H - 1, C_FRAME_BG);
		// декоративные ромбики по углам
		g.fill(fx + 3, fy + 3, fx + 5, fy + 5, C_ORN);
		g.fill(fx + F_W - 5, fy + 3, fx + F_W - 3, fy + 5, C_ORN);
		g.fill(fx + 3, fy + F_H - 5, fx + 5, fy + F_H - 3, C_ORN);
		g.fill(fx + F_W - 5, fy + F_H - 5, fx + F_W - 3, fy + F_H - 3, C_ORN);
	}

	private void drawItemBox(GuiGraphicsExtractor g, int bx, int by, int edge) {
		g.fill(bx, by, bx + BOX, by + BOX, edge);
		g.fill(bx + 1, by + 1, bx + BOX - 1, by + BOX - 1, 0xFF0A100E);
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
			centered(g, "+", LF_X + F_W / 2, F_Y + 15, C_DIM);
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
			centered(g, "+", RF_X + F_W / 2, F_Y + 15, C_GREEN);
			centered(g, "выбрать", RF_X + F_W / 2, F_Y + 36, C_DIM);
			centered(g, "предмет", RF_X + F_W / 2, F_Y + 47, C_DIM);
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
				boolean sel = slot == srcSlot;
				g.fill(x, y, x + 18, y + 18, sel ? C_SELECT : C_SLOT_EDGE);
				g.fill(x + 1, y + 1, x + 17, y + 17, C_SLOT);
				ItemStack st = inv == null ? ItemStack.EMPTY : inv.getItem(slot);
				if (!st.isEmpty() && slot != dragSlot) {
					g.item(st, x + 1, y + 1);
					g.itemDecorations(this.font, st, x + 1, y + 1);
				}
				if (inRect(mx, my, x, y, 18, 18)) {
					g.fill(x + 1, y + 1, x + 17, y + 17, C_HOVER);
					if (!st.isEmpty() && dragSlot < 0) {
						hover = st.getHoverName().getString() + "  (цена " + fmt(ValueTable.valueOf(st)) + ")";
					}
				}
			}
		}

		// ----- строка статуса -----
		if (hover != null) {
			centered(g, hover, CX, 97, C_TEXT);
		} else if (phase == PH_DONE) {
			centered(g, lastSuccess ? "ПОБЕДА!" : "Не повезло...", CX, 97, lastSuccess ? C_GREEN : C_LOSE);
		} else if (busy()) {
			centered(g, "Крутим...", CX, 97, C_DIM);
		} else if (!ready) {
			centered(g, "Перетащи предмет в левый слот", CX, 97, C_DIM);
		}
		return null;
	}

	private void drawSearchBar(GuiGraphicsExtractor g) {
		int hh = holeH();
		int top = 19;
		int bottom = 19 + hh + 6;
		// рамка и фон вокруг выреза
		g.fill(10, top, W - 10, top + 1, C_FRAME_EDGE);
		g.fill(10, bottom - 1, W - 10, bottom, C_FRAME_EDGE);
		g.fill(10, top, 11, bottom, C_FRAME_EDGE);
		g.fill(W - 11, top, W - 10, bottom, C_FRAME_EDGE);
		g.fill(11, top + 1, 32, bottom - 1, C_FRAME_BG);
		g.fill(W - 28, top + 1, W - 11, bottom - 1, C_FRAME_BG);
		g.fill(32, top + 1, W - 28, 22, C_FRAME_BG);
		g.fill(32, 22 + hh, W - 28, bottom - 1, C_FRAME_BG);

		// лупа
		int cx = 21;
		int cy = 22 + hh / 2;
		for (int a = 0; a < 360; a += 30) {
			int x = cx + (int) Math.round(3.5 * Math.cos(Math.toRadians(a)));
			int y = cy - 1 + (int) Math.round(3.5 * Math.sin(Math.toRadians(a)));
			g.fill(x, y, x + 1, y + 1, 0xFFB9C9C1);
		}
		g.fill(cx + 3, cy + 2, cx + 5, cy + 4, 0xFFB9C9C1);
		g.fill(cx + 5, cy + 4, cx + 7, cy + 6, 0xFFB9C9C1);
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
			boolean isTarget = e != null && e.item == target;
			g.fill(x, y, x + 18, y + 18, isTarget ? C_SELECT : C_SLOT_EDGE);
			g.fill(x + 1, y + 1, x + 17, y + 17, C_SLOT);
			if (e != null) {
				g.item(e.stack, x + 1, y + 1);
				if (inRect(mx, my, x, y, 18, 18)) {
					g.fill(x + 1, y + 1, x + 17, y + 17, C_HOVER);
					hover = e.name + "  (цена " + fmt(ValueTable.valueOf(e.item)) + ")";
				}
			}
		}

		// полоса прокрутки
		int trackY = GRID_Y + 11;
		int trackH = ROWS * 18 - 22;
		g.fill(SB_X, trackY, SB_X + SB_W, trackY + trackH, C_SLOT_EDGE);
		g.fill(SB_X + 1, trackY, SB_X + SB_W - 1, trackY + trackH, C_TRACK);
		int total = Math.max(1, totalRows());
		int thumbH = Math.max(10, trackH * Math.min(ROWS, total) / total);
		int free = trackH - thumbH;
		int thumbY = trackY + (maxScroll() == 0 ? 0 : free * scrollRow / maxScroll());
		g.fill(SB_X + 1, thumbY, SB_X + SB_W - 1, thumbY + thumbH, 0xFF33453F);
		return hover;
	}

	/** Кольцо шанса: дуга от зелёно-жёлтого к зелёному, треугольник-маркер сверху, белая точка — указатель. */
	private void drawRing(GuiGraphicsExtractor g, double chance, double pointerDeg, boolean showPointer) {
		// тёмный диск
		for (int dy = -28; dy <= 28; dy++) {
			int half = (int) Math.round(Math.sqrt(28.0 * 28.0 - dy * dy));
			g.fill(CX - half, CY + dy, CX + half, CY + dy + 1, C_DISC);
		}
		// дорожка и дуга
		for (double a = 0; a < 360.0; a += 2.0) {
			double rad = Math.toRadians(a);
			double sn = Math.sin(rad);
			double cs = Math.cos(rad);
			double frac = a / 360.0;
			int col = frac < chance ? lerp(C_ARC_A, C_ARC_B, chance <= 0 ? 0 : frac / chance) : C_TRACK;
			for (int r = 29; r <= 35; r += 2) {
				int x = (int) Math.round(CX + r * sn);
				int y = (int) Math.round(CY - r * cs);
				g.fill(x - 1, y - 1, x + 2, y + 2, col);
			}
		}
		// маркер сверху
		g.fill(CX - 3, 16, CX + 4, 17, C_CORNER);
		g.fill(CX - 2, 17, CX + 3, 18, C_CORNER);
		g.fill(CX - 1, 18, CX + 2, 19, C_CORNER);
		g.fill(CX, 19, CX + 1, 20, C_CORNER);
		// указатель при вращении
		if (showPointer) {
			// стрелка-указатель: остриём к центру, крутится по внешнему краю кольца
			double rad = Math.toRadians(pointerDeg);
			double dx = Math.sin(rad);
			double dy = -Math.cos(rad);
			for (int r = 37; r <= 45; r++) {
				double half = (r - 37) * 0.55;
				for (double w = -half; w <= half; w += 1.0) {
					int x = (int) Math.round(CX + r * dx - w * dy);
					int y = (int) Math.round(CY + r * dy + w * dx);
					g.fill(x, y, x + 1, y + 1, 0xFFFFFFFF);
				}
			}
		}
	}

	private static int lerp(int a, int b, double t) {
		t = Math.max(0, Math.min(1, t));
		int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
		int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
		int r = (int) Math.round(ar + (br - ar) * t);
		int gg = (int) Math.round(ag + (bg - ag) * t);
		int bl = (int) Math.round(ab + (bb - ab) * t);
		return 0xFF000000 | (r << 16) | (gg << 8) | bl;
	}

	/** Панель с прямоугольным вырезом под строку поиска (виджет рисуется под панелью). */
	private void panelWithHole(GuiGraphicsExtractor g, int hx, int hy, int hw, int hh) {
		g.fill(0, 0, W, H, C_EDGE);
		g.fill(1, 1, W - 1, hy, C_BG);
		g.fill(1, hy + hh, W - 1, H - 1, C_BG);
		g.fill(1, hy, hx, hy + hh, C_BG);
		g.fill(hx + hw, hy, W - 1, hy + hh, C_BG);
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
		// ПКМ: из поиска — назад, из главного окна — закрыть
		if (event.button() == 1) {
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
		if (event.button() != 0) {
			return false;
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
		if (event.button() == 0 && dragSlot >= 0) {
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
