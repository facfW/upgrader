package dev.upgrader;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Серверная часть: все проверки и сама рулетка. Клиенту ничего не доверяем. */
public final class UpgradeLogic {
	private UpgradeLogic() {
	}

	public static void handle(ServerPlayer player, UpgradeRequestPayload req) {
		Inventory inv = player.getInventory();

		if (req.slot() < 0 || req.slot() >= 36) {
			return;
		}
		ItemStack src = inv.getItem(req.slot());
		if (!ValueTable.isAllowedSource(src)) {
			player.sendSystemMessage(Component.literal("Этот предмет нельзя поставить."));
			return;
		}
		int n = req.sourceCount();
		if (n < 1 || n > src.getCount()) {
			return;
		}

		Identifier id = Identifier.tryParse(req.targetId());
		if (id == null) {
			return;
		}
		Item target = BuiltInRegistries.ITEM.getValue(id);
		if (target == Items.AIR || !ValueTable.isAllowedTarget(target)) {
			player.sendSystemMessage(Component.literal("Этот предмет нельзя получить."));
			return;
		}
		if (target == src.getItem()) {
			player.sendSystemMessage(Component.literal("Нельзя менять предмет на такой же."));
			return;
		}

		int tn = Math.max(1, Math.min(req.targetCount(), new ItemStack(target).getMaxStackSize()));

		double give = ValueTable.valueOf(src) * n;
		double get = ValueTable.valueOf(target) * tn;
		double chance = UpgradeMath.chance(give, get);

		boolean win = player.getRandom().nextDouble() < chance;

		src.shrink(n);

		if (win) {
			ItemStack out = new ItemStack(target, tn);
			inv.add(out);
			if (!out.isEmpty()) {
				player.level().addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(
					player.level(), player.getX(), player.getY(), player.getZ(), out));
			}
			player.sendSystemMessage(Component.literal("Победа! Шанс был "
					+ String.format(java.util.Locale.ROOT, "%.1f", chance * 100) + "%"));
		} else {
			player.sendSystemMessage(Component.literal("Не повезло... Шанс был "
					+ String.format(java.util.Locale.ROOT, "%.1f", chance * 100) + "%"));
		}

		ServerPlayNetworking.send(player, new UpgradeResultPayload(win, (int) Math.round(chance * 1000)));
	}
}
