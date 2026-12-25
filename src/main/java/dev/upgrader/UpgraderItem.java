package dev.upgrader;

import dev.upgrader.client.UpgraderClient;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** Предмет, который берётся в руку; ПКМ открывает экран рулетки. */
public class UpgraderItem extends Item {
	public UpgraderItem(Item.Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide()) {
			UpgraderClient.openScreen();
		}
		return InteractionResult.SUCCESS;
	}
}
