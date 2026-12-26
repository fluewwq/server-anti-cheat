package dev.serveranticheat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

final class OreMiningMetrics {
    private static final int MAX_SAMPLES = 4096;
    private final ArrayDeque<MiningSample> samples = new ArrayDeque<>();
    private int stoneBlocks;
    private int valuableOreBlocks;
    private int valuableOreVeins;

    Snapshot record(long timestampNanos, UUID worldId, int x, int y, int z, boolean stone, boolean valuableOre,
            long windowNanos) {
        boolean expiredOre = prune(timestampNanos, windowNanos);
        while (samples.size() >= MAX_SAMPLES) {
            MiningSample expired = samples.removeFirst();
            if (expired.stone) {
                stoneBlocks--;
            }
            if (expired.valuableOre) {
                valuableOreBlocks--;
                expiredOre = true;
            }
        }
        samples.addLast(new MiningSample(timestampNanos, worldId, x, y, z, stone, valuableOre));
        if (stone) {
            stoneBlocks++;
        }
        if (valuableOre) {
            valuableOreBlocks++;
            recalculateVeins();
        } else if (expiredOre) {
            recalculateVeins();
        }
        return new Snapshot(stoneBlocks, valuableOreBlocks, valuableOreVeins);
    }

    void clear() {
        samples.clear();
        stoneBlocks = 0;
        valuableOreBlocks = 0;
        valuableOreVeins = 0;
    }

    private boolean prune(long now, long windowNanos) {
        boolean expiredOre = false;
        while (!samples.isEmpty() && now - samples.peekFirst().timestampNanos > windowNanos) {
            MiningSample expired = samples.removeFirst();
            if (expired.stone) {
                stoneBlocks--;
            }
            if (expired.valuableOre) {
                valuableOreBlocks--;
                expiredOre = true;
            }
        }
        return expiredOre;
    }

    private void recalculateVeins() {
        List<VeinPoint> veinPoints = new ArrayList<>();
        for (MiningSample sample : samples) {
            if (sample.valuableOre && veinPoints.stream().noneMatch(point -> point.isNear(sample))) {
                veinPoints.add(new VeinPoint(sample.worldId, sample.x, sample.y, sample.z));
            }
        }
        valuableOreVeins = veinPoints.size();
    }

    record Snapshot(int stoneBlocks, int valuableOreBlocks, int valuableOreVeins) {
    }

    private record MiningSample(
            long timestampNanos, UUID worldId, int x, int y, int z, boolean stone, boolean valuableOre) {
    }

    private record VeinPoint(UUID worldId, int x, int y, int z) {
        private boolean isNear(MiningSample sample) {
            return worldId.equals(sample.worldId)
                    && Math.abs(x - sample.x) <= 2
                    && Math.abs(y - sample.y) <= 2
                    && Math.abs(z - sample.z) <= 2;
        }
    }
}
