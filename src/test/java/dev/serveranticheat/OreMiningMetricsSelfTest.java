package dev.serveranticheat;

import java.util.UUID;

public final class OreMiningMetricsSelfTest {
    private OreMiningMetricsSelfTest() {
    }

    public static void main(String[] args) {
        countsMiningAndClustersNearbyOre();
        keepsNearbyOreInDifferentWorldsSeparate();
        expiresOldSamplesFromTheWindow();
        clearResetsAllMiningMetrics();
        boundsRetainedMiningSamples();
    }

    private static void countsMiningAndClustersNearbyOre() {
        OreMiningMetrics metrics = new OreMiningMetrics();
        UUID world = UUID.randomUUID();
        OreMiningMetrics.Snapshot first = metrics.record(1, world, 0, 20, 0, true, false, 1_000);
        check(first.stoneBlocks() == 1, "stone blocks should be counted");
        metrics.record(2, world, 5, 20, 0, false, true, 1_000);
        OreMiningMetrics.Snapshot sameVein = metrics.record(3, world, 6, 20, 1, false, true, 1_000);
        check(sameVein.valuableOreBlocks() == 2, "both ore blocks should be counted");
        check(sameVein.valuableOreVeins() == 1, "nearby ore should be one vein");
        OreMiningMetrics.Snapshot separateVein = metrics.record(4, world, 12, 20, 0, false, true, 1_000);
        check(separateVein.valuableOreVeins() == 2, "separated ore clusters should be distinct veins");
    }

    private static void keepsNearbyOreInDifferentWorldsSeparate() {
        OreMiningMetrics metrics = new OreMiningMetrics();
        metrics.record(1, UUID.randomUUID(), 1, 20, 1, false, true, 1_000);
        OreMiningMetrics.Snapshot result = metrics.record(
                2, UUID.randomUUID(), 1, 20, 1, false, true, 1_000);
        check(result.valuableOreVeins() == 2, "identical coordinates in distinct worlds are distinct veins");
    }

    private static void expiresOldSamplesFromTheWindow() {
        OreMiningMetrics metrics = new OreMiningMetrics();
        UUID world = UUID.randomUUID();
        metrics.record(1, world, 0, 20, 0, true, false, 100);
        metrics.record(2, world, 10, 20, 0, false, true, 100);
        OreMiningMetrics.Snapshot result = metrics.record(103, world, 20, 20, 0, true, false, 100);
        check(result.stoneBlocks() == 1, "expired stone blocks should leave the rolling count");
        check(result.valuableOreBlocks() == 0, "expired ore blocks should leave the rolling count");
        check(result.valuableOreVeins() == 0, "expired ore veins should leave the rolling count");
    }

    private static void clearResetsAllMiningMetrics() {
        OreMiningMetrics metrics = new OreMiningMetrics();
        metrics.record(1, UUID.randomUUID(), 0, 20, 0, true, true, 100);
        metrics.clear();
        OreMiningMetrics.Snapshot result =
                metrics.record(2, UUID.randomUUID(), 0, 20, 0, false, false, 100);
        check(result.stoneBlocks() == 0 && result.valuableOreBlocks() == 0
                        && result.valuableOreVeins() == 0,
                "clear should reset metrics");
    }

    private static void boundsRetainedMiningSamples() {
        OreMiningMetrics metrics = new OreMiningMetrics();
        UUID world = UUID.randomUUID();
        OreMiningMetrics.Snapshot result = null;
        for (int i = 0; i < 4_200; i++) {
            result = metrics.record(i, world, i, 20, 0, true, false, 1_000_000);
        }
        check(result != null && result.stoneBlocks() == 4_096,
                "per-player mining history should remain bounded");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
