package de.aikanet.reviews.precheck;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class ReviewAge {

    private ReviewAge() {
    }

    public static String bucket(LocalDate publishedOn, LocalDate asOfDate) {
        long days = ChronoUnit.DAYS.between(publishedOn, asOfDate);
        if (days < 0) {
            return "FUTURE";
        }
        if (days <= 30) {
            return "DAYS_0_30";
        }
        if (days <= 90) {
            return "DAYS_31_90";
        }
        return days <= 365 ? "DAYS_91_365" : "DAYS_366_PLUS";
    }
}
