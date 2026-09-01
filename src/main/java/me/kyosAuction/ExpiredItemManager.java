package me.kyosAuction;

import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.UUID;


public class ExpiredItemManager {

    public int getExpiredItemCount(UUID uuid) {
        return 2;
    }

    public List<ItemStack> getExpiredItems(UUID uuid) {
        return Collections.emptyList();
    }

    public void syncWithDatabase(UUID uuid, List<ItemStack> list) {

    }
}
