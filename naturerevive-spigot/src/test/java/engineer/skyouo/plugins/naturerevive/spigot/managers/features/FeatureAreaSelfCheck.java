package engineer.skyouo.plugins.naturerevive.spigot.managers.features;

public final class FeatureAreaSelfCheck {
    public static void main(String[] args) {
        int[] border = {-100, -50, 99, 49};

        FeatureArea whole = FeatureArea.of(border, 0);
        assert whole.equals(new FeatureArea(-100, -50, 99, 49)) : whole;
        assert whole.chunks() == 200L * 100L : whole.chunks();

        FeatureArea small = FeatureArea.of(border, 33);
        assert small.equals(new FeatureArea(-4, -4, 2, 2)) : small;
        assert small.contains(-4, 2) && !small.contains(3, 0) && !small.contains(0, -5);

        FeatureArea clamped = FeatureArea.of(border, 16 * 1000);
        assert clamped.equals(whole) : clamped;

        FeatureArea offset = FeatureArea.of(new int[]{10, 10, 20, 20}, 16);
        assert offset.equals(new FeatureArea(14, 14, 16, 16)) : offset;

        FeatureArea huge = FeatureArea.of(new int[]{-1_875_000, -1_875_000, 1_874_999, 1_874_999}, 0);
        assert huge.chunks() == 3_750_000L * 3_750_000L : huge.chunks();

        assert new FeatureArea(5, 5, 4, 4).chunks() == 0;

        System.out.println("FeatureArea self-check passed.");
    }
}
