package dev.gemtracker.suggest;

import java.time.Duration;
import java.time.Instant;

/**
 * SkyBlock time maths. One SkyBlock year is 124 real hours; a month is 31 days of 20 minutes.
 * Year 1, Early Spring 1 started at {@link #EPOCH_SECONDS}.
 */
public final class SkyblockCalendar {
    public static final long EPOCH_SECONDS = 1_560_275_700L;
    public static final long DAY = 1_200L;
    public static final long MONTH = 31 * DAY;
    public static final long YEAR = 12 * MONTH;

    public static final String[] MONTHS = {
            "Early Spring", "Spring", "Late Spring", "Early Summer", "Summer", "Late Summer",
            "Early Autumn", "Autumn", "Late Autumn", "Early Winter", "Winter", "Late Winter"};

    private SkyblockCalendar() {
    }

    /** A SkyBlock date: year (1-based), month index (0–11), day (1–31). */
    public record Date(int year, int month, int day) {
        @Override
        public String toString() {
            return MONTHS[month] + " " + day + ", Year " + year;
        }
    }

    /** A recurring SkyBlock event and the real time it next starts. */
    public record Event(String name, Instant start, Duration length) {
        public boolean isActive(Instant now) {
            return !now.isBefore(start) && now.isBefore(start.plus(length));
        }
    }

    public static Date dateAt(Instant when) {
        long s = when.getEpochSecond() - EPOCH_SECONDS;
        int year = (int) Math.floorDiv(s, YEAR) + 1;
        long inYear = Math.floorMod(s, YEAR);
        int month = (int) (inYear / MONTH);
        int day = (int) ((inYear % MONTH) / DAY) + 1;
        return new Date(year, month, day);
    }

    /** The next real instant (at or after {@code now}) that the given month/day starts. */
    public static Instant next(Instant now, int month, int day) {
        long offset = month * MONTH + (day - 1) * DAY;
        long s = now.getEpochSecond() - EPOCH_SECONDS;
        long yearStart = Math.floorDiv(s, YEAR) * YEAR;
        long t = yearStart + offset;
        if (t < s) t += YEAR;
        return Instant.ofEpochSecond(EPOCH_SECONDS + t);
    }

    /** The start of the occurrence that is running now, or the next one if none is running. */
    private static Instant currentOrNext(Instant now, int month, int day, Duration length) {
        Instant last = next(now, month, day).minusSeconds(YEAR);
        return now.isBefore(last.plus(length)) ? last : next(now, month, day);
    }

    /** A new mayor takes office on Late Spring 27. */
    public static Instant nextMayorChange(Instant now) {
        return next(now, 2, 27);
    }

    /** Voting opens on Late Summer 27. */
    public static Instant nextElectionOpens(Instant now) {
        return next(now, 5, 27);
    }

    /** Calendar events that can move Bazaar demand, sorted by start time. */
    public static java.util.List<Event> upcomingEvents(Instant now) {
        java.util.List<Event> events = new java.util.ArrayList<>();
        events.add(new Event("New mayor takes office", nextMayorChange(now), Duration.ZERO));
        events.add(new Event("Mayor election voting opens", nextElectionOpens(now), Duration.ZERO));
        events.add(new Event("Spooky Festival", currentOrNext(now, 7, 29, Duration.ofSeconds(3 * DAY)), Duration.ofSeconds(3 * DAY)));
        events.add(new Event("Season of Jerry", currentOrNext(now, 11, 24, Duration.ofSeconds(3 * DAY)), Duration.ofSeconds(3 * DAY)));
        events.add(new Event("New Year Celebration", currentOrNext(now, 11, 29, Duration.ofSeconds(3 * DAY)), Duration.ofSeconds(3 * DAY)));
        events.sort(java.util.Comparator.comparing(Event::start));
        return events;
    }

    /** "3h 12m" / "2d 4h" / "45m". */
    public static String formatDuration(Duration d) {
        long minutes = Math.max(0, d.toMinutes());
        long days = minutes / (60 * 24);
        long hours = (minutes / 60) % 24;
        long mins = minutes % 60;
        if (days > 0) return days + "d " + hours + "h";
        if (hours > 0) return hours + "h " + mins + "m";
        return mins + "m";
    }
}
