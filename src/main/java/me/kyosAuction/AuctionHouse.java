package me.kyosAuction;

import net.luckperms.api.LuckPerms;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class AuctionHouse extends JavaPlugin implements Listener {
    private AuctionManager auctionManager;
    private UserEarningManager userEarningManager;
    private Economy econ;
    private LuckPerms luckPerms;
    public static FileConfiguration config;

    private final NamespacedKey sortTag = new NamespacedKey(this, "sortTag");
    private final NamespacedKey pageTag = new NamespacedKey(this, "pageTag");
    private final NamespacedKey searchTag = new NamespacedKey(this, "searchTag");

    private final Map<UUID, Long> clickCooldowns = new HashMap<>();
    public static final Map<UUID, Long> salesPerPlayer = new HashMap<>();

    private final List<String> validSubCommands = Arrays.asList("sell", "help", "claim", "search", "collect");
    private final List<Integer> itemSlots = Arrays.asList(
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34
    );

    @Override
    public void onEnable() {
        if (!setupEconomy()) {
            getLogger().severe("Vault / Economy plugin not found! Shutting down...");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        if (Bukkit.getPluginManager().isPluginEnabled("LuckPerms")) {
            // LuckPerms is available, safe to use the API
            net.luckperms.api.LuckPerms luckPerms = net.luckperms.api.LuckPermsProvider.get();
        }

        // Idk, but StackOverflow told me to put this here lol
        this.saveDefaultConfig();
        config = this.getConfig();

        DatabaseManager.init(this);

        DatabaseManager.createTableForAuction();
        DatabaseManager.createTableForUsers();
        DatabaseManager.createTableForExpired();

        // Load items to Memory from Database
        this.auctionManager = new AuctionManager();
        auctionManager.loadItemsToMemory();

        this.userEarningManager = new UserEarningManager();
        userEarningManager.loadEarningsToMemory();

        getLogger().info("Memory has been synchronized with the database!");

        Bukkit.getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("ah")).setTabCompleter(new AuctionTabCompleter());
        getLogger().info(getDescription().getName() + " v" + getDescription().getVersion() + " has been enabled!");


        salesPerPlayer.clear();
        Map<UUID, Long> counts = auctionManager.getItems().stream()
                .collect(Collectors.groupingBy(AuctionItem::getSellerUuid, Collectors.counting()));
        salesPerPlayer.putAll(counts);

        getServer().getScheduler().runTaskTimer(this, () -> {
            auctionManager.checkExpired();
        }, 100L, 400L);
    }

    @Override
    public void onDisable() {
        // Plugin shutdown logic
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent e) {
        if(!e.getPlayer().hasPlayedBefore()) {
            return;
        }

        Stream<AuctionItem> itemStream = (auctionManager.getItems().size() > 1000)
                ? auctionManager.getItems().parallelStream()
                : auctionManager.getItems().stream();

        long count = itemStream.filter(item -> Objects.equals(item.getSellerUuid(), e.getPlayer().getUniqueId())).count();
        salesPerPlayer.put(e.getPlayer().getUniqueId(), count);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent e) {
        getServer().getScheduler().runTaskTimer(this, () -> {
            salesPerPlayer.remove(e.getPlayer().getUniqueId());

        }, 0, 10000L);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("ah")) return true;

        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "This command can only be used by a player");
            return true;
        }

        checkRateLimit(player);

        if (args.length == 0) {
            openAuctionGUI(player, 1, "newest", "");
            return true;
        }

        if (!validSubCommands.contains(args[0].toLowerCase())) {
            player.sendMessage(config.getString("messages.unknown-command", "§c[!]§7 Unknown command! Please use /ah help."));
            return true;
        }

        if (args[0].equalsIgnoreCase("sell")) {
            if (args.length < 2) {
                player.sendMessage(config.getString("messages.unknown-command", "§c[!]§7 Unknown command! Please use /ah help."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                return true;
            }

            try {
                double price = Double.parseDouble(args[1]);
                if (price < config.getDouble("settings.min-price", 0.001) || price > config.getDouble("settings.max-price", 1000000000.0)) {
                    String msg = config.getString("messages.invalid-price-range", "§c[!]§7 Price must be between §e%min% $§7 and §e%max% $ §7.");
                    msg = msg.replace("%min%", String.valueOf(config.getDouble("settings.min-price")));
                    msg = msg.replace("%max%", String.valueOf(config.getDouble("settings.max-price")));

                    player.sendMessage(msg);
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                    return true;
                }

                ItemStack heldItem = player.getInventory().getItemInMainHand();
                if (heldItem.getType() == Material.AIR) {
                    player.sendMessage(config.getString("messages.cannot-sell-air", "§c[!]§7 You must hold an item in your hand to sell it."));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                    return true;
                }

                if(salesPerPlayer.getOrDefault(player.getUniqueId(), 0L) >= 5) {
                    String msg = config.getString("messages.max-listings-reached", "§c[!]§7 You have reached your limit of §e%max%§7 active listings.");
                    msg = msg.replace("%max%", config.getString("settings.max-listings-per-player"));
                    player.sendMessage(msg);
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                    return true;
                }

                ItemStack itemToSell = heldItem.clone();
                player.getInventory().setItemInMainHand(null);

                AuctionItem auctionItem = new AuctionItem(player.getUniqueId(), player.getName(), itemToSell, price);
                auctionManager.addItem(auctionItem);

                salesPerPlayer.put(player.getUniqueId(), salesPerPlayer.getOrDefault(player.getUniqueId(), 0L)+1);

                String msg = config.getString("messages.item-listed", "§a[!]§7 Successfully listed §b%item%§7 for §a%price% $§7!");
                msg = msg.replace("%price%", String.valueOf(price));
                msg = msg.replace("%item%", auctionItem.getOriginalItem().getItemMeta().hasDisplayName() ? auctionItem.getOriginalItem().getItemMeta().getDisplayName() : auctionItem.getOriginalItem().getType().name());

                player.sendMessage(msg);
                player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
            } catch (NumberFormatException e) {
                player.sendMessage(config.getString("messages.invalid-price", "§c[!]§7 Please enter a valid positive number for the price."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
            }
            return true;
        }
        if (args[0].equalsIgnoreCase("help")) {
            player.sendMessage("""
                §8§m--------------------------------------------------
                  §e§lKYO'S AUCTION HOUSE §8• §7Help & Commands
                §8§m--------------------------------------------------
                
                  §e/ah §8» §fOpen the auction house (GUI)
                  §e/ah sell <price> §8» §fSell the item in your hand
                  §e/ah claim §8» §fClaim earnings from offline sales
                  §e/ah search <name> §8» §fSearch for items by name
                
                  §8• §7Tip: §fYour items stay on the market for 24h.
                §8§m--------------------------------------------------""");
            return true;
        }
        if(args[0].equalsIgnoreCase("claim")) {
            claimEarnings(player);
            return true;
        }
        if(args[0].equalsIgnoreCase("collect")) {
            claimExpired(player);
            return true;
        }
        if (args[0].equalsIgnoreCase("search")) {
            if (args.length < 2) {
                player.sendMessage(config.getString("messages.unknown-command", "§c[!]§7 Unknown command! Please use /ah help."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                return true;
            }

            String searchQuery = args[1];
            openAuctionGUI(player, 1, "newest", searchQuery);
            return true;
        }

        return true;
    }

    @EventHandler
    public void InvClick(InventoryClickEvent e) {
        InventoryView view = e.getView();
        if (!(e.getInventory().getHolder() instanceof AuctionHouseHolder)) return;
        e.setCancelled(true);

        if (e.getClickedInventory() != view.getTopInventory()) return;
        if (e.getClick() != ClickType.LEFT) return;

        ItemStack item = e.getCurrentItem();
        if (item == null || item.getType() == Material.AIR) return;

        Player player = (Player) e.getWhoClicked();

        checkRateLimit(player);

        ItemStack sortItem = view.getTopInventory().getItem(49);
        if (sortItem == null || !sortItem.hasItemMeta()) return;

        String currentMode = sortItem.getItemMeta().getPersistentDataContainer().getOrDefault(sortTag, PersistentDataType.STRING, "newest");
        int currentPage = Integer.parseInt(sortItem.getItemMeta().getPersistentDataContainer().getOrDefault(pageTag, PersistentDataType.STRING, "1"));
        String searchQuery = sortItem.getItemMeta().getPersistentDataContainer().getOrDefault(searchTag, PersistentDataType.STRING, "");

        List<AuctionItem> sortedItems = auctionManager.getFilteredAndSortedListings(currentMode, searchQuery);
        int maxPages = (int) Math.ceil((double) sortedItems.size() / 21);
        if (maxPages == 0) maxPages = 1;

        // --- CLAIM EXPIRED BUTTON (Slot 46) ---
        if(e.getSlot() == 46) {
            claimExpired(player);
            return;
        }

        // --- PREVIOUS PAGE BUTTON (Slot 48) ---
        if (e.getSlot() == 48) {
            int targetPage = currentPage - 1;
            if (targetPage < 1) {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 1.0f);
                return;
            }
            player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1.0f, 1.0f);
            openAuctionGUI(player, targetPage, currentMode, searchQuery);
            return;
        }

        // --- SORT BUTTON (Slot 49) ---
        if (e.getSlot() == 49) {
            String nextMode = switch (currentMode) {
                case "newest" -> "lowest";
                case "lowest" -> "highest";
                case "highest" -> "oldest";
                default -> "newest";
            };

            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 1.0f, 1.4f);
            openAuctionGUI(player, 1, nextMode, searchQuery);
            return;
        }

        // --- NEXT PAGE BUTTON (Slot 50) ---
        if (e.getSlot() == 50) {
            int targetPage = currentPage + 1;
            if (targetPage > maxPages) {
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 1.0f);
                return;
            }
            player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 1.0f, 1.0f);
            openAuctionGUI(player, targetPage, currentMode, searchQuery);
            return;
        }

        // --- CLAIM EARNINGS BUTTON (Slot 52) ---
        if (e.getSlot() == 52) {
            claimEarnings(player);
            openAuctionGUI(player, currentPage, currentMode, searchQuery);
            return;
        }

        // --- ITEM PURCHASE OR WITHDRAWAL LOGIC ---
        int clickedSlot = e.getSlot();
        if (itemSlots.contains(clickedSlot)) {
            int targetIndex = ((currentPage - 1) * 21) + itemSlots.indexOf(clickedSlot);

            if (targetIndex >= sortedItems.size()) return;

            AuctionItem targetItem = sortedItems.get(targetIndex);

            if (player.getUniqueId().equals(targetItem.getSellerUuid())) {
                if (player.getInventory().firstEmpty() == -1) {
                    player.sendMessage(config.getString("messages.inventory-full", "§c[!]§7 Your inventory is full! Please make space first."));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                    return;
                }


                if(!auctionManager.removeItem(targetItem)) {
                    player.sendMessage(config.getString("item-already-bought", "§c[!]§7 This item has already been bought."));
                    player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                    return;
                }
                player.getInventory().addItem(targetItem.getOriginalItem());
                salesPerPlayer.put(targetItem.getSellerUuid(), salesPerPlayer.get(targetItem.getSellerUuid())-1);

                player.sendMessage(config.getString("messages.item-canceled", "§e[!]§7 Successfully withdrew your item from sale."));
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
                openAuctionGUI(player, currentPage, currentMode, searchQuery);
                return;
            }

            if (econ.getBalance(player) < targetItem.getPrice()) {
                player.sendMessage(config.getString("messages.not-enough-money", "§c[!]§7 You don't have enough money to purchase this item."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                return;
            }

            if (player.getInventory().firstEmpty() == -1) {
                player.sendMessage(config.getString("messages.inventory-full", "§c[!]§7 Your inventory is full! Please make space first."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                return;
            }

            econ.withdrawPlayer(player, targetItem.getPrice());
            userEarningManager.updateEarning(targetItem.getSellerUuid(), userEarningManager.getEarnings(targetItem.getSellerUuid()) + targetItem.getPrice());

            player.getInventory().addItem(targetItem.getOriginalItem());
            if(!auctionManager.removeItem(targetItem)) {
                player.sendMessage(config.getString("item-already-bought", "§c[!]§7 This item has already been bought."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
                return;
            }
            player.getInventory().addItem(targetItem.getOriginalItem());
            salesPerPlayer.put(targetItem.getSellerUuid(), salesPerPlayer.get(targetItem.getSellerUuid())-1);

            String msg = config.getString("messages.item-bought", "§a[!]§7 You successfully bought §b%item%§7 for §a%price% $§7!");
            msg = msg.replace("%price%",String.valueOf(targetItem.getPrice()));
            msg = msg.replace("%item%", targetItem.getOriginalItem().getItemMeta().hasDisplayName() ? targetItem.getOriginalItem().getItemMeta().getDisplayName() : targetItem.getOriginalItem().getType().name());

            player.sendMessage(msg);
            player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);

            openAuctionGUI(player, currentPage, currentMode, searchQuery);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clickCooldowns.remove(e.getPlayer().getUniqueId());
    }

    private void openAuctionGUI(Player player, int page, String sortMode, String searchQuery) {
        Inventory gui = Bukkit.createInventory(new AuctionHouseHolder(), 54, config.getString("gui.title", "Kyo's Auction House"));

        List<AuctionItem> sortedItems = auctionManager.getFilteredAndSortedListings(sortMode, searchQuery);

        int itemsPerPage = itemSlots.size();
        int maxPages = (int) Math.ceil((double) sortedItems.size() / itemsPerPage);
        if (maxPages == 0) maxPages = 1;

        // Security double check
        if (page < 1) page = 1;
        if (page > maxPages) page = maxPages;

        // --- Dividers ---
        ItemStack divider = createGuiItem(Material.GRAY_STAINED_GLASS_PANE, "§r", null, null, null, null, null, null, null);
        for (int i = 0; i <= 8; i++) gui.setItem(i, divider);
        gui.setItem(9, divider);
        gui.setItem(17, divider);
        gui.setItem(18, divider);
        gui.setItem(26, divider);
        gui.setItem(27, divider);
        gui.setItem(35, divider);
        for (int i = 36; i <= 44; i++) gui.setItem(i, divider);

        // --- Buttons ---
        List<String> searchLore = searchQuery.isEmpty()
                ? Collections.singletonList(ChatColor.GRAY + "Use " + ChatColor.YELLOW + "/ah search <name>" + ChatColor.GRAY + " to filter")
                : Arrays.asList(ChatColor.GRAY + "Active filter: " + ChatColor.YELLOW + searchQuery, ChatColor.GRAY + "Use /ah to clear filter");

        ItemStack searchBtn = createGuiItem(Material.COMPASS, ChatColor.GOLD + "Search Status", searchLore, searchTag, searchQuery, null, null, null, null);
        gui.setItem(45, searchBtn);

        List<String> expiredLore;
        try {
            expiredLore = Collections.singletonList(ChatColor.GRAY+"You have "+ChatColor.GOLD+ DatabaseManager.getExpiredItemCount(player.getUniqueId()).get()+ChatColor.GRAY+" expired items.");
        } catch (InterruptedException | ExecutionException e) {
            throw new RuntimeException(e);
        }
        ItemStack expiredBtn = createGuiItem(Material.CHEST, ChatColor.GOLD + "Expired Items", expiredLore, null, null, null, null, null, null);
        gui.setItem(46, expiredBtn);

        int prevTarget = page - 1;
        List<String> prevLore = Collections.singletonList(
                page > 1 ? ChatColor.GRAY + "Page " + prevTarget + " / " + maxPages
                        : ChatColor.RED + "You are on the first page"
        );
        ItemStack prevBtn = createGuiItem(Material.PAPER, ChatColor.GOLD + "Previous Page", prevLore, sortTag, sortMode, pageTag, String.valueOf(prevTarget), searchTag, searchQuery);
        gui.setItem(48, prevBtn);

        String sortDisplayName = getSortDisplayName(sortMode);
        ItemStack sortBtn = createGuiItem(
                Material.SUNFLOWER,
                ChatColor.GOLD + "Sort Listings",
                Arrays.asList(
                        ChatColor.DARK_AQUA + "Order: " + ChatColor.YELLOW + sortDisplayName,
                        ChatColor.GRAY + "Page: " + ChatColor.WHITE + page + "/" + maxPages
                ),
                sortTag, sortMode,
                pageTag, String.valueOf(page),
                searchTag, searchQuery
        );
        gui.setItem(49, sortBtn);

        int nextTarget = page + 1;
        List<String> nextLore = Collections.singletonList(
                page < maxPages ? ChatColor.GRAY + "Page " + nextTarget + " / " + maxPages
                        : ChatColor.RED + "You are on the last page"
        );
        ItemStack nextBtn = createGuiItem(Material.PAPER, ChatColor.GOLD + "Next Page", nextLore, sortTag, sortMode, pageTag, String.valueOf(nextTarget), searchTag, searchQuery);
        gui.setItem(50, nextBtn);

        gui.setItem(52, createGuiItem(Material.EMERALD, ChatColor.GREEN + "Claim Money", Collections.singletonList(ChatColor.DARK_AQUA + "Claimable balance: " + ChatColor.YELLOW + userEarningManager.getEarnings(player.getUniqueId()) + " $"), null, null, null, null, null, null));
        gui.setItem(53, createGuiItem(Material.BOOK, ChatColor.GOLD + "What is this page?", Arrays.asList(
                ChatColor.GREEN + "This is the Auction House. Here you can ",
                ChatColor.GREEN + "list items for sale and purchase",
                ChatColor.GREEN + "that others have listed for sale.",
                ChatColor.GREEN + "Please check /ah help if you seek help."
        ), null, null, null, null, null, null));

        // --- Items ---
        int startIndex = (page - 1) * itemsPerPage;
        int endIndex = Math.min(startIndex + itemsPerPage, sortedItems.size());

        int slotIndex = 0;
        for (int i = startIndex; i < endIndex; i++) {
            gui.setItem(itemSlots.get(slotIndex), sortedItems.get(i).getDisplayItem());
            slotIndex++;
        }

        player.openInventory(gui);
    }

    private String getSortDisplayName(String mode) {
        switch (mode) {
            case "oldest": return "Oldest First";
            case "lowest": return "Lowest Price First";
            case "highest": return "Highest Price First";
            case "newest":
            default: return "Newest First";
        }
    }

    private void checkRateLimit(Player player) {
        long currentTime = System.currentTimeMillis();
        if (clickCooldowns.containsKey(player.getUniqueId())) {
            long lastClick = clickCooldowns.get(player.getUniqueId());
            if (currentTime - lastClick < 200) {
                player.sendMessage(config.getString("messages.rate-limit", "§c[!]§7 Woaaa, slow down boss, the button/command isn't going anywhere!"));
                return;
            }
        }
        clickCooldowns.put(player.getUniqueId(), currentTime);
    }

    private ItemStack createGuiItem(Material mat, String name, List<String> lore,
                                    NamespacedKey key1, String val1,
                                    NamespacedKey key2, String val2,
                                    NamespacedKey key3, String val3) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null) meta.setLore(lore);
            if (key1 != null && val1 != null) {
                meta.getPersistentDataContainer().set(key1, PersistentDataType.STRING, val1);
            }
            if (key2 != null && val2 != null) {
                meta.getPersistentDataContainer().set(key2, PersistentDataType.STRING, val2);
            }
            if (key3 != null && val3 != null) {
                meta.getPersistentDataContainer().set(key3, PersistentDataType.STRING, val3);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private void claimEarnings(Player player) {
        if (econ != null) {
            if(userEarningManager.getEarnings(player.getUniqueId()) > 0) {
                econ.depositPlayer(player, userEarningManager.getEarnings(player.getUniqueId()));

                String msg = config.getString("messages.money-claimed", "§a[!]§7 You claimed §a%amount% $§7 from your offline sales!");
                msg = msg.replace("%amount%", String.valueOf(userEarningManager.getEarnings(player.getUniqueId())));

                player.sendMessage(msg);
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 2.0f);

                userEarningManager.updateEarning(player.getUniqueId(), 0);
            } else {
                player.sendMessage(config.getString("messages.no-money-to-claim", "§c[!]§7 You have no unclaimed earnings to collect."));
                player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1.0f, 0.5f);
            }
        }
    }

    private void claimExpired(Player player) {
        DatabaseManager.getExpiredItemsList(player.getUniqueId()).thenAccept(items -> {
            if (items.isEmpty()) {
                player.sendMessage(config.getString("messages.failed-collect", "§c[!]§7 You have no expired items to collect!"));
                return;
            }

            Bukkit.getScheduler().runTask(this, () -> {
                Inventory tempInv = Bukkit.createInventory(null, 36);
                tempInv.setContents(player.getInventory().getStorageContents());

                boolean fits = true;
                for (ItemStack item : items) {
                    if (!tempInv.addItem(item).isEmpty()) {
                        fits = false;
                        break;
                    }
                }

                if (!fits) {
                    player.sendMessage(config.getString("messages.inventory-full", "§c[!]§7 Your inventory is full! Please make space first."));
                    return;
                }

                for (ItemStack item : items) {
                    player.getInventory().addItem(item);
                }

                player.sendMessage(config.getString("messages.success-collect", "§a[!]§7 You have successfully collected your expired items!"));

                DatabaseManager.deleteAllExpiredItems(player.getUniqueId());
            });
        });
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            return false;
        }
        econ = rsp.getProvider();
        return true;
    }
}