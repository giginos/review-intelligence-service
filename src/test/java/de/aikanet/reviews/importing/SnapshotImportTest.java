package de.aikanet.reviews.importing;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.DatasetSnapshot.ImportOutcome;
import de.aikanet.reviews.importing.SyntheticJson.InputReview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SnapshotImportTest {
    private final Map<String, StoredReview> reviews = new HashMap<>();
    private final Map<String, DatasetSnapshot> snapshots = new HashMap<>();

    @Test
    void countsDuplicatesConflictsAndQualityExclusionsInPrecedenceOrder() {
        var retained = input("ok", "A product note. Ask reader@example.invalid\r\nCall (202) 555-0142");
        var conflicting = input("conflict", "Variant one");
        var batch = List.of(retained, retained, conflicting, input("conflict", "Variant two"),
                input(null, ""), new InputReview("synthetic-store", "empty", null, null, "", null, null), input("punctuation", "!!"),
                new InputReview("other-store", "out", null, null, null, 5, null),
                new InputReview("synthetic-store", "stars", null, null, "", 5, null),
                new InputReview("synthetic-store", "date", "2026-02-29", "de", "A note", null, null),
                new InputReview("synthetic-store", "language", "2026-12-01", "en_!", "A note", null, null));

        DatasetSnapshot first = importer().importReviews(batch);
        assertEquals(2, first.profileVersion());
        assertEquals(11, first.rawCount());
        assertEquals(1, first.eligibleCount());
        assertEquals(Set.of(outcome("DUPLICATE_ID", 1), outcome("CONFLICTING_ID", 2),
                outcome("INVALID_SOURCE_KEY", 1), outcome("EMPTY_TEXT", 1), outcome("UNUSABLE_TEXT", 1),
                outcome("OUT_OF_SCOPE", 1), outcome("STAR_ONLY", 1), outcome("INVALID_DATE", 1),
                outcome("INVALID_LANGUAGE", 1)), first.outcomes());
        assertEquals("A product note. Ask [•••]\nCall [•••]", reviews.get("ok").reviewText());
        assertEquals("https://source.invalid/review/ok", reviews.get("ok").sourceUrl());

        DatasetSnapshot repeated = importer().importReviews(batch.reversed());
        assertEquals(first, repeated);
        assertEquals(1, snapshots.size());
        assertEquals(1, reviews.size());

        DatasetSnapshot changed = importer().importReviews(List.of(input("ok", "Changed content")));
        assertEquals(0, changed.eligibleCount());
        assertEquals(Set.of(outcome("CONFLICTING_ID", 1)), changed.outcomes());
        assertEquals(1, reviews.size());
    }

    @Test
    void neverMergesDistinctSourceKeysOrKeepsUnsafeOptionalReferences() {
        List<InputReview> batch = List.of(
                new InputReview("synthetic-store", "one", "2026-12-01", "EN", "Same text", null,
                        "https://source.invalid/review?token=fixture"),
                new InputReview("synthetic-store", "two", "2026-12-01", "en", "Same text", null, "http://["),
                new InputReview("synthetic-store", "phone", "2026-12-01", "en", "+1 202 555 0142", null, null),
                new InputReview("synthetic-store", "bad\u0000id", "2026-12-01", "en", "A note", null, null));
        DatasetSnapshot result = importer().importReviews(batch);
        assertEquals(2, result.eligibleCount());
        assertNull(reviews.get("one").sourceUrl());
        assertNull(reviews.get("two").sourceUrl());
        assertEquals(Set.of(outcome("UNUSABLE_TEXT", 1), outcome("INVALID_SOURCE_KEY", 1)), result.outcomes());
    }

    private static InputReview input(String id, String text) {
        return new InputReview(" synthetic-store ", id, "2026-12-01", "EN", text, 4,
                "https://source.invalid/review/" + id);
    }

    private SnapshotImport importer() {
        ReviewRepository reviewRepo = stub(ReviewRepository.class, (method, args) -> switch (method) {
            case "findBySourceIdAndSourceReviewIdIn" -> new ArrayList<>(reviews.values()).stream()
                    .filter(review -> ((Set<?>) args[1]).contains(review.sourceReviewId())).toList();
            case "save" -> {
                StoredReview review = ((StoredReview) args[0]).withId((long) reviews.size() + 1);
                reviews.put(review.sourceReviewId(), review);
                yield review;
            }
            default -> throw new AssertionError(method + Arrays.toString(args));
        });
        SnapshotRepository snapshotRepo = stub(SnapshotRepository.class, (method, args) -> switch (method) {
            case "findBySnapshotKey" -> Optional.ofNullable(snapshots.get(args[0]));
            case "save" -> {
                DatasetSnapshot snapshot = (DatasetSnapshot) args[0];
                snapshots.put(snapshot.snapshotKey(), snapshot);
                yield snapshot;
            }
            default -> throw new AssertionError(method + Arrays.toString(args));
        });
        RevokedReviews revoked = stub(RevokedReviews.class, (method, _) -> switch (method) {
            case "findAllById" -> List.of();
            default -> throw new AssertionError(method);
        });
        return new SnapshotImport(reviewRepo, snapshotRepo, new ReviewNormalization(), revoked);
    }

    private static ImportOutcome outcome(String reason, int count) {
        return new ImportOutcome(reason, count);
    }

    private static <T> T stub(Class<T> type, java.util.function.BiFunction<String, Object[], Object> handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> handler.apply(method.getName(), args)));
    }
}
