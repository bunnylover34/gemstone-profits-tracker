package dev.gemtracker.suggest;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Rule-based price outlook: will the price stay stable, rise, drop, or drop heavily? It weighs how far the
 * price sits from its averages, short-term momentum, sell-side volume (supply), and mayor/event effects.
 * This is a heuristic read of the data, not a guarantee.
 */
public record Outlook(Direction direction, int score, List<Signal> signals) {
    public enum Direction {
        RISE("RISE"), STABLE("STABLE"), DROP("DROP"), HEAVY_DROP("HEAVY DROP");

        public final String label;

        Direction(String label) {
            this.label = label;
        }

        public static Direction parse(String s) {
            String u = s == null ? "" : s.toUpperCase(java.util.Locale.ROOT).replace('_', ' ').trim();
            if (u.startsWith("HEAVY") || u.startsWith("CRASH")) return HEAVY_DROP;
            if (u.startsWith("DROP") || u.startsWith("FALL")) return DROP;
            if (u.startsWith("RISE") || u.startsWith("RISING") || u.startsWith("UP")) return RISE;
            if (u.startsWith("STABLE") || u.startsWith("FLAT")) return STABLE;
            return null;
        }
    }

    /** One reason; {@code rise} true pushes the price up, false pushes it down. */
    public record Signal(boolean rise, String text) {
    }

    public static Outlook compute(PriceHistory.Stats s, PriceHistory history, ElectionInfo election, Instant now) {
        List<Signal> signals = new ArrayList<>();
        int score = 0; // positive = rise, negative = drop

        double vs = s.vsAvg30dPercent();
        if (vs >= 25) {
            score -= 2;
            signals.add(new Signal(false, String.format("%.0f%% above its 30d average, such highs rarely hold", vs)));
        } else if (vs >= 10) {
            score -= 1;
            signals.add(new Signal(false, String.format("%.0f%% above its 30d average", vs)));
        } else if (vs <= -25) {
            score += 2;
            signals.add(new Signal(true, String.format("%.0f%% below its 30d average, likely oversold", -vs)));
        } else if (vs <= -10) {
            score += 1;
            signals.add(new Signal(true, String.format("%.0f%% below its 30d average", -vs)));
        }

        if (s.rangePosition30d() >= 0.9) {
            score -= 1;
            signals.add(new Signal(false, "at the top of its 30d range"));
        } else if (s.rangePosition30d() <= 0.1) {
            score += 1;
            signals.add(new Signal(true, "at the bottom of its 30d range"));
        }

        // Momentum: is it already sliding / climbing?
        if (s.avg24h() > 0 && s.avg7d() > 0 && s.avg30d() > 0) {
            if (s.avg24h() < s.avg7d() * 0.97 && s.avg7d() < s.avg30d() * 0.97) {
                score -= 1;
                signals.add(new Signal(false, "downtrend: 24h avg < 7d avg < 30d avg"));
            } else if (s.avg24h() > s.avg7d() * 1.03 && s.avg7d() > s.avg30d() * 1.03) {
                score += 1;
                signals.add(new Signal(true, "uptrend: 24h avg > 7d avg > 30d avg"));
            }
        }
        if (s.change24hPercent() >= 10) {
            score -= 1;
            signals.add(new Signal(false, String.format("jumped %.0f%% in 24h, spikes tend to retrace", s.change24hPercent())));
        } else if (s.change24hPercent() <= -10) {
            signals.add(new Signal(false, String.format("fell %.0f%% in 24h (still moving down)", -s.change24hPercent())));
            score -= 1;
        }

        // Supply: how much is being sold relative to the last month.
        double v7 = avgVolume(history.daily, now.minus(Duration.ofDays(7)));
        double v30 = avgVolume(history.daily, now.minus(Duration.ofDays(30)));
        if (v7 > 0 && v30 > 0) {
            double ratio = v7 / v30;
            if (ratio >= 1.5) {
                score -= 1;
                signals.add(new Signal(false, String.format("sell volume %.1fx its 30d average (more supply)", ratio)));
            } else if (ratio <= 0.65) {
                score += 1;
                signals.add(new Signal(true, String.format("sell volume only %.0f%% of its 30d average (less supply)", ratio * 100)));
            }
        }

        // Politics and events.
        if (election != null) {
            List<String> perks = election.activeMiningPerks();
            Duration untilMayor = Duration.between(now, SkyblockCalendar.nextMayorChange(now));
            if (!perks.isEmpty()) {
                if (untilMayor.toHours() <= 30) {
                    score += 1;
                    signals.add(new Signal(true, "mining perks (" + String.join(", ", perks) + ") end within "
                            + SkyblockCalendar.formatDuration(untilMayor)));
                } else {
                    score -= 1;
                    signals.add(new Signal(false, "mining perks (" + String.join(", ", perks) + ") are boosting supply"));
                }
            }
            ElectionInfo.Candidate leader = election.leader();
            if (leader != null && untilMayor.toDays() <= 2) {
                List<String> next = ElectionInfo.miningPerks(leader.perks());
                if (!next.isEmpty()) {
                    score -= 1;
                    signals.add(new Signal(false, "likely next mayor " + leader.name() + " has mining perks (" + String.join(", ", next) + ")"));
                }
            }
        }
        for (SkyblockCalendar.Event ev : SkyblockCalendar.upcomingEvents(now)) {
            if (!ev.name().toLowerCase(java.util.Locale.ROOT).contains("mining")
                    && !ev.name().toLowerCase(java.util.Locale.ROOT).contains("fiesta")) continue;
            if (ev.isActive(now)) {
                score -= 1;
                signals.add(new Signal(false, ev.name() + " is running (more mining, more supply)"));
            } else if (Duration.between(now, ev.start()).toHours() <= 24) {
                score -= 1;
                signals.add(new Signal(false, ev.name() + " starts within a day"));
            }
        }

        Direction d = score >= 2 ? Direction.RISE
                : score <= -4 ? Direction.HEAVY_DROP
                : score <= -2 ? Direction.DROP
                : Direction.STABLE;
        return new Outlook(d, score, signals);
    }

    private static double avgVolume(List<PriceHistory.Point> points, Instant from) {
        return points.stream().filter(p -> !p.time().isBefore(from) && p.sellVolume() > 0)
                .mapToDouble(PriceHistory.Point::sellVolume).average().orElse(0);
    }
}
