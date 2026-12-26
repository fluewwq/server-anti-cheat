package dev.serveranticheat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

public final class ServerAntiCheatPlugin extends JavaPlugin implements Listener {
    private final Map<UUID, CombatState> combatStates = new HashMap<>();
    private final Map<UUID, FlyState> flyStates = new HashMap<>();
    private final Map<UUID, Map<String, BehaviorViolation>> behaviorViolations = new HashMap<>();
    private final Set<UUID> mutedAlerts = new HashSet<>();
    private BehavioralChecks behavioralChecks;
    private AegisVeilMiningCheck veilMiningCheck;
    private String xrayInstallStatus = "Not yet configured.";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (getConfig().getBoolean("xray.auto-configure-paper", true)) {
            installPaperAntiXray();
        } else {
            xrayInstallStatus = "Automatic Paper configuration is disabled.";
        }
        getServer().getPluginManager().registerEvents(this, this);
        behavioralChecks = new BehavioralChecks(this);
        getServer().getPluginManager().registerEvents(behavioralChecks, this);
        veilMiningCheck = new AegisVeilMiningCheck(this);
        getServer().getPluginManager().registerEvents(veilMiningCheck, this);
        Objects.requireNonNull(getCommand("sac"), "sac command missing from plugin.yml").setExecutor(this);
        for (Player player : Bukkit.getOnlinePlayers()) {
            initializeFlyState(player);
        }
        getServer().getScheduler().runTaskTimer(this, this::sampleFlight, 1L, 1L);
        getServer().getScheduler().runTaskTimer(this, behavioralChecks::pruneTransientState, 200L, 200L);
        getLogger().info("Aegis suite enabled: Vanguard (combat), Warden (movement), "
                + "Veil (Paper Anti-Xray), and Bastion (behavior alerts).");
    }

    private void installPaperAntiXray() {
        Path worldDefaults = getDataFolder().toPath().getParent().getParent()
                .resolve("config")
                .resolve("paper-world-defaults.yml");
        try {
            PaperAntiXrayInstaller.InstallResult result = PaperAntiXrayInstaller.install(
                    worldDefaults, getConfig().getInt("xray.max-block-height", 320));
            xrayInstallStatus = result.message();
            if (!result.available()) {
                getLogger().warning(result.message());
                return;
            }
            if (result.changed()) {
                getLogger().warning(result.message()
                        + " Backup: " + result.backup()
                        + ". Restart Paper to activate it for all worlds.");
            } else {
                getLogger().info(result.message());
            }
        } catch (IOException exception) {
            xrayInstallStatus = "Paper configuration update failed: " + exception.getMessage();
            getLogger().severe(xrayInstallStatus);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)
                || !(event.getEntity() instanceof LivingEntity target)
                || !(target instanceof Player)) {
            return;
        }

        long now = System.currentTimeMillis();
        Vector toTarget = target.getLocation()
                .add(0, target.getHeight() / 2.0, 0)
                .toVector()
                .subtract(attacker.getEyeLocation().toVector());
        if (toTarget.lengthSquared() == 0) {
            return;
        }

        double aimAngle = Math.toDegrees(attacker.getEyeLocation().getDirection().angle(toTarget));
        CombatState state = combatStates.computeIfAbsent(attacker.getUniqueId(), ignored -> new CombatState());
        state.samples.addLast(new AttackSample(now, aimAngle, target.getUniqueId()));

        long windowMillis = Math.max(1, getConfig().getLong("combat.window-seconds", 3)) * 1000;
        while (!state.samples.isEmpty() && now - state.samples.peekFirst().timestamp() > windowMillis) {
            state.samples.removeFirst();
        }

        evaluate(attacker, state, now);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        combatStates.remove(event.getPlayer().getUniqueId());
        flyStates.remove(event.getPlayer().getUniqueId());
        behaviorViolations.remove(event.getPlayer().getUniqueId());
        behavioralChecks.removePlayer(event.getPlayer().getUniqueId());
        veilMiningCheck.removePlayer(event.getPlayer().getUniqueId());
        mutedAlerts.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        initializeFlyState(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        FlyState state = flyStates.computeIfAbsent(event.getPlayer().getUniqueId(), ignored -> new FlyState());
        Location destination = event.getTo();
        if (destination != null) {
            state.previousLocation = destination.clone();
        }
        state.lastGroundedLocation = null;
        state.hoverTicks = 0;
        state.upwardTicks = 0;
    }

    private void initializeFlyState(Player player) {
        FlyState state = new FlyState();
        Location location = player.getLocation();
        state.previousLocation = location.clone();
        if (player.isOnGround()) {
            state.lastGroundedLocation = location.clone();
        }
        flyStates.put(player.getUniqueId(), state);
    }

    private void sampleFlight() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isFlyExempt(player)) {
                FlyState state = flyStates.computeIfAbsent(player.getUniqueId(), ignored -> new FlyState());
                Location location = player.getLocation();
                state.previousLocation = location.clone();
                if (player.isOnGround()) {
                    state.lastGroundedLocation = location.clone();
                }
                state.hoverTicks = 0;
                state.upwardTicks = 0;
                continue;
            }

            FlyState state = flyStates.computeIfAbsent(player.getUniqueId(), ignored -> new FlyState());
            Location location = player.getLocation();
            if (player.isOnGround()) {
                state.lastGroundedLocation = location.clone();
                state.previousLocation = location.clone();
                state.hoverTicks = 0;
                state.upwardTicks = 0;
                continue;
            }

            if (state.previousLocation == null) {
                state.previousLocation = location.clone();
            }
            double verticalDelta = location.getY() - state.previousLocation.getY();
            if (Math.abs(verticalDelta) <= getConfig().getDouble("fly.maximum-hover-delta", 0.005)) {
                state.hoverTicks++;
            } else {
                state.hoverTicks = 0;
            }
            if (verticalDelta >= getConfig().getDouble("fly.minimum-upward-delta", 0.025)) {
                state.upwardTicks++;
            } else {
                state.upwardTicks = 0;
            }
            state.previousLocation = location.clone();

            int hoverLimit = Math.max(1, getConfig().getInt("fly.hover-ticks", 12));
            int upwardLimit = Math.max(1, getConfig().getInt("fly.upward-ticks", 15));
            if (state.hoverTicks >= hoverLimit || state.upwardTicks >= upwardLimit) {
                flagFlight(player, state);
            }
        }
    }

    private boolean isFlyExempt(Player player) {
        if (getConfig().getBoolean("fly.bypass-permission-enabled", true)
                && player.hasPermission("serveranticheat.bypass.fly")) {
            return true;
        }
        if (player.getAllowFlight()
                || player.isFlying()
                || player.isInsideVehicle()
                || player.isGliding()
                || player.isSwimming()
                || player.isClimbing()
                || player.getGameMode() == GameMode.CREATIVE
                || player.getGameMode() == GameMode.SPECTATOR
                || player.hasPotionEffect(PotionEffectType.LEVITATION)
                || player.hasPotionEffect(PotionEffectType.SLOW_FALLING)
                || player.hasPotionEffect(PotionEffectType.JUMP_BOOST)) {
            return true;
        }
        return player.getLocation().getBlock().isLiquid()
                || player.getEyeLocation().getBlock().isLiquid();
    }

    private void flagFlight(Player player, FlyState state) {
        long now = System.currentTimeMillis();
        long cooldown = Math.max(1, getConfig().getLong("fly.flag-cooldown-seconds", 5)) * 1000;
        int hoverTicks = state.hoverTicks;
        int upwardTicks = state.upwardTicks;
        state.hoverTicks = 0;
        state.upwardTicks = 0;

        if (state.lastFlagAt == 0 || now - state.lastFlagAt >= cooldown) {
            state.lastFlagAt = now;
            state.violationLevel++;
            String reason = hoverTicks >= Math.max(1, getConfig().getInt("fly.hover-ticks", 12))
                    ? "hovered for " + hoverTicks + " ticks"
                    : "ascended for " + upwardTicks + " ticks";
            String details = player.getName() + " fly heuristic (" + reason + ")";
            getLogger().warning(details + " [VL " + state.violationLevel + "]");
            notifyStaff("§c[AntiCheat] §f" + details + " §7(VL " + state.violationLevel + ")");

            int kickLevel = getConfig().getInt("fly.kick-violation-level", 2);
            if (kickLevel > 0 && state.violationLevel >= kickLevel) {
                player.kickPlayer("Unusual flight behavior detected.");
                flyStates.remove(player.getUniqueId());
                return;
            }
        }

        if (state.lastGroundedLocation != null && state.lastGroundedLocation.getWorld().equals(player.getWorld())) {
            player.teleport(state.lastGroundedLocation);
            state.previousLocation = state.lastGroundedLocation.clone();
        }
    }

    private void evaluate(Player player, CombatState state, long now) {
        int minimumAttacks = Math.max(2, getConfig().getInt("combat.minimum-attacks", 12));
        if (state.samples.size() < minimumAttacks) {
            return;
        }

        long elapsedMillis = now - state.samples.peekFirst().timestamp();
        if (elapsedMillis <= 0) {
            return;
        }
        double cps = (state.samples.size() - 1) * 1000.0 / elapsedMillis;
        if (cps < getConfig().getDouble("combat.minimum-cps", 8.0)) {
            return;
        }

        int autoclickerMinimumAttacks = Math.max(4,
                getConfig().getInt("checks.autoclicker.minimum-attacks", 16));
        if (state.samples.size() >= autoclickerMinimumAttacks) {
            long[] timestamps = state.samples.stream().mapToLong(AttackSample::timestamp).toArray();
            double intervalVariation = BehaviorMetrics.intervalCoefficientOfVariation(timestamps);
            if (intervalVariation <= getConfig().getDouble(
                    "checks.autoclicker.maximum-interval-variation", 0.02)) {
                recordBehaviorFlag(player, "autoclicker",
                        String.format("%.3f interval variation across %d hits",
                                intervalVariation, timestamps.length));
            }
        }

        long minimumTargets = Math.max(2, getConfig().getLong(
                "checks.multi-target-aura.minimum-targets", 3));
        long distinctTargets = state.samples.stream()
                .map(AttackSample::targetId)
                .distinct()
                .count();
        if (distinctTargets >= minimumTargets) {
            recordBehaviorFlag(player, "multi-target-aura",
                    distinctTargets + " distinct player targets in the combat window");
        }

        double maximumAngle = getConfig().getDouble("combat.maximum-aim-angle-degrees", 2.0);
        int accurateHits = 0;
        double angleTotal = 0;
        for (AttackSample sample : state.samples) {
            angleTotal += sample.aimAngle();
            if (sample.aimAngle() <= maximumAngle) {
                accurateHits++;
            }
        }
        double accurateRatio = (double) accurateHits / state.samples.size();
        if (accurateRatio < getConfig().getDouble("combat.minimum-accurate-ratio", 0.95)) {
            return;
        }
        double meanAngle = angleTotal / state.samples.size();
        if (meanAngle > maximumAngle) {
            return;
        }

        long cooldown = Math.max(1, getConfig().getLong("combat.flag-cooldown-seconds", 5)) * 1000;
        if (now - state.lastFlagAt < cooldown) {
            return;
        }

        state.lastFlagAt = now;
        state.violationLevel++;
        String details = String.format(
                "%s combat heuristic (%.1f CPS, %.2f° mean aim, %d/%d accurate)",
                player.getName(), cps, meanAngle, accurateHits, state.samples.size());
        getLogger().warning(details + " [VL " + state.violationLevel + "]");
        notifyStaff("§c[AntiCheat] §f" + details + " §7(VL " + state.violationLevel + ")");

        int kickLevel = getConfig().getInt("combat.kick-violation-level", 3);
        if (kickLevel > 0 && state.violationLevel >= kickLevel) {
            player.kickPlayer("Unusual combat behavior detected.");
            combatStates.remove(player.getUniqueId());
        }
    }

    private void notifyStaff(String message) {
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("serveranticheat.alerts")
                    && !mutedAlerts.contains(staff.getUniqueId())) {
                staff.sendMessage(message);
            }
        }
    }

    void recordBehaviorFlag(Player player, String check, String evidence) {
        recordBehaviorSignal(player, check, evidence, true);
    }

    void recordBehaviorAlert(Player player, String check, String evidence) {
        recordBehaviorSignal(player, check, evidence, false);
    }

    private void recordBehaviorSignal(Player player, String check, String evidence, boolean kickAllowed) {
        long now = System.currentTimeMillis();
        Map<String, BehaviorViolation> checks = behaviorViolations.computeIfAbsent(
                player.getUniqueId(), ignored -> new HashMap<>());
        BehaviorViolation violation = checks.computeIfAbsent(check, ignored -> new BehaviorViolation());
        long cooldown = Math.max(1, getConfig().getLong("checks.flag-cooldown-seconds", 8)) * 1000;
        if (violation.lastFlagAt != 0 && now - violation.lastFlagAt < cooldown) {
            return;
        }

        violation.lastFlagAt = now;
        violation.violationLevel++;
        String details = player.getName() + " " + check + " heuristic (" + evidence + ")";
        getLogger().warning(details + " [VL " + violation.violationLevel + "]");
        notifyStaff("§c[AntiCheat] §f" + details + " §7(VL " + violation.violationLevel + ")");

        int kickLevel = kickAllowed ? getConfig().getInt("checks.kick-violation-level", 0) : 0;
        if (kickLevel > 0 && violation.violationLevel >= kickLevel) {
            player.kickPlayer("Repeated suspicious behavior detected: " + check + ".");
            behaviorViolations.remove(player.getUniqueId());
        }
    }

    private void reloadSettings() {
        reloadConfig();
        if (getConfig().getBoolean("xray.auto-configure-paper", true)) {
            installPaperAntiXray();
        }
        combatStates.clear();
        behaviorViolations.clear();
        behavioralChecks.clear();
        veilMiningCheck.clear();
        flyStates.clear();
        for (Player player : Bukkit.getOnlinePlayers()) {
            initializeFlyState(player);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("modules")) {
            sender.sendMessage("§6Aegis modules: §fVanguard §7(combat), §fWarden §7(movement), "
                    + "§fVeil §7(Paper Anti-Xray and custom ore-mining alerts), "
                    + "§fBastion §7(behavior alerts)");
            return true;
        }

        if ((args.length == 1 || args.length == 2)
                && args[0].equalsIgnoreCase("xray")
                && (args.length == 1 || args[1].equalsIgnoreCase("install"))) {
            if (!sender.hasPermission("serveranticheat.admin")) {
                sender.sendMessage("§cYou do not have permission to configure Paper Anti-Xray.");
                return true;
            }
            installPaperAntiXray();
            sender.sendMessage("§eAegis Veil: " + xrayInstallStatus);
            if (xrayInstallStatus.contains("updated")) {
                sender.sendMessage("§eRestart Paper to activate the updated world defaults.");
            }
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("alerts")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Only players can toggle personal alerts.");
                return true;
            }
            if (!player.hasPermission("serveranticheat.alerts")) {
                player.sendMessage("§cYou do not have permission to receive anti-cheat alerts.");
                return true;
            }
            UUID id = player.getUniqueId();
            if (mutedAlerts.remove(id)) {
                player.sendMessage("§aAnti-cheat alerts enabled.");
            } else {
                mutedAlerts.add(id);
                player.sendMessage("§eAnti-cheat alerts muted.");
            }
            return true;
        }

        if (args.length == 2 && args[0].equalsIgnoreCase("check")) {
            if (!sender.hasPermission("serveranticheat.admin")) {
                sender.sendMessage("§cYou do not have permission to use this command.");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("§cThat player is not online.");
                return true;
            }
            CombatState state = combatStates.get(target.getUniqueId());
            FlyState flyState = flyStates.get(target.getUniqueId());
            int combatViolationLevel = state == null ? 0 : state.violationLevel;
            int flyViolationLevel = flyState == null ? 0 : flyState.violationLevel;
            StringJoiner behaviorSummary = new StringJoiner(", ");
            behaviorViolations.getOrDefault(target.getUniqueId(), Map.of()).entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> behaviorSummary.add(
                            entry.getKey() + "=" + entry.getValue().violationLevel));
            String otherChecks = behaviorSummary.length() == 0 ? "none" : behaviorSummary.toString();
            sender.sendMessage("§e" + target.getName() + " VL — combat: §f" + combatViolationLevel
                    + "§e, fly: §f" + flyViolationLevel + "§e, checks: §f" + otherChecks);
            return true;
        }

        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("serveranticheat.admin")) {
                sender.sendMessage("§cYou do not have permission to use this command.");
                return true;
            }
            reloadSettings();
            sender.sendMessage("§aServerAntiCheat configuration reloaded.");
            return true;
        }

        sender.sendMessage("§eUsage: /sac modules | /sac xray [install] | /sac alerts "
                + "| /sac check <player> | /sac reload");
        return true;
    }

    private static final class CombatState {
        private final ArrayDeque<AttackSample> samples = new ArrayDeque<>();
        private int violationLevel;
        private long lastFlagAt;
    }

    private static final class FlyState {
        private Location previousLocation;
        private Location lastGroundedLocation;
        private int hoverTicks;
        private int upwardTicks;
        private int violationLevel;
        private long lastFlagAt;
    }

    private static final class BehaviorViolation {
        private int violationLevel;
        private long lastFlagAt;
    }

    private record AttackSample(long timestamp, double aimAngle, UUID targetId) {
    }
}
