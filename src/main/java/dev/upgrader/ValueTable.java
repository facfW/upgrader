package dev.upgrader;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Ценность предметов = насколько тяжело добыть 1 штуку в обычном мире.
 * Ориентир: булыжник ~0.3, железный слиток ~4, алмаз 60, незеритовый слиток 800.
 * Всё, чего нет в таблицах, оценивается по редкости предмета (COMMON/UNCOMMON/RARE/EPIC).
 */
public final class ValueTable {
	private static final Map<String, Double> EXACT = new HashMap<>();
	/** Правила по куску названия, проверяются по порядку. */
	private static final Map<String, Double> CONTAINS = new LinkedHashMap<>();
	private static final Map<String, Double> MATERIAL_UNIT = new LinkedHashMap<>();
	private static final Map<String, Integer> PIECES = new LinkedHashMap<>();
	private static final Map<Item, Double> CACHE = new ConcurrentHashMap<>();

	/** Предметы, которые нельзя получить рулеткой. */
	private static final Set<String> BLOCKED_EXACT = Set.of(
			"air", "bedrock", "barrier", "light", "structure_void", "structure_block", "jigsaw",
			"command_block", "chain_command_block", "repeating_command_block", "command_block_minecart",
			"debug_stick", "knowledge_book", "spawner", "trial_spawner", "vault", "reinforced_deepslate",
			"end_portal_frame", "petrified_oak_slab", "test_block", "test_instance_block", "written_book",
			"filled_map", "player_head", "enchanted_book", "potion", "splash_potion", "lingering_potion",
			"tipped_arrow", "budding_amethyst", "upgrader", "bundle", "suspicious_stew", "firework_star",
			"firework_rocket", "light_block");

	static {
		// --- ресурсы ---
		put("dirt", 0.15); put("grass_block", 0.2); put("sand", 0.2); put("red_sand", 0.25); put("gravel", 0.2);
		put("cobblestone", 0.3); put("stone", 0.35); put("cobbled_deepslate", 0.35); put("deepslate", 0.4);
		put("netherrack", 0.1); put("stick", 0.1); put("clay_ball", 0.5); put("flint", 0.6);
		put("coal", 2.5); put("charcoal", 2.0);
		put("raw_copper", 3.0); put("copper_ingot", 3.2); put("raw_iron", 4.0); put("iron_ingot", 4.5);
		put("raw_gold", 9.5); put("gold_ingot", 10.5); put("gold_nugget", 1.2); put("iron_nugget", 0.5);
		put("redstone", 1.6); put("lapis_lazuli", 2.2); put("quartz", 3.5); put("amethyst_shard", 3.0);
		put("emerald", 28.0); put("diamond", 60.0);
		put("netherite_scrap", 180.0); put("ancient_debris", 190.0); put("netherite_ingot", 850.0);
		// блоки металлов
		put("coal_block", 22.0); put("iron_block", 40.0); put("gold_block", 95.0); put("copper_block", 28.0);
		put("redstone_block", 14.0); put("lapis_block", 20.0); put("emerald_block", 250.0);
		put("diamond_block", 540.0); put("netherite_block", 7650.0); put("quartz_block", 14.0);
		// руды
		put("coal_ore", 3.5); put("deepslate_coal_ore", 4.0); put("iron_ore", 5.0); put("deepslate_iron_ore", 5.5);
		put("copper_ore", 4.0); put("deepslate_copper_ore", 4.5); put("gold_ore", 12.0); put("deepslate_gold_ore", 13.0);
		put("redstone_ore", 8.0); put("deepslate_redstone_ore", 9.0); put("lapis_ore", 8.0); put("deepslate_lapis_ore", 9.0);
		put("diamond_ore", 70.0); put("deepslate_diamond_ore", 75.0); put("emerald_ore", 35.0);
		put("deepslate_emerald_ore", 38.0); put("nether_gold_ore", 6.0); put("nether_quartz_ore", 6.0);
		// мобы / нижний мир / энд
		put("string", 1.0); put("feather", 1.0); put("leather", 2.0); put("bone", 1.5); put("gunpowder", 3.0);
		put("spider_eye", 2.5); put("rotten_flesh", 0.5); put("slime_ball", 6.0); put("ender_pearl", 16.0);
		put("blaze_rod", 14.0); put("ghast_tear", 45.0); put("magma_cream", 10.0); put("nether_wart", 3.0);
		put("glowstone_dust", 3.0); put("prismarine_shard", 5.0); put("phantom_membrane", 20.0);
		put("eye_of_ender", 45.0); put("ender_eye", 45.0); put("shulker_shell", 250.0); put("shulker_box", 520.0);
		put("wither_skeleton_skull", 900.0); put("nether_star", 1600.0); put("beacon", 2300.0);
		put("dragon_egg", 6000.0); put("dragon_head", 3200.0); put("elytra", 2600.0);
		put("totem_of_undying", 750.0); put("heart_of_the_sea", 900.0); put("nautilus_shell", 150.0);
		put("trident", 650.0); put("golden_apple", 120.0); put("enchanted_golden_apple", 1900.0);
		put("conduit", 1100.0); put("enchanting_table", 100.0); put("anvil", 40.0); put("ender_chest", 200.0);
		put("netherite_upgrade_smithing_template", 350.0); put("echo_shard", 120.0); put("disc_fragment_5", 60.0);
		put("sculk_catalyst", 90.0); put("recovery_compass", 400.0); put("end_crystal", 300.0);
		put("experience_bottle", 40.0); put("mace", 3000.0); put("heavy_core", 1500.0); put("wind_charge", 6.0);
		put("breeze_rod", 25.0); put("ominous_trial_key", 120.0); put("trial_key", 50.0); put("ominous_bottle", 100.0);
		put("enchanted_book", 100.0); put("saddle", 90.0); put("name_tag", 40.0); put("book", 2.0);
		put("bow", 4.0); put("crossbow", 12.0); put("shield", 6.0); put("fishing_rod", 3.0);
		put("shears", 8.0); put("flint_and_steel", 5.0); put("bucket", 14.0); put("compass", 18.0);
		put("clock", 25.0); put("piston", 10.0); put("sticky_piston", 16.0); put("observer", 8.0);
		put("tnt", 14.0); put("hopper", 20.0); put("dispenser", 8.0); put("dropper", 7.0);
		put("bread", 1.5); put("cooked_beef", 2.5); put("cooked_porkchop", 2.5); put("apple", 3.0);

		// --- правила по куску названия (порядок важен) ---
		CONTAINS.put("spawn_egg", 600.0);
		CONTAINS.put("music_disc", 90.0);
		CONTAINS.put("banner_pattern", 40.0);
		CONTAINS.put("smithing_template", 130.0);
		CONTAINS.put("pottery_sherd", 35.0);
		CONTAINS.put("shulker_box", 520.0);
		CONTAINS.put("sapling", 2.0);
		CONTAINS.put("seeds", 0.4);
		CONTAINS.put("_log", 0.6);
		CONTAINS.put("_stem", 0.6);
		CONTAINS.put("_wood", 0.6);
		CONTAINS.put("_hyphae", 0.6);
		CONTAINS.put("_planks", 0.15);
		CONTAINS.put("_leaves", 0.2);
		CONTAINS.put("deepslate", 0.4);
		CONTAINS.put("cobblestone", 0.3);
		CONTAINS.put("sandstone", 0.3);
		CONTAINS.put("blackstone", 0.4);
		CONTAINS.put("andesite", 0.3);
		CONTAINS.put("diorite", 0.3);
		CONTAINS.put("granite", 0.3);
		CONTAINS.put("tuff", 0.3);
		CONTAINS.put("basalt", 0.3);
		CONTAINS.put("stone", 0.35);
		CONTAINS.put("brick", 1.5);
		CONTAINS.put("netherrack", 0.1);
		CONTAINS.put("wool", 2.0);
		CONTAINS.put("carpet", 1.0);
		CONTAINS.put("glass", 0.8);
		CONTAINS.put("concrete", 1.2);
		CONTAINS.put("terracotta", 1.0);
		CONTAINS.put("_dye", 1.0);
		CONTAINS.put("_bed", 6.0);
		CONTAINS.put("_candle", 3.0);
		CONTAINS.put("coral", 3.0);
		CONTAINS.put("_ore", 8.0);
		CONTAINS.put("_horse_armor", 40.0);
		CONTAINS.put("_boat", 1.2);
		CONTAINS.put("_chest_boat", 1.8);
		CONTAINS.put("_sign", 1.0);
		CONTAINS.put("_door", 1.0);
		CONTAINS.put("_trapdoor", 1.2);
		CONTAINS.put("_fence", 0.5);
		CONTAINS.put("_button", 0.15);
		CONTAINS.put("_pressure_plate", 0.3);

		// --- инструменты и броня ---
		MATERIAL_UNIT.put("wooden", 0.3);
		MATERIAL_UNIT.put("stone", 0.4);
		MATERIAL_UNIT.put("leather", 2.0);
		MATERIAL_UNIT.put("copper", 3.2);
		MATERIAL_UNIT.put("golden", 10.5);
		MATERIAL_UNIT.put("iron", 4.5);
		MATERIAL_UNIT.put("chainmail", 5.5);
		MATERIAL_UNIT.put("diamond", 60.0);
		MATERIAL_UNIT.put("netherite", 60.0); // + слиток ниже
		PIECES.put("pickaxe", 3);
		PIECES.put("axe", 3);
		PIECES.put("shovel", 1);
		PIECES.put("hoe", 2);
		PIECES.put("sword", 2);
		PIECES.put("spear", 2);
		PIECES.put("helmet", 5);
		PIECES.put("chestplate", 8);
		PIECES.put("leggings", 7);
		PIECES.put("boots", 4);
	}

	private ValueTable() {
	}

	private static void put(String path, double value) {
		EXACT.put(path, value);
	}

	public static boolean isAllowedTarget(Item item) {
		if (item == Items.AIR) {
			return false;
		}
		String p = path(item);
		if (BLOCKED_EXACT.contains(p)) {
			return false;
		}
		return !p.endsWith("_spawn_egg") && !p.startsWith("infested_");
	}

	public static boolean isAllowedSource(ItemStack stack) {
		return !stack.isEmpty() && stack.getItem() != UpgraderMod.UPGRADER;
	}

	private static String path(Item item) {
		Identifier id = BuiltInRegistries.ITEM.getKey(item);
		return id.getPath();
	}

	/** Ценность одного предмета конкретного стека (учитывает износ инструментов). */
	public static double valueOf(ItemStack stack) {
		double v = valueOf(stack.getItem());
		if (stack.isDamageableItem() && stack.getMaxDamage() > 0) {
			double left = (double) (stack.getMaxDamage() - stack.getDamageValue()) / stack.getMaxDamage();
			v *= Math.max(0.1, left);
		}
		return v;
	}

	/** Ценность одного нового предмета. */
	public static double valueOf(Item item) {
		return CACHE.computeIfAbsent(item, ValueTable::compute);
	}

	private static double compute(Item item) {
		String p = path(item);

		Double exact = EXACT.get(p);
		if (exact != null) {
			return exact;
		}

		Double gear = gear(p);
		if (gear != null) {
			return gear;
		}

		for (Map.Entry<String, Double> e : CONTAINS.entrySet()) {
			if (p.contains(e.getKey())) {
				return e.getValue();
			}
		}

		// запасной вариант: по редкости предмета
		ItemStack stack = new ItemStack(item);
		return switch (stack.getRarity()) {
			case COMMON -> 1.0;
			case UNCOMMON -> 25.0;
			case RARE -> 90.0;
			default -> 450.0;
		};
	}

	private static Double gear(String p) {
		for (Map.Entry<String, Double> m : MATERIAL_UNIT.entrySet()) {
			String prefix = m.getKey() + "_";
			if (!p.startsWith(prefix)) {
				continue;
			}
			String piece = p.substring(prefix.length());
			Integer count = PIECES.get(piece);
			if (count == null) {
				return null;
			}
			double v = count * m.getValue() + 1.0;
			if (m.getKey().equals("netherite")) {
				v += 850.0 + 30.0;
			}
			return v;
		}
		return null;
	}
}
