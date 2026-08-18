package me.kyosAuction;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import javax.xml.crypto.Data;
import java.util.*;

public class AuctionManager {
    private final List<AuctionItem> activeListings = new ArrayList<>();

    public void addItem(AuctionItem auctionItem) {
        activeListings.add(auctionItem);
        DatabaseManager.saveItemAsync(auctionItem);
    }

//    public void removeItem(AuctionItem auctionItem) {
//        activeListings.remove(auctionItem);
//        DatabaseManager.deleteItemAsync(auctionItem.getId());
//    }

    public synchronized boolean removeItem(AuctionItem auctionItem) {
        if (activeListings.contains(auctionItem)) {
            activeListings.remove(auctionItem);

            DatabaseManager.deleteItemAsync(auctionItem.getId());

            return true;
        }

        return false;
    }

    public List<AuctionItem> getItems() {
        return activeListings;
    }

    public void loadItemsToMemory() {
        activeListings.clear();
        List<AuctionItem> itemsFromDb = DatabaseManager.queryItems();
        activeListings.addAll(itemsFromDb);
    }

    public List<AuctionItem> getFilteredAndSortedListings(String sortType, String searchQuery) {
        List<AuctionItem> result = new ArrayList<>(activeListings);

        if (searchQuery != null && !searchQuery.trim().isEmpty()) {
            String query = searchQuery.toLowerCase().trim();
            result = result.stream()
                    .filter(item -> {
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
                    })
                    .toList();
        }

        List<AuctionItem> sortedResult = new ArrayList<>(result);
        String mode = (sortType != null) ? sortType.toLowerCase() : "newest";

        switch (mode) {
            case "oldest":
                sortedResult.sort(Comparator.comparingLong(AuctionItem::getListedAt));
                break;
            case "lowest":
                sortedResult.sort(Comparator.comparingDouble(AuctionItem::getPrice));
                break;
            case "highest":
                sortedResult.sort(Comparator.comparingDouble(AuctionItem::getPrice).reversed());
                break;
            case "newest":
            default:
                sortedResult.sort(Comparator.comparingLong(AuctionItem::getListedAt).reversed());
                break;
        }

        return sortedResult;
    }
}