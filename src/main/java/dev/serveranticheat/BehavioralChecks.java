package dev.serveranticheat;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;

final class BehavioralChecks implements Listener {
    private final ServerAntiCheatPlugin plugin;
    private final Map<UUID, Map<String, ArrayDeque<Long>>> actionSamples = new HashMap<>();
    private final Map<UUID, MovementSamples> movementSamples = new HashMap<>();

    BehavioralChecks(ServerAntiCheatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            recordRate(event.getPlayer(), "fast-break", "checks.fast-break", 15, 2,
                    "rapid block breaking");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            recordRate(event.getPlayer(), "fast-place", "checks.fast-place", 24, 2,
                    "rapid block placement");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && event.getEntity() instanceof EnderCrystal) {
            recordRate(player, "crystal-aura", "checks.crystal-aura", 12, 2,
                    "rapid end-crystal hits");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAnchorUse(PlayerInteractEvent event) {
        if (event.getClickedBlock() != null
                && event.getClickedBlock().getType() == Material.RESPAWN_ANCHOR
                && event.getAction().isRightClick()
                && event.getHand() == EquipmentSlot.HAND) {
            recordRate(event.getPlayer(), "auto-anchor", "checks.auto-anchor", 8, 2,
                    "rapid respawn-anchor interactions");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotemUse(EntityResurrectEvent event) {
        if (event.getEntity() instanceof Player player) {
            recordRate(player, "auto-totem", "checks.auto-totem", 3, 30,
                    "repeated totem activations");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (event instanceof PlayerTeleportEvent) {
            movementSamples.remove(player.getUniqueId());
            return;
        }
        if (isMovementExempt(player)) {
            movementSamples.remove(player.getUniqueId());
            return;
        }

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || !from.getWorld().equals(to.getWorld())) {
            movementSamples.remove(player.getUniqueId());
            return;
        }
        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (distance < 0.0001) {
            return;
        }

        long now = System.nanoTime();
        MovementSamples samples = movementSamples.computeIfAbsent(
                player.getUniqueId(), ignored -> new MovementSamples());
        samples.events.addLast(now);
        samples.movements.addLast(new MovementSample(now, distance, !player.isOnGround(), player.isHandRaised()));
        prune(samples, now);

        int timerLimit = plugin.getConfig().getInt("checks.timer.max-move-events", 50);
        long timerWindow = secondsToNanos(plugin.getConfig().getDouble("checks.timer.window-seconds", 2));
        if (countWithin(samples.events, now, timerWindow) >= Math.max(1, timerLimit)) {
            recordRate(player, "timer", "checks.timer", Math.max(1, timerLimit), 2,
                    "excessive movement updates");
        }

        long speedWindow = secondsToNanos(plugin.getConfig().getDouble("checks.speed.window-seconds", 1.5));
        double speed = blocksPerSecond(samples.movements, now, speedWindow, false, false);
        double speedLimit = plugin.getConfig().getDouble("checks.speed.max-blocks-per-second", 12.0);
        if (speed >= speedLimit) {
            recordRate(player, "speed", "checks.speed", 1, 2,
                    String.format("%.1f blocks/second", speed));
        }

        double strafeSpeed = blocksPerSecond(samples.movements, now, speedWindow, true, false);
        double strafeLimit = plugin.getConfig().getDouble("checks.strafe.max-air-blocks-per-second", 10.0);
        if (strafeSpeed >= strafeLimit) {
            recordRate(player, "strafe", "checks.strafe", 1, 2,
                    String.format("%.1f airborne blocks/second", strafeSpeed));
        }

        double noSlowSpeed = blocksPerSecond(samples.movements, now, speedWindow, false, true);
        double noSlowLimit = plugin.getConfig().getDouble("checks.no-slow.max-blocks-per-second", 8.0);
        if (noSlowSpeed >= noSlowLimit) {
            recordRate(player, "no-slow", "checks.no-slow", 1, 2,
                    String.format("%.1f blocks/second while using an item", noSlowSpeed));
        }
    }

    void removePlayer(UUID playerId) {
        actionSamples.remove(playerId);
        movementSamples.remove(playerId);
    }

    void clear() {
        actionSamples.clear();
        movementSamples.clear();
    }

    private void recordRate(
            Player player, String check, String configPath, int defaultLimit, double defaultWindowSeconds,
            String evidence) {
        long now = System.nanoTime();
        long windowNanos = secondsToNanos(plugin.getConfig().getDouble(
                configPath + ".window-seconds", defaultWindowSeconds));
        int limit = Math.max(1, plugin.getConfig().getInt(configPath + ".max-events", defaultLimit));
        ArrayDeque<Long> samples = actionSamples
                .computeIfAbsent(player.getUniqueId(), ignored -> new HashMap<>())
                .computeIfAbsent(check, ignored -> new ArrayDeque<>());
        samples.addLast(now);
        while (!samples.isEmpty() && now - samples.peekFirst() > windowNanos) {
            samples.removeFirst();
        }
        if (samples.size() >= limit) {
            plugin.recordBehaviorFlag(player, check, evidence + " (" + samples.size()
                    + " events in " + windowNanos / 1_000_000_000.0 + "s)");
        }
    }

    private boolean isMovementExempt(Player player) {
        return player.hasPermission("serveranticheat.bypass.movement")
                || player.getAllowFlight()
                || player.isFlying()
                || player.isInsideVehicle()
                || player.isGliding()
                || player.isSwimming()
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR
                || player.hasPotionEffect(PotionEffectType.SPEED)
                || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)
                || player.getLocation().getBlock().isLiquid()
                || player.getEyeLocation().getBlock().isLiquid();
    }

    private void prune(MovementSamples samples, long now) {
        long cutoff = now - secondsToNanos(3);
        while (!samples.events.isEmpty() && samples.events.peekFirst() < cutoff) {
            samples.events.removeFirst();
        }
        while (!samples.movements.isEmpty() && samples.movements.peekFirst().timestamp < cutoff) {
            samples.movements.removeFirst();
        }
    }

    private int countWithin(ArrayDeque<Long> samples, long now, long windowNanos) {
        int count = 0;
        for (Iterator<Long> iterator = samples.descendingIterator(); iterator.hasNext();) {
            if (now - iterator.next() > windowNanos) {
                break;
            }
            count++;
        }
        return count;
    }

    private double blocksPerSecond(
            ArrayDeque<MovementSample> samples, long now, long windowNanos,
            boolean airborneOnly, boolean whileUsingItem) {
        double distance = 0;
        long firstTimestamp = now;
        for (Iterator<MovementSample> iterator = samples.descendingIterator(); iterator.hasNext();) {
            MovementSample sample = iterator.next();
            if (now - sample.timestamp > windowNanos) {
                break;
            }
            if ((!airborneOnly || sample.airborne) && (!whileUsingItem || sample.usingItem)) {
                distance += sample.distance;
                firstTimestamp = sample.timestamp;
            }
        }
        double elapsedSeconds = (now - firstTimestamp) / 1_000_000_000.0;
        return elapsedSeconds < 0.5 ? 0 : distance / elapsedSeconds;
    }

    private long secondsToNanos(double seconds) {
        return (long) (Math.max(0.1, seconds) * 1_000_000_000L);
    }

    private static final class MovementSamples {
        private final ArrayDeque<Long> events = new ArrayDeque<>();
        private final ArrayDeque<MovementSample> movements = new ArrayDeque<>();
    }

    private record MovementSample(long timestamp, double distance, boolean airborne, boolean usingItem) {
    }
}
