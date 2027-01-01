package de.aikanet.reviews.comparison;

import java.util.Optional;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Service;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ComparisonResults {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final StoredComparisons comparisons;

    ComparisonResults(StoredComparisons comparisons) {
        this.comparisons = comparisons;
    }

    public Optional<Result> find(long id) {
        return comparisons.findById(id).map(row -> new Result(Long.toString(row.id()),
                JSON.readValue(row.report(), ComparisonReport.class)));
    }

    Result save(ComparisonInput input, ComparisonReport report) {
        var stored = comparisons.save(new StoredComparison(null, input.target().snapshotId(), input.comparatorId(),
                JSON.writeValueAsString(report)));
        return new Result(Long.toString(stored.id()), report);
    }

    public record Result(String id, ComparisonReport report) {
    }
}

interface StoredComparisons extends CrudRepository<StoredComparison, Long> {
}

@Table(name = "comparison_result", schema = "ari")
record StoredComparison(@Id Long id, long targetSnapshotId, long comparatorSnapshotId, String report) {
}
