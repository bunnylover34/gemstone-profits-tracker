package dev.gemtracker.data;

import dev.gemtracker.config.GemTrackerConfig;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** SkyHanni-style coin formatting: "36.5M" (short) or "36,512,345.2" (full). */
public final class NumberFormatter {
    private NumberFormatter() {
    }

    public static String coins(double value, GemTrackerConfig cfg) {
        if (Double.isNaN(value)) return "…";
        return cfg.shortNumbers ? shortFormat(value, cfg.decimals) : fullFormat(value, cfg.decimals);
    }

    public static String signedCoins(double value, GemTrackerConfig cfg) {
        if (Double.isNaN(value)) return "…";
        return (value >= 0 ? "+" : "-") + coins(Math.abs(value), cfg);
    }

    public static String percent(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return "—";
        return (value >= 0 ? "+" : "") + pattern(2).format(value) + "%";
    }

    public static String shortFormat(double value, int decimals) {
        double abs = Math.abs(value);
        String sign = value < 0 ? "-" : "";
        if (abs >= 1_000_000_000) return sign + pattern(decimals).format(abs / 1_000_000_000) + "B";
        if (abs >= 1_000_000) return sign + pattern(decimals).format(abs / 1_000_000) + "M";
        if (abs >= 1_000) return sign + pattern(decimals).format(abs / 1_000) + "k";
        return sign + pattern(decimals).format(abs);
    }

    public static String fullFormat(double value, int decimals) {
        return pattern(decimals).format(value);
    }

    private static DecimalFormat pattern(int decimals) {
        StringBuilder p = new StringBuilder("#,##0");
        if (decimals > 0) p.append('.').append("#".repeat(decimals));
        return new DecimalFormat(p.toString(), DecimalFormatSymbols.getInstance(Locale.US));
    }
}
