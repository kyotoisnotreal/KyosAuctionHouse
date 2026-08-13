package me.kyosAuction;

import org.bukkit.ChatColor;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.Format;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

public class AuctionItem {

    private final UUID id;
    private final UUID sellerUuid;
    private final String sellerName;
    private final ItemStack originalItem;
    private final double price;
    private final long listedAt;

    public AuctionItem(UUID sellerUuid, String sellerName, ItemStack originalItem, double price) {
        this.id = UUID.randomUUID();
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.originalItem = originalItem.clone();
        this.price = price;
        this.listedAt = System.currentTimeMillis();
    }

    public AuctionItem(UUID id, UUID sellerUuid, String sellerName, ItemStack originalItem, double price, long listedAt) {
        this.id = id;
        this.sellerUuid = sellerUuid;
        this.sellerName = sellerName;
        this.originalItem = originalItem.clone();
        this.price = price;
        this.listedAt = listedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getSellerUuid() {
        return sellerUuid;
    }

    public String getSellerName() {
        return sellerName;
    }

    public ItemStack getOriginalItem() {
        return originalItem.clone();
    }

    public double getPrice() {
        return price;
    }

    public long getListedAt() {
        return listedAt;
    }

    public ItemStack getDisplayItem() {
        ItemStack display = originalItem.clone();
        ItemMeta meta = display.getItemMeta();

        if (meta != null) {
            List<String> lore = meta.hasLore() ? meta.getLore() : new ArrayList<>();
            if (lore == null) lore = new ArrayList<>();

            lore.add("");
            lore.add(ChatColor.GRAY + "-------------------");
            lore.add(ChatColor.YELLOW + "Seller: " + ChatColor.WHITE + sellerName);
            lore.add(ChatColor.YELLOW + "Price: " + ChatColor.GOLD + price + " $");
            lore.add(ChatColor.YELLOW + "Time: " + ChatColor.GOLD + convertTime(getListedAt()));
            lore.add(ChatColor.GRAY + "-------------------");
            lore.add(ChatColor.GREEN + "Right click to buy this item!");

            meta.setLore(lore);
            display.setItemMeta(meta);
        }

        return display;
    }

    private String convertTime(long time){
        Date date = new Date(time);
        Format format = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss");
        return format.format(date);
    }
}