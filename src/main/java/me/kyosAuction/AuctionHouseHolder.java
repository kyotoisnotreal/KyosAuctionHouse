package me.kyosAuction;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

public class AuctionHouseHolder implements InventoryHolder {
    @Override
    public Inventory getInventory() {
        return null; // Prevents inv exploit
    }
}