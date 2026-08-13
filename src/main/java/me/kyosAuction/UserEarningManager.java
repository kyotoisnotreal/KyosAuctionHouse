package me.kyosAuction;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class UserEarningManager {
    private final Map<UUID, Double> earningsMap = new HashMap<>();

    public void updateEarning(UUID uuid, double amount) {
        if (uuid == null) return;

        earningsMap.put(uuid, amount);
        DatabaseManager.setUserEarningsAsync(uuid, amount);
    }

    public double getEarnings(UUID uuid) {
        if (uuid == null) return 0.0;
        return earningsMap.getOrDefault(uuid, 0.0);
    }

    public void loadEarningsToMemory() {
        earningsMap.clear();
        Map<UUID, Double> loaded = DatabaseManager.queryAllEarnings();
        earningsMap.putAll(loaded);
    }




}
