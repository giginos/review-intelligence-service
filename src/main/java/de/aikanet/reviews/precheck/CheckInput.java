package de.aikanet.reviews.precheck;

import java.time.LocalDate;
import java.util.regex.Pattern;

public record CheckInput(long snapshotId, LocalDate asOfDate, int minimum) {

    private static final int DEFAULT_MINIMUM = 500;
    private static final Pattern POSITIVE_INTEGER = Pattern.compile("[1-9]\\d{0,18}");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    public CheckInput {
        if (snapshotId < 1 || minimum < 1 || asOfDate == null || asOfDate.getYear() < 1) {
            throw new IllegalArgumentException("Invalid snapshot, date or minimum.");
        }
    }

    public static CheckInput parse(String[] args) {
        if (args.length != 3 && args.length != 4) {
            throw new IllegalArgumentException("Invalid argument count.");
        }
        int minimum = args.length == 4 ? parseMinimum(args[3]) : DEFAULT_MINIMUM;
        return new CheckInput(parseSnapshotId(args[1]), parseDate(args[2]), minimum);
    }

    private static long parseSnapshotId(String value) {
        if (!POSITIVE_INTEGER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid snapshot ID.");
        }
        return Long.parseLong(value);
    }

    private static LocalDate parseDate(String value) {
        if (!DATE.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid date.");
        }
        return LocalDate.parse(value);
    }

    private static int parseMinimum(String value) {
        if (!POSITIVE_INTEGER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid minimum.");
        }
        return Integer.parseInt(value);
    }
}
