package org.mtr.catenarytool.item;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;
import org.mtr.catenarytool.client.ClientHooks;

public final class CatenaryToolItem extends Item {

    public CatenaryToolItem(Settings settings) {
        super(settings);
    }

    @Override
    public TypedActionResult<ItemStack> use(World world, PlayerEntity user, Hand hand) {
        ItemStack stack = user.getStackInHand(hand);
        if (world.isClient) {
            ClientHooks.openSettings();
        }
        return TypedActionResult.success(stack, world.isClient());
    }
}
