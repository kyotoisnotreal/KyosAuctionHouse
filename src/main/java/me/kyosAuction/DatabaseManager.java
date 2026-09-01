package me.kyosAuction;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;


public class DatabaseManager {
    private static AuctionHouse plugin;

    public static void init(AuctionHouse instance) {
        plugin = instance;
    }

    private static Connection getConnection() throws SQLException {
        String type = plugin.getConfig().getString("database.type", "SQLITE").toUpperCase();

        if(type.equals("SQLITE")) {
            if (!plugin.getDataFolder().exists()) {
                plugin.getDataFolder().mkdirs();
            }

            File dbFile = new File(plugin.getDataFolder(), "auctions.db");
            if (!dbFile.exists()) {
                try {
                    dbFile.createNewFile();
                } catch (IOException e) {
                    plugin.getLogger().severe("Could not create database file!");
                    plugin.getServer().getPluginManager().disablePlugin(plugin);
                    throw new SQLException("Failed to create database file", e);
                }
            }

            String url = "jdbc:sqlite:" + dbFile.getAbsolutePath();
            return DriverManager.getConnection(url);
        } else {
            String host = plugin.getConfig().getString("database.mysql.host", "localhost");
            int port = plugin.getConfig().getInt("database.mysql.port", 3306);
            String database = plugin.getConfig().getString("database.mysql.database", "spigot");
            String username = plugin.getConfig().getString("database.mysql.username", "root");
            String password = plugin.getConfig().getString("database.mysql.password", "CHANGE_ME");
            boolean useSSL = plugin.getConfig().getBoolean("database.mysql.useSSL", false);

            String url = "jdbc:mysql://" + host + ":" + port + "/" + database + "?useSSL="+useSSL;
            return DriverManager.getConnection(url, username, password);
        }

    }

    public static void createTableForAuction() {
        String sql = "CREATE TABLE IF NOT EXISTS auctions (" +
                "id VARCHAR(36) PRIMARY KEY, " +
                "seller_uuid VARCHAR(36) NOT NULL, " +
                "seller_name VARCHAR(16) NOT NULL, " +
                "item_data TEXT NOT NULL, " +
                "price DOUBLE NOT NULL, " +
                "listed_at BIGINT NOT NULL" +
                ");";

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            stmt.execute(sql);

        } catch (SQLException e) {
            AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);
            main.getLogger().severe("Could not create database table!");
            e.printStackTrace();
        }
    }

    public static void createTableForUsers() {
        String sql = "CREATE TABLE IF NOT EXISTS user_balances (" +
                "uuid VARCHAR(36) NOT NULL PRIMARY KEY, " +
                "amount DOUBLE NOT NULL DEFAULT 0.0" +
                ");";

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            stmt.execute(sql);

        } catch (SQLException e) {
            AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);
            main.getLogger().severe("Could not create database table!");
            e.printStackTrace();
        }
    }

    public static void createTableForExpired() {
        String sql = "CREATE TABLE IF NOT EXISTS expired_items (" +
                "id INT AUTO_INCREMENT PRIMARY KEY, " +
                "uuid VARCHAR(36) NOT NULL, " +
                "item TEXT NOT NULL" +
                ");";

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {

            stmt.execute(sql);

        } catch (SQLException e) {
            AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);
            main.getLogger().severe("Could not create database table!");
            e.printStackTrace();
        }
    }

    public static List<AuctionItem> queryItems() {
        List<AuctionItem> items = new ArrayList<>();
        String sql = "SELECT id, seller_uuid, seller_name, item_data, price, listed_at FROM auctions";

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {

            while (rs.next()) {
                try {
                    UUID id = UUID.fromString(rs.getString("id"));
                    UUID sellerUuid = UUID.fromString(rs.getString("seller_uuid"));
                    String sellerName = rs.getString("seller_name");

                    String itemBase64 = rs.getString("item_data");
                    ItemStack item = ItemSerializer.fromBase64(itemBase64);

                    if (item == null) {
                        Bukkit.getLogger().warning("[KyosAuction] Could not deserialize item ID: " + id);
                        continue;
                    }

                    double price = rs.getDouble("price");
                    long listedAt = rs.getLong("listed_at");

                    AuctionItem auctionItem = new AuctionItem(id, sellerUuid, sellerName, item, price, listedAt);
                    items.add(auctionItem);

                } catch (Exception innerException) {
                    Bukkit.getLogger().severe("[KyosAuction] Error parsing single auction row from database!");
                    innerException.printStackTrace();
                }
            }

        } catch (SQLException e) {
            AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);
            main.getLogger().severe("Could not query auction items from database!");
            e.printStackTrace();
        }

        return items;
    }

    public static Map<UUID, Double> queryAllEarnings() {
        Map<UUID, Double> map = new HashMap<>();
        String sql = "SELECT uuid, amount FROM user_balances";

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {

            while (rs.next()) {
                UUID uuid = UUID.fromString(rs.getString("uuid"));
                double amount = rs.getDouble("amount");
                map.put(uuid, amount);
            }

        } catch (SQLException e) {
            Bukkit.getLogger().severe("Failed to query user earnings from database!");
            e.printStackTrace();
        }

        return map;
    }

    public static void setUserEarningsAsync(UUID uuid, double amount) {
        if (uuid == null) return;

        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        Bukkit.getScheduler().runTaskAsynchronously(main, () -> {
            String sql = "INSERT OR REPLACE INTO user_balances (uuid, amount) VALUES (?, ?)";

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, uuid.toString());
                pstmt.setDouble(2, amount);

                pstmt.executeUpdate();

            } catch (SQLException e) {
                main.getLogger().severe("Failed to set user earnings for UUID: " + uuid);
                e.printStackTrace();
            }
        });
    }

    public static void saveItemAsync(AuctionItem item) {
        if (item == null) return;

        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        Bukkit.getScheduler().runTaskAsynchronously(main, () -> {
            String sql = "INSERT INTO auctions (id, seller_uuid, seller_name, item_data, price, listed_at) VALUES (?, ?, ?, ?, ?, ?)";

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, item.getId().toString());
                pstmt.setString(2, item.getSellerUuid().toString());
                pstmt.setString(3, item.getSellerName());
                pstmt.setString(4, ItemSerializer.toBase64(item.getOriginalItem()));
                pstmt.setDouble(5, item.getPrice());
                pstmt.setLong(6, item.getListedAt());

                pstmt.executeUpdate();

            } catch (SQLException e) {
                main.getLogger().severe("Something went wrong while saving item: " + item.getId());
                e.printStackTrace();
            }
        });
    }

    public static void deleteItemAsync(UUID auctionId) {
        if (auctionId == null) return;

        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        Bukkit.getScheduler().runTaskAsynchronously(main, () -> {
            String sql = "DELETE FROM auctions WHERE id = ?";

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, auctionId.toString());
                pstmt.executeUpdate();

            } catch (SQLException e) {
                main.getLogger().severe("Failed to delete auction item: " + auctionId);
                e.printStackTrace();
            }
        });
    }

    public static void insertExpiredItem(UUID uuid, ItemStack item) {
        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        String serializedItem = ItemSerializer.toBase64(item);

        Bukkit.getScheduler().runTaskAsynchronously(main, () -> {
            String sql = "INSERT INTO expired_items (uuid, item) VALUES (?, ?)";

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, uuid.toString());
                pstmt.setString(2, serializedItem);

                pstmt.executeUpdate();

            } catch (SQLException e) {
                main.getLogger().severe("Failed to insert expired item for: " + uuid);
                e.printStackTrace();
            }
        });
    }

    public static void deleteAllExpiredItems(UUID uuid) {
        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        Bukkit.getScheduler().runTaskAsynchronously(main, () -> {
            String sql = "DELETE FROM expired_items WHERE uuid = ?";

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, uuid.toString());
                pstmt.executeUpdate();

            } catch (SQLException e) {
                main.getLogger().severe("Failed to delete all expired items for: " + uuid);
                e.printStackTrace();
            }
        });
    }

    public static CompletableFuture<List<ItemStack>> getExpiredItemsList(UUID uuid) {
        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        return CompletableFuture.supplyAsync(() -> {
            List<ItemStack> items = new ArrayList<>();
            String sql = "SELECT item FROM expired_items WHERE uuid = ?";

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, uuid.toString());

                try (ResultSet rs = pstmt.executeQuery()) {
                    while (rs.next()) {
                        String serializedItem = rs.getString("item");

                        ItemStack itemStack = ItemSerializer.fromBase64(serializedItem);

                        if (itemStack != null) {
                            items.add(itemStack);
                        }
                    }
                }

            } catch (SQLException e) {
                main.getLogger().severe("Failed to load expired items for: " + uuid);
                e.printStackTrace();
            }

            return items;
        });
    }

    public static CompletableFuture<Integer> getExpiredItemCount(UUID uuid) {
        AuctionHouse main = JavaPlugin.getPlugin(AuctionHouse.class);

        return CompletableFuture.supplyAsync(() -> {
            String sql = "SELECT COUNT(*) FROM expired_items WHERE uuid = ?";
            int count = 0;

            try (Connection conn = getConnection();
                 PreparedStatement pstmt = conn.prepareStatement(sql)) {

                pstmt.setString(1, uuid.toString());

                try (ResultSet rs = pstmt.executeQuery()) {
                    if (rs.next()) {
                        count = rs.getInt(1);
                    }
                }

            } catch (SQLException e) {
                main.getLogger().severe("Failed to count expired items for: " + uuid);
                e.printStackTrace();
            }

            return count;
        });
    }



}
