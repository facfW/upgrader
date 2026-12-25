package dev.upgrader;

/** Формула шанса. Меняй числа здесь, если хочешь сделать рулетку щедрее или жаднее. */
public final class UpgradeMath {
	/** "Комиссия казино": 0.9 = при честном обмене шанс умножается на 0.9. */
	public static final double HOUSE_FACTOR = 0.90;
	public static final double MIN_CHANCE = 0.01;
	public static final double MAX_CHANCE = 0.95;

	private UpgradeMath() {
	}

	/** give — общая ценность того, что ставишь; get — общая ценность того, что хочешь получить. */
	public static double chance(double give, double get) {
		if (get <= 0) {
			return MAX_CHANCE;
		}
		double c = HOUSE_FACTOR * give / get;
		return Math.max(MIN_CHANCE, Math.min(MAX_CHANCE, c));
	}
}
