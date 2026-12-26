package dev.serveranticheat;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;

final class AegisVeilMiningCheck implements Listener {
    private final ServerAntiCheatPlugin plugin;
    private final Map<UUID, OreMiningMetrics> miningMetrics = new HashMap<>();

    AegisVeilMiningCheck(ServerAntiCheatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (!plugin.getConfig().getBoolean("xray.mining-check.enabled", true)
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR
                || player.hasPermission("serveranticheat.bypass.xray")) {
            return;
        }

        Material type = event.getBlock().getType();
        int maximumY = plugin.getConfig().getInt("xray.mining-check.maximum-y", 64);
        if (event.getBlock().getY() > maximumY) {
            return;
        }

        boolean stone = isMiningStone(type);
        boolean valuableOre = isValuableOre(type);
        if (!stone && !valuableOre) {
            return;
        }

        long windowMinutes = Math.min(60, Math.max(1, plugin.getConfig().getLong(
                "xray.mining-check.window-minutes", 10)));
        long windowNanos = windowMinutes * 60_000_000_000L;
        OreMiningMetrics metrics = miningMetrics.computeIfAbsent(
                player.getUniqueId(), ignored -> new OreMiningMetrics());
        OreMiningMetrics.Snapshot snapshot = metrics.record(
                System.nanoTime(),
                event.getBlock().getWorld().getUID(),
                event.getBlock().getX(),
                event.getBlock().getY(),
                event.getBlock().getZ(),
                stone,
                valuableOre,
                windowNanos);

        int minimumStone = plugin.getConfig().getInt("xray.mining-check.minimum-stone-blocks", 128);
        int minimumVeins = plugin.getConfig().getInt("xray.mining-check.minimum-valuable-veins", 5);
        double minimumVeinsPerStone = plugin.getConfig().getDouble(
                "xray.mining-check.minimum-veins-per-stone", 0.025);
        double veinRate = snapshot.valuableOreVeins() / (double) Math.max(1, snapshot.stoneBlocks());
        if (snapshot.stoneBlocks() >= minimumStone
                && snapshot.valuableOreVeins() >= minimumVeins
                && veinRate >= minimumVeinsPerStone) {
            plugin.recordBehaviorAlert(player, "xray-mining",
                    String.format("%d valuable ore veins in %d stone blocks over %d minutes",
                            snapshot.valuableOreVeins(), snapshot.stoneBlocks(),
                            windowMinutes));
        }
    }

    void removePlayer(UUID playerId) {
        miningMetrics.remove(playerId);
    }

    void clear() {
        miningMetrics.clear();
    }

    private boolean isMiningStone(Material type) {
        return switch (type) {
            case STONE, DEEPSLATE, TUFF, ANDESITE, DIORITE, GRANITE,
                    NETHERRACK, BASALT, BLACKSTONE -> true;
            default -> false;
        };
    }

    private boolean isValuableOre(Material type) {
        return switch (type) {
            case DIAMOND_ORE, DEEPSLATE_DIAMOND_ORE,
                    EMERALD_ORE, DEEPSLATE_EMERALD_ORE,
                    ANCIENT_DEBRIS -> true;
            default -> false;
        };
    }
}
