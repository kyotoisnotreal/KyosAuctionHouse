package me.kyosAuction;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static me.kyosAuction.AuctionHouse.salesPerPlayer;

public class AuctionManager {
    private final List<AuctionItem> activeListings = new CopyOnWriteArrayList<>();

    public void addItem(AuctionItem auctionItem) {
        activeListings.add(auctionItem);
        synchronized (expireQueue) {
            expireQueue.add(auctionItem);
        }
        DatabaseManager.saveItemAsync(auctionItem);
    }

    public boolean removeItem(AuctionItem auctionItem) {
        boolean removed = activeListings.remove(auctionItem);
        if (removed) {
            DatabaseManager.deleteItemAsync(auctionItem.getId());
        }
        return removed;
    }

    public List<AuctionItem> getItems() {
        return activeListings;
    }

    public void loadItemsToMemory() {
        List<AuctionItem> itemsFromDb = DatabaseManager.queryItems();
        activeListings.clear();
        activeListings.addAll(itemsFromDb);
        expireQueue.addAll(itemsFromDb);
    }

    public List<AuctionItem> getFilteredAndSortedListings(String sortType, String searchQuery) {
        var stream = activeListings.stream();

        if (searchQuery != null && !searchQuery.trim().isEmpty()) {
            String query = searchQuery.toLowerCase().trim();
            stream = stream.filter(item -> matchesSearch(item, query));
        }

        Comparator<AuctionItem> comparator = switch (sortType != null ? sortType.toLowerCase() : "newest") {
            case "oldest" -> Comparator.comparingLong(AuctionItem::getListedAt);
            case "lowest" -> Comparator.comparingDouble(AuctionItem::getPrice);
            case "highest" -> Comparator.comparingDouble(AuctionItem::getPrice).reversed();
            default -> Comparator.comparingLong(AuctionItem::getListedAt).reversed(); // "newest"
        };

        return stream.sorted(comparator).toList();
    }

    private boolean matchesSearch(AuctionItem item, String query) {
        ItemStack stack = item.getOriginalItem();
        if (stack == null || stack.getType() == Material.AIR) return false;

        if (stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()) {
            String displayName = stack.getItemMeta().getDisplayName().toLowerCase();
            if (displayName.contains(query)) {
                return true;
            }
        }

        String materialName = stack.getType().name().toLowerCase().replace("_", " ");
        return materialName.contains(query);
    }

    private final PriorityQueue<AuctionItem> expireQueue = new PriorityQueue<>(
            Comparator.comparingLong(AuctionItem::getListedAt)
    );

    public void checkExpired() {
        long now = System.currentTimeMillis();
        long cutoffTime = now - getExpireTimeFromConfig();

        synchronized (expireQueue) {
            while (!expireQueue.isEmpty() && expireQueue.peek().getListedAt() <= cutoffTime) {
                AuctionItem expired = expireQueue.poll();

                if (activeListings.contains(expired)) {
                    salesPerPlayer.computeIfPresent(expired.getSellerUuid(), (uuid, count) -> Math.max(0, count - 1));
                    removeItem(expired);
                    DatabaseManager.insertExpiredItem(expired.getSellerUuid(), expired.getOriginalItem());
                }
            }
        }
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