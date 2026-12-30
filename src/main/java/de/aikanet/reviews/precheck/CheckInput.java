package de.aikanet.reviews.precheck;

import java.time.LocalDate;
import java.util.regex.Pattern;

record CheckInput(long snapshotId, LocalDate asOfDate, int minimum) {

    private static final int DEFAULT_MINIMUM = 500;
    private static final Pattern POSITIVE_INTEGER = Pattern.compile("[1-9]\\d{0,18}");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    static CheckInput parse(String[] args) {
        if (!POSITIVE_INTEGER.matcher(args[1]).matches() || !DATE.matcher(args[2]).matches()) {
            throw new IllegalArgumentException("Invalid snapshot ID or date.");
        }

        int minimum = args.length == 4 ? parseMinimum(args[3]) : DEFAULT_MINIMUM;
        return new CheckInput(Long.parseLong(args[1]), parseDate(args[2]), minimum);
    }

    private static LocalDate parseDate(String value) {
        var date = LocalDate.parse(value);
        if (date.getYear() == 0) {
            throw new IllegalArgumentException("Invalid year.");
        }
        return date;
    }

    private static int parseMinimum(String value) {
        if (!POSITIVE_INTEGER.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid minimum.");
        }
        return Integer.parseInt(value);
    }
}
