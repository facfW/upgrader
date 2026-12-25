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
 * Экран рулетки. Почти всё нарисовано вручную (кнопки, сетка, кольцо шанса),
 * чтобы меньше зависеть от API виджетов. Из настоящих виджетов — только строка поиска.
 */
public class UpgraderScreen extends Screen {
	static UpgraderScreen current;

	// ---------- цвета (ARGB) ----------
	private static final int C_BG = 0xF0101A17;
	private static final int C_BORDER = 0xFF2F7F5C;
	private static final int C_SLOT = 0xFF16221E;
	private static final int C_SLOT_BORDER = 0xFF2B4A3F;
	private static final int C_HOVER = 0x60FFFFFF;
	private static final int C_GREEN = 0xFF3DDC84;
	private static final int C_RING_OFF = 0xFF2A3430;
	private static final int C_TEXT = 0xFFE6F2EC;
	private static final int C_DIM = 0xFF8BA89B;
	private static final int C_BTN = 0xFF1F3A31;
	private static final int C_BTN_HOVER = 0xFF2B5446;
	private static final int C_BTN_OFF = 0xFF18211E;
	private static final int C_LOSE = 0xFFE5534B;

	// ---------- геометрия ----------
	private static final int W = 330;
	private static final int H = 290;
	private static final int COLS = 14;
	private static final int ROWS = 8;
	private static final int PAGE = COLS * ROWS;

	private int px;
	private int py;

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
	private int page = 0;

	private final List<Btn> buttons = new ArrayList<>();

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

		Btn(int x, int y, int w, int h, String label, BooleanSupplier enabled, Runnable action) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.label = label;
			this.enabled = enabled;
			this.action = action;
		}

		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}
	}

	public UpgraderScreen() {
		super(Component.literal("Апгрейдер"));
		refilter();
	}

	// =====================================================================
	// Построение интерфейса
	// =====================================================================

	@Override
	protected void init() {
		current = this;
		px = (this.width - W) / 2;
		py = (this.height - H) / 2;

		if (searchMode) {
			searchBox = new EditBox(this.font, px + 17, py + 25, W - 34, 16, Component.literal("Поиск"));
			searchBox.setMaxLength(40);
			searchBox.setValue(searchText);
			searchBox.setHint(Component.literal("Поиск предмета (по-русски или по-английски)"));
			searchBox.setResponder(s -> {
				searchText = s;
				page = 0;
				refilter();
			});
			this.addRenderableWidget(searchBox);
			searchBox.setFocused(true);
		}
		buildButtons();
	}

	private void buildButtons() {
		buttons.clear();
		int cx = px + W / 2;

		if (searchMode) {
			buttons.add(new Btn(px + 16, py + 236, 60, 18, "< Назад", () -> true, () -> {
				searchMode = false;
				this.rebuildWidgets();
			}));
			buttons.add(new Btn(cx - 50, py + 236, 24, 18, "<", () -> page > 0, () -> page--));
			buttons.add(new Btn(cx + 26, py + 236, 24, 18, ">", () -> page < pageCount() - 1, () -> page++));
			return;
		}

		// левый блок: счётчик ставки
		int lx = px + 16;
		buttons.add(new Btn(lx, py + 100, 18, 14, "-", () -> !busy() && srcItem != null,
				() -> srcCount = Math.max(1, srcCount - 1)));
		buttons.add(new Btn(lx + 20, py + 100, 18, 14, "+", () -> !busy() && srcItem != null,
				() -> srcCount = Math.min(srcMax(), srcCount + 1)));
		buttons.add(new Btn(lx + 40, py + 100, 24, 14, "Все", () -> !busy() && srcItem != null,
				() -> srcCount = srcMax()));

		// правый блок: счётчик желаемого
		int rx = px + W - 16 - 64;
		buttons.add(new Btn(rx, py + 100, 18, 14, "-", () -> !busy() && target != null,
				() -> tgtCount = Math.max(1, tgtCount - 1)));
		buttons.add(new Btn(rx + 20, py + 100, 18, 14, "+", () -> !busy() && target != null,
				() -> tgtCount = Math.min(tgtMax(), tgtCount + 1)));
		buttons.add(new Btn(rx + 40, py + 100, 24, 14, "Макс", () -> !busy() && target != null,
				() -> tgtCount = tgtMax()));

		// главная кнопка
		buttons.add(new Btn(cx - 60, py + 146, 120, 22, "УЛУЧШИТЬ", this::canUpgrade, this::startUpgrade));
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
		ItemStack s = inv.getItem(srcSlot);
		if (s.isEmpty() || s.getItem() != srcItem) {
			srcSlot = -1;
			srcItem = null;
			srcCount = 1;
		} else {
			srcCount = Math.max(1, Math.min(srcCount, s.getCount()));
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
		page = 0;
	}

	private int pageCount() {
		return Math.max(1, (filtered.size() + PAGE - 1) / PAGE);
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
	// Отрисовка
	// =====================================================================

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		validateSelection();

		// фон экрана + строка поиска (если есть)
		super.extractRenderState(g, mouseX, mouseY, partialTick);

		// панель; в режиме поиска вырезаем дырку под строку ввода
		if (searchMode) {
			panelWithHole(g, px + 16, py + 24, W - 32, 18);
		} else {
			box(g, px, py, W, H, C_BG, C_BORDER);
		}

		centered(g, searchMode ? "ВЫБОР ПРЕДМЕТА" : "АПГРЕЙДЕР", px + W / 2, py + 8, C_TEXT);

		String hover = null;
		if (searchMode) {
			hover = drawSearch(g, mouseX, mouseY);
		} else {
			hover = drawMain(g, mouseX, mouseY);
		}

		for (Btn b : buttons) {
			boolean en = b.enabled.getAsBoolean();
			boolean hov = en && b.contains(mouseX, mouseY);
			int bg = !en ? C_BTN_OFF : (hov ? C_BTN_HOVER : C_BTN);
			box(g, b.x, b.y, b.w, b.h, bg, en ? C_BORDER : C_SLOT_BORDER);
			boolean big = b.h >= 20;
			int col = en ? (big ? C_GREEN : C_TEXT) : 0xFF55655E;
			centered(g, b.label, b.x + b.w / 2, b.y + (b.h - 8) / 2, col);
		}

		if (hover != null) {
			centered(g, hover, px + W / 2, py + H - 16, C_TEXT);
		}
	}

	private String drawMain(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		String hover = null;
		int cx = px + W / 2;
		int cy = py + 66;

		// подписи
		centered(g, "Ваш предмет", px + 48, py + 22, C_DIM);
		centered(g, "Желаемый предмет", px + W - 48, py + 22, C_DIM);

		// слот "Ваш предмет"
		int sx = px + 24;
		int sy = py + 34;
		slotBox(g, sx, sy, 48, 48, mouseX, mouseY, false);
		if (srcItem != null) {
			ItemStack shown = busy() || phase == PH_DONE ? srcSnapshot : stackAt(srcSlot);
			if (!shown.isEmpty()) {
				g.item(shown, sx + 16, sy + 16);
			}
		}
		centered(g, srcItem == null ? "выбери внизу" : "x" + srcCount, px + 48, py + 86, C_TEXT);

		// слот "Желаемый предмет"
		int tx = px + W - 24 - 48;
		slotBox(g, tx, sy, 48, 48, mouseX, mouseY, true);
		if (target != null) {
			g.item(new ItemStack(target), tx + 16, sy + 16);
		} else {
			centered(g, "+", tx + 24, sy + 20, C_GREEN);
		}
		centered(g, target == null ? "выбрать" : "x" + tgtCount, px + W - 48, py + 86, C_TEXT);

		// кольцо шанса
		double chance = busy() || phase == PH_DONE ? lockedChance : currentChance();
		boolean ready = srcItem != null && target != null;
		drawRing(g, cx, cy, ready ? chance : 0.0, pointerAngle(), phase != PH_IDLE);
		String pct = ready ? String.format(Locale.ROOT, "%.1f%%", chance * 100.0) : "--";
		centered(g, pct, cx, cy - 8, ready ? C_GREEN : C_DIM);
		centered(g, "шанс", cx, cy + 3, C_DIM);

		// ценность
		if (srcItem != null && target != null) {
			centered(g, "Ценность: " + fmt(giveValue()) + "  ->  " + fmt(getValue()), cx, py + 124, C_TEXT);
		} else {
			centered(g, "Выбери свой предмет внизу и желаемый справа", cx, py + 124, C_DIM);
		}

		// результат
		if (phase == PH_DONE) {
			centered(g, lastSuccess ? "ПОБЕДА! Предмет у тебя в инвентаре" : "Не повезло... попробуй ещё",
					cx, py + 174, lastSuccess ? C_GREEN : C_LOSE);
		} else if (busy()) {
			centered(g, "Крутим...", cx, py + 174, C_DIM);
		}

		// инвентарь
		centered(g, "Твой инвентарь", cx, py + 188, C_DIM);
		Inventory inv = inventory();
		int gx = invX();
		int gy = py + 200;
		for (int r = 0; r < 4; r++) {
			for (int c = 0; c < 9; c++) {
				int slot = r < 3 ? 9 + r * 9 + c : c;
				int x = gx + c * 18;
				int y = gy + r * 18 + (r == 3 ? 4 : 0);
				boolean sel = slot == srcSlot;
				g.fill(x, y, x + 18, y + 18, sel ? C_GREEN : C_SLOT_BORDER);
				g.fill(x + 1, y + 1, x + 17, y + 17, C_SLOT);
				ItemStack st = inv == null ? ItemStack.EMPTY : inv.getItem(slot);
				if (!st.isEmpty()) {
					g.item(st, x + 1, y + 1);
					g.itemDecorations(this.font, st, x + 1, y + 1);
				}
				if (mouseX >= x && mouseX < x + 18 && mouseY >= y && mouseY < y + 18) {
					g.fill(x + 1, y + 1, x + 17, y + 17, C_HOVER);
					if (!st.isEmpty()) {
						hover = st.getHoverName().getString() + "  (ценность " + fmt(ValueTable.valueOf(st)) + ")";
					}
				}
			}
		}
		return hover;
	}

	private String drawSearch(GuiGraphicsExtractor g, int mouseX, int mouseY) {
		String hover = null;
		int gx = gridX();
		int gy = py + 48;
		int start = page * PAGE;
		for (int i = 0; i < PAGE; i++) {
			int col = i % COLS;
			int row = i / COLS;
			int x = gx + col * 20;
			int y = gy + row * 20;
			g.fill(x, y, x + 20, y + 20, C_SLOT_BORDER);
			g.fill(x + 1, y + 1, x + 19, y + 19, C_SLOT);
			int idx = start + i;
			if (idx < filtered.size()) {
				Entry e = filtered.get(idx);
				g.item(e.stack, x + 2, y + 2);
				if (mouseX >= x && mouseX < x + 20 && mouseY >= y && mouseY < y + 20) {
					g.fill(x + 1, y + 1, x + 19, y + 19, C_HOVER);
					hover = e.name + "  (ценность " + fmt(ValueTable.valueOf(e.item)) + ")";
				}
			}
		}
		centered(g, "стр. " + (page + 1) + " / " + pageCount() + "   найдено: " + filtered.size(),
				px + W / 2, py + 214, C_DIM);
		return hover;
	}

	/** Кольцо шанса: зелёная дуга = шанс выигрыша, белая точка = указатель. */
	private void drawRing(GuiGraphicsExtractor g, int cx, int cy, double chance, double pointerDeg, boolean showPointer) {
		for (double a = 0; a < 360.0; a += 1.5) {
			double rad = Math.toRadians(a);
			double s = Math.sin(rad);
			double c = Math.cos(rad);
			int col = (a / 360.0 < chance) ? C_GREEN : C_RING_OFF;
			for (int r = 34; r <= 42; r += 2) {
				int x = (int) Math.round(cx + r * s);
				int y = (int) Math.round(cy - r * c);
				g.fill(x - 1, y - 1, x + 2, y + 2, col);
			}
		}
		if (showPointer) {
			double rad = Math.toRadians(pointerDeg);
			for (int r = 44; r <= 52; r += 2) {
				int x = (int) Math.round(cx + r * Math.sin(rad));
				int y = (int) Math.round(cy - r * Math.cos(rad));
				g.fill(x - 2, y - 2, x + 3, y + 3, 0xFFFFFFFF);
			}
		}
	}

	private void slotBox(GuiGraphicsExtractor g, int x, int y, int w, int h, int mx, int my, boolean clickable) {
		g.fill(x, y, x + w, y + h, C_BORDER);
		g.fill(x + 1, y + 1, x + w - 1, y + h - 1, C_SLOT);
		if (clickable && !busy() && mx >= x && mx < x + w && my >= y && my < y + h) {
			g.fill(x + 1, y + 1, x + w - 1, y + h - 1, C_HOVER);
		}
	}

	private void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int border) {
		g.fill(x, y, x + w, y + h, border);
		g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
	}

	private void panelWithHole(GuiGraphicsExtractor g, int hx, int hy, int hw, int hh) {
		g.fill(px, py, px + W, hy, C_BG);
		g.fill(px, hy + hh, px + W, py + H, C_BG);
		g.fill(px, hy, hx, hy + hh, C_BG);
		g.fill(hx + hw, hy, px + W, hy + hh, C_BG);
		// рамка панели
		g.fill(px, py, px + W, py + 1, C_BORDER);
		g.fill(px, py + H - 1, px + W, py + H, C_BORDER);
		g.fill(px, py, px + 1, py + H, C_BORDER);
		g.fill(px + W - 1, py, px + W, py + H, C_BORDER);
	}

	private void centered(GuiGraphicsExtractor g, String s, int cx, int y, int color) {
		g.text(this.font, s, cx - this.font.width(s) / 2, y, color, false);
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

	private int invX() {
		return px + (W - 9 * 18) / 2;
	}

	private int gridX() {
		return px + (W - COLS * 20) / 2;
	}

	// =====================================================================
	// Мышь
	// =====================================================================

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() != 0) {
			return false;
		}
		double mx = event.x();
		double my = event.y();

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
			int gx = gridX();
			int gy = py + 48;
			if (mx >= gx && mx < gx + COLS * 20 && my >= gy && my < gy + ROWS * 20) {
				int col = (int) ((mx - gx) / 20);
				int row = (int) ((my - gy) / 20);
				int idx = page * PAGE + row * COLS + col;
				if (idx < filtered.size()) {
					target = filtered.get(idx).item();
					tgtCount = 1;
					phase = PH_IDLE;
					searchMode = false;
					this.rebuildWidgets();
				}
			}
			return true;
		}

		// клик по слоту "Желаемый предмет"
		int tx = px + W - 24 - 48;
		int ty = py + 34;
		if (mx >= tx && mx < tx + 48 && my >= ty && my < ty + 48) {
			searchMode = true;
			this.rebuildWidgets();
			return true;
		}

		// клик по инвентарю
		int gx = invX();
		int gy = py + 200;
		for (int r = 0; r < 4; r++) {
			for (int c = 0; c < 9; c++) {
				int x = gx + c * 18;
				int y = gy + r * 18 + (r == 3 ? 4 : 0);
				if (mx >= x && mx < x + 18 && my >= y && my < y + 18) {
					int slot = r < 3 ? 9 + r * 9 + c : c;
					ItemStack st = stackAt(slot);
					if (ValueTable.isAllowedSource(st)) {
						srcSlot = slot;
						srcItem = st.getItem();
						srcCount = st.getCount();
						phase = PH_IDLE;
					}
					return true;
				}
			}
		}
		return true;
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
