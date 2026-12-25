package dev.serveranticheat;

final class BehaviorMetrics {
    private BehaviorMetrics() {
    }

    static double intervalCoefficientOfVariation(long[] timestamps) {
        if (timestamps.length < 3) {
            return Double.POSITIVE_INFINITY;
        }

        double mean = 0;
        for (int i = 1; i < timestamps.length; i++) {
            long interval = timestamps[i] - timestamps[i - 1];
            if (interval <= 0) {
                return Double.POSITIVE_INFINITY;
            }
            mean += interval;
        }
        mean /= timestamps.length - 1;

        double squaredDifferences = 0;
        for (int i = 1; i < timestamps.length; i++) {
            double difference = timestamps[i] - timestamps[i - 1] - mean;
            squaredDifferences += difference * difference;
        }
        double standardDeviation = Math.sqrt(squaredDifferences / (timestamps.length - 1));
        return standardDeviation / mean;
    }

    static double distanceToBox(
            double x, double y, double z,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ) {
        double nearestX = Math.max(minX, Math.min(x, maxX));
        double nearestY = Math.max(minY, Math.min(y, maxY));
        double nearestZ = Math.max(minZ, Math.min(z, maxZ));
        double dx = x - nearestX;
        double dy = y - nearestY;
        double dz = z - nearestZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
