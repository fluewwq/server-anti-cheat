package dev.serveranticheat;

public final class BehaviorMetricsSelfTest {
    private BehaviorMetricsSelfTest() {
    }

    public static void main(String[] args) {
        regularIntervalsHaveLowVariation();
        jitteredIntervalsHaveHigherVariation();
        invalidAndShortSequencesAreNotClassifiedAsRegular();
        distanceUsesTheNearestPointOnTheBox();
    }

    private static void regularIntervalsHaveLowVariation() {
        long[] timestamps = {0, 100, 200, 300, 400};
        check(BehaviorMetrics.intervalCoefficientOfVariation(timestamps) == 0,
                "regular intervals should have zero variation");
    }

    private static void jitteredIntervalsHaveHigherVariation() {
        long[] timestamps = {0, 80, 220, 290, 430};
        check(BehaviorMetrics.intervalCoefficientOfVariation(timestamps) > 0.2,
                "jittered intervals should have measurable variation");
    }

    private static void invalidAndShortSequencesAreNotClassifiedAsRegular() {
        check(Double.isInfinite(BehaviorMetrics.intervalCoefficientOfVariation(new long[]{1, 2})),
                "short sequences must be inconclusive");
        check(Double.isInfinite(BehaviorMetrics.intervalCoefficientOfVariation(new long[]{0, 100, 100})),
                "duplicate timestamps must be inconclusive");
    }

    private static void distanceUsesTheNearestPointOnTheBox() {
        double distance = BehaviorMetrics.distanceToBox(
                4, 0.5, 0.5, 0, 0, 0, 1, 1, 1);
        check(Math.abs(distance - 3) < 0.000001, "box distance should use its nearest face");
        check(BehaviorMetrics.distanceToBox(0.5, 0.5, 0.5, 0, 0, 0, 1, 1, 1) == 0,
                "points inside the box have zero distance");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
