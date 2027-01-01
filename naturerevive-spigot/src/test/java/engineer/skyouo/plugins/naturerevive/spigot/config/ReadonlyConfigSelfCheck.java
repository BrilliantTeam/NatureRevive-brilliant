package engineer.skyouo.plugins.naturerevive.spigot.config;

import java.time.LocalTime;

public final class ReadonlyConfigSelfCheck {
    private static final long HOUR = 3_600_000L;

    public static void main(String[] args) {
        assert ReadonlyConfig.parseDuration("7d") == 168 * HOUR;
        assert ReadonlyConfig.parseDuration("0d") == 0;
        assert ReadonlyConfig.parseDuration("1d3h") == 27 * HOUR;
        assert ReadonlyConfig.parseDuration("1d 3h") == 27 * HOUR;
        assert ReadonlyConfig.parseDuration("1h30m") == HOUR * 3 / 2;
        assert ReadonlyConfig.parseDuration("30s") == 30_000;

        assert within("23:00-05:00", "23:00") && within("23:00-05:00", "00:00") && within("23:00-05:00", "05:00:59");
        assert !within("23:00-05:00", "05:01") && !within("23:00-05:00", "22:59:59");
        assert within("01:00-05:00", "03:00") && !within("01:00-05:00", "23:00") && !within("01:00-05:00", "00:59");
        assert within("00:00:00-23:59:59", "12:00") && within("-1", "12:00");

        System.out.println("ReadonlyConfig self-check passed.");
    }

    private static boolean within(String window, String time) {
        return ReadonlyConfig.isWithinWindow(window, LocalTime.parse(time));
    }
}
