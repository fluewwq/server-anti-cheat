package dev.serveranticheat;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;

final class BehavioralChecks implements Listener {
    private final ServerAntiCheatPlugin plugin;
    private final Map<UUID, Map<String, ArrayDeque<Long>>> actionSamples = new HashMap<>();
    private final Map<UUID, MovementSamples> movementSamples = new HashMap<>();
    private final Map<UUID, BowShot> bowShots = new HashMap<>();
    private final Map<UUID, Long> recentPlayerHits = new HashMap<>();
    private final Map<UUID, Integer> waterWalkTicks = new HashMap<>();
    private final Map<UUID, Integer> spiderTicks = new HashMap<>();

    BehavioralChecks(ServerAntiCheatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.CREATIVE
                && exceedsRate(player, "fast-break", "checks.fast-break", 15, 2)) {
            event.setCancelled(true);
            plugin.recordBehaviorFlag(player, "fast-break", "mining rate exceeded configured limit");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.CREATIVE
                && exceedsRate(player, "fast-place", "checks.fast-place", 24, 2)) {
            event.setCancelled(true);
            plugin.recordBehaviorFlag(player, "fast-place", "placement rate exceeded configured limit");
            return;
        }
        if (!player.hasPermission("serveranticheat.bypass.movement")
                && !player.isOnGround()
                && event.getBlockPlaced().getY() <= player.getLocation().getBlockY() - 1) {
            recordRate(player, "scaffold", "checks.scaffold", 4, 3,
                    "placing blocks beneath the player while airborne");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player
                && player.getGameMode() != GameMode.CREATIVE
                && !player.hasPermission("serveranticheat.bypass.movement")) {
            recordRate(player, "inventory-automation", "checks.inventory-automation", 60, 2,
                    "unusually rapid inventory clicks");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player player && event.getEntity() instanceof EnderCrystal) {
            recordRate(player, "crystal-aura", "checks.crystal-aura", 12, 2,
                    "rapid end-crystal hits");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onReach(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)
                || !(event.getEntity() instanceof Player target)
                || attacker.hasPermission("serveranticheat.bypass.combat")
                || attacker.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        double distance = distanceToTargetBox(attacker, target);
        double reachLimit = plugin.getConfig().getDouble("checks.reach.max-distance", 3.4);
        if (distance > reachLimit) {
            event.setCancelled(true);
            plugin.recordBehaviorFlag(attacker, "reach",
                    String.format("%.2f blocks to target hitbox (limit %.2f)", distance, reachLimit));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Player attacker = attackingPlayer(event.getDamager());
        if (attacker == null || event.getFinalDamage() <= 0) {
            return;
        }

        if (event.getEntity() instanceof Player victim && attacker != victim) {
            recentPlayerHits.put(victim.getUniqueId(), System.nanoTime());
        }

        if (event.getDamager() == attacker
                && attacker.getInventory().getItemInMainHand().getType() == Material.MACE
                && attacker.getFallDistance() < plugin.getConfig().getDouble(
                        "checks.mace.minimum-smash-fall-distance", 1.5)
                && event.getDamage() >= plugin.getConfig().getDouble(
                        "checks.mace.suspicious-base-damage", 18.0)) {
            plugin.recordBehaviorFlag(attacker, "mace-damage",
                    String.format("%.1f base damage at %.2f blocks of fall",
                            event.getDamage(), attacker.getFallDistance()));
        }

        if (event.getDamager() instanceof Projectile projectile
                && projectile.getShooter() instanceof Player shooter) {
            BowShot shot = bowShots.remove(projectile.getUniqueId());
            if (shot != null && shot.shooterId.equals(shooter.getUniqueId())
                    && shot.force <= plugin.getConfig().getDouble(
                            "checks.bow-damage.maximum-force", 0.3)
                    && event.getDamage() >= plugin.getConfig().getDouble(
                            "checks.bow-damage.suspicious-base-damage", 12.0)) {
                plugin.recordBehaviorFlag(shooter, "bow-damage",
                        String.format("%.1f base damage from a %.2f-force shot",
                                event.getDamage(), shot.force));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBowShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player shooter)
                || !(event.getProjectile() instanceof AbstractArrow arrow)) {
            return;
        }
        long now = System.nanoTime();
        long maxAge = secondsToNanos(10);
        bowShots.values().removeIf(shot -> now - shot.timestamp > maxAge);
        bowShots.put(arrow.getUniqueId(),
                new BowShot(shooter.getUniqueId(), event.getForce(), now));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerVelocity(PlayerVelocityEvent event) {
        Player victim = event.getPlayer();
        Long lastPlayerHit = recentPlayerHits.remove(victim.getUniqueId());
        long now = System.nanoTime();
        if (lastPlayerHit == null || now - lastPlayerHit > secondsToNanos(1)) {
            return;
        }

        org.bukkit.util.Vector velocity = event.getVelocity().clone();
        double horizontalSpeed = Math.hypot(velocity.getX(), velocity.getZ());
        if (horizontalSpeed < plugin.getConfig().getDouble(
                "checks.velocity.minimum-horizontal-speed", 0.18)) {
            return;
        }

        Location start = victim.getLocation().clone();
        UUID victimId = victim.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player onlineVictim = Bukkit.getPlayer(victimId);
            if (onlineVictim == null || !onlineVictim.isOnline()
                    || onlineVictim.getWorld() != start.getWorld()
                    || isMovementExempt(onlineVictim)) {
                return;
            }

            Location end = onlineVictim.getLocation();
            double dx = end.getX() - start.getX();
            double dz = end.getZ() - start.getZ();
            double displacementAlongVelocity =
                    (dx * velocity.getX() + dz * velocity.getZ()) / horizontalSpeed;
            double minimumDisplacement = horizontalSpeed * plugin.getConfig().getDouble(
                    "checks.velocity.minimum-response-ratio", 0.35);
            if (displacementAlongVelocity < minimumDisplacement) {
                plugin.recordBehaviorFlag(onlineVictim, "velocity",
                        String.format("moved %.2f blocks along a %.2f horizontal velocity",
                                displacementAlongVelocity, horizontalSpeed));
            }
        }, Math.max(1, plugin.getConfig().getLong("checks.velocity.sample-delay-ticks", 4)));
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

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (event instanceof PlayerTeleportEvent) {
            movementSamples.remove(player.getUniqueId());
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || !from.getWorld().equals(to.getWorld())) {
            movementSamples.remove(player.getUniqueId());
            waterWalkTicks.remove(player.getUniqueId());
            spiderTicks.remove(player.getUniqueId());
            return;
        }

        if (isWaterWalkCandidate(player, from, to)) {
            int ticks = waterWalkTicks.merge(player.getUniqueId(), 1, Integer::sum);
            if (ticks >= Math.max(1,
                    plugin.getConfig().getInt("checks.jesus.minimum-surface-moves", 8))) {
                event.setTo(from);
                plugin.recordBehaviorFlag(player, "jesus", ticks + " consecutive moves over water");
                waterWalkTicks.put(player.getUniqueId(), 0);
                return;
            }
        } else {
            waterWalkTicks.remove(player.getUniqueId());
        }

        if (isMovementExempt(player)) {
            movementSamples.remove(player.getUniqueId());
            return;
        }

        if (!player.hasPermission("serveranticheat.bypass.movement")
                && intersectsSolidBlock(player, to)) {
            event.setTo(from);
            plugin.recordBehaviorFlag(player, "noclip", "attempted movement intersected a solid block");
            movementSamples.remove(player.getUniqueId());
            return;
        }

        if (isSpiderCandidate(player, to)) {
            int ticks = spiderTicks.merge(player.getUniqueId(), 1, Integer::sum);
            if (ticks >= Math.max(1,
                    plugin.getConfig().getInt("checks.spider.minimum-wall-climb-moves", 8))) {
                event.setTo(from);
                plugin.recordBehaviorFlag(player, "spider", ticks + " upward moves against a solid wall");
                spiderTicks.put(player.getUniqueId(), 0);
                return;
            }
        } else {
            spiderTicks.remove(player.getUniqueId());
        }

        double dx = to.getX() - from.getX();
        double dz = to.getZ() - from.getZ();
        double distance = Math.sqrt(dx * dx + dz * dz);

        long now = System.nanoTime();
        MovementSamples samples = movementSamples.computeIfAbsent(
                player.getUniqueId(), ignored -> new MovementSamples());
        samples.events.addLast(now);
        prune(samples, now);

        int timerLimit = plugin.getConfig().getInt("checks.timer.max-move-events", 50);
        long timerWindow = secondsToNanos(plugin.getConfig().getDouble("checks.timer.window-seconds", 2));
        int movementEvents = countWithin(samples.events, now, timerWindow);
        if (movementEvents >= Math.max(1, timerLimit)) {
            plugin.recordBehaviorFlag(player, "timer",
                    movementEvents + " movement updates in "
                            + timerWindow / 1_000_000_000.0 + "s");
        }
        if (distance < 0.0001) {
            return;
        }
        samples.movements.addLast(new MovementSample(now, distance, !player.isOnGround(), player.isHandRaised()));

        long speedWindow = secondsToNanos(plugin.getConfig().getDouble("checks.speed.window-seconds", 1.5));
        double speed = blocksPerSecond(samples.movements, now, speedWindow, false, false);
        double speedLimit = plugin.getConfig().getDouble("checks.speed.max-blocks-per-second", 12.0);
        if (speed >= speedLimit) {
            event.setTo(from);
            plugin.recordBehaviorFlag(player, "speed",
                    String.format("%.1f blocks/second (limit %.1f)", speed, speedLimit));
            samples.movements.clear();
            return;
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

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)
                || event.getCause() != EntityDamageEvent.DamageCause.FALL
                || player.hasPermission("serveranticheat.bypass.movement")) {
            return;
        }
        double minimumFallDistance = plugin.getConfig().getDouble("checks.no-fall.minimum-fall-distance", 8.0);
        double minimumBaseDamage = plugin.getConfig().getDouble("checks.no-fall.minimum-base-damage", 2.0);
        if (player.getFallDistance() >= minimumFallDistance && event.getDamage() < minimumBaseDamage) {
            plugin.recordBehaviorFlag(player, "no-fall",
                    String.format("%.1f blocks fall with %.1f base damage",
                            player.getFallDistance(), event.getDamage()));
        }
    }

    void removePlayer(UUID playerId) {
        actionSamples.remove(playerId);
        movementSamples.remove(playerId);
        recentPlayerHits.remove(playerId);
        bowShots.values().removeIf(shot -> shot.shooterId.equals(playerId));
        waterWalkTicks.remove(playerId);
        spiderTicks.remove(playerId);
    }

    void clear() {
        actionSamples.clear();
        movementSamples.clear();
        bowShots.clear();
        recentPlayerHits.clear();
        waterWalkTicks.clear();
        spiderTicks.clear();
    }

    void pruneTransientState() {
        long cutoff = System.nanoTime() - secondsToNanos(10);
        bowShots.values().removeIf(shot -> shot.timestamp < cutoff);
        recentPlayerHits.values().removeIf(timestamp -> timestamp < cutoff);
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

    private double distanceToTargetBox(Player attacker, Player target) {
        BoundingBox box = target.getBoundingBox();
        Location eye = attacker.getEyeLocation();
        return BehaviorMetrics.distanceToBox(
                eye.getX(), eye.getY(), eye.getZ(),
                box.getMinX(), box.getMinY(), box.getMinZ(),
                box.getMaxX(), box.getMaxY(), box.getMaxZ());
    }

    private boolean intersectsSolidBlock(Player player, Location destination) {
        BoundingBox playerBox = player.getBoundingBox().clone().shift(
                destination.getX() - player.getX(),
                destination.getY() - player.getY(),
                destination.getZ() - player.getZ());
        for (int x = playerBox.getMin().getBlockX(); x <= playerBox.getMax().getBlockX(); x++) {
            for (int y = playerBox.getMin().getBlockY(); y <= playerBox.getMax().getBlockY(); y++) {
                for (int z = playerBox.getMin().getBlockZ(); z <= playerBox.getMax().getBlockZ(); z++) {
                    if (!destination.getWorld().isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    var block = destination.getWorld().getBlockAt(x, y, z);
                    if (block.getCollisionShape().overlaps(playerBox)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isWaterWalkCandidate(Player player, Location from, Location location) {
        if (player.hasPermission("serveranticheat.bypass.movement")
                || player.getAllowFlight()
                || player.isFlying()
                || player.isGliding()
                || player.isSwimming()
                || player.isInsideVehicle()
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR
                || player.hasPotionEffect(PotionEffectType.SPEED)
                || player.hasPotionEffect(PotionEffectType.LEVITATION)
                || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)
                || player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            return false;
        }
        var feet = location.clone().add(0, -0.05, 0).getBlock();
        var below = location.clone().add(0, -0.2, 0).getBlock();
        double horizontalMotion = Math.hypot(location.getX() - from.getX(), location.getZ() - from.getZ());
        return feet.isPassable()
                && (below.getType() == Material.WATER || below.getType() == Material.BUBBLE_COLUMN)
                && horizontalMotion > 0.03
                && Math.abs(location.getY() - from.getY()) < 0.08;
    }

    private boolean isSpiderCandidate(Player player, Location destination) {
        if (player.hasPermission("serveranticheat.bypass.movement")
                || player.isOnGround()
                || player.isClimbing()
                || player.isSwimming()
                || player.isInsideVehicle()
                || player.isFlying()
                || player.getAllowFlight()
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR
                || player.hasPotionEffect(PotionEffectType.LEVITATION)
                || player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            return false;
        }
        Location from = player.getLocation();
        if (destination.getY() - from.getY() < 0.08) {
            return false;
        }
        BoundingBox box = player.getBoundingBox().clone().shift(
                destination.getX() - player.getX(),
                destination.getY() - player.getY(),
                destination.getZ() - player.getZ());
        int minX = box.getMin().getBlockX() - 1;
        int maxX = box.getMax().getBlockX() + 1;
        int minY = box.getMin().getBlockY();
        int maxY = box.getMax().getBlockY();
        int minZ = box.getMin().getBlockZ() - 1;
        int maxZ = box.getMax().getBlockZ() + 1;
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (!destination.getWorld().isChunkLoaded(x >> 4, z >> 4)) {
                        continue;
                    }
                    var block = destination.getWorld().getBlockAt(x, y, z);
                    if (!block.getCollisionShape().getBoundingBoxes().isEmpty()
                            && (x < box.getMin().getBlockX() || x > box.getMax().getBlockX()
                            || z < box.getMin().getBlockZ() || z > box.getMax().getBlockZ())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean exceedsRate(Player player, String check, String configPath,
            int defaultLimit, double defaultWindowSeconds) {
        long now = System.nanoTime();
        long windowNanos = secondsToNanos(plugin.getConfig().getDouble(
                configPath + ".window-seconds", defaultWindowSeconds));
        int limit = Math.max(1, plugin.getConfig().getInt(configPath + ".max-events", defaultLimit));
        ArrayDeque<Long> samples = actionSamples
                .computeIfAbsent(player.getUniqueId(), ignored -> new HashMap<>())
                .computeIfAbsent(check, ignored -> new ArrayDeque<>());
        while (!samples.isEmpty() && now - samples.peekFirst() > windowNanos) {
            samples.removeFirst();
        }
        if (samples.size() >= limit) {
            return true;
        }
        samples.addLast(now);
        return false;
    }

    private Player attackingPlayer(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            return player;
        }
        return null;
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

    private record BowShot(UUID shooterId, float force, long timestamp) {
    }

    private record MovementSample(long timestamp, double distance, boolean airborne, boolean usingItem) {
    }
}
