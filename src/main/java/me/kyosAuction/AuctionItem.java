package me.kyosAuction;

import org.bukkit.ChatColor;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

        long remainingMs = (getListedAt() + getExpireTimeFromConfig()) - System.currentTimeMillis();

        if (meta != null) {
            List<String> lore = meta.hasLore() ? meta.getLore() : new ArrayList<>();
            if (lore == null) lore = new ArrayList<>();

            lore.add("");
            lore.add(ChatColor.GRAY + "-------------------");
            lore.add(ChatColor.YELLOW + "Seller: " + ChatColor.WHITE + sellerName);
            lore.add(ChatColor.YELLOW + "Price: " + ChatColor.GOLD + price + " $");
            lore.add(ChatColor.YELLOW + "Expire in: " + ChatColor.GOLD + formatTimeLeft(remainingMs));
            lore.add(ChatColor.GRAY + "-------------------");
            lore.add(ChatColor.GREEN + "Right click to buy this item!");

            meta.setLore(lore);
            display.setItemMeta(meta);
        }

        return display;
    }

    private String formatTimeLeft(long millis) {
        if (millis <= 0) {
            return "Expired";
        }

        long seconds = millis / 1000;
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;

        return String.format("%02dh %02dm", hours, minutes);
    }

    private long getExpireTimeFromConfig() {
        Pattern TIME_PATTERN = Pattern.compile("^(\\d+)\\s*([a-zA-Z]+)?$");

        String unformattedTime = AuctionHouse.config.getString("settings.expire-time");
        if (unformattedTime == null || unformattedTime.isBlank()) {
            return 24 * 3600 * 1000L;
        }

        Matcher matcher = TIME_PATTERN.matcher(unformattedTime.strip());

        if (!matcher.matches()) {
            return 24 * 3600 * 1000L;
        }

        long time = Long.parseLong(matcher.group(1));
        String unit = matcher.group(2) != null ? matcher.group(2).toLowerCase() : "d";

        long multiplier = switch (unit) {
            case "s", "sec" -> 1L;
            case "m", "min" -> 60L;
            case "h", "hour" -> 3600L;
            case "d", "day" -> 86400L;
            default -> 86400L;
        };

        return time * multiplier * 1000L;
    }
}