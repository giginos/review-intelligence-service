package de.aikanet.reviews.results;

import java.util.Optional;

import org.springframework.data.repository.CrudRepository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

interface AnalysisResults extends CrudRepository<StoredAnalysis, Long> {
    @Override
    @Transactional(isolation = Isolation.REPEATABLE_READ, readOnly = true)
    Optional<StoredAnalysis> findById(Long id);

    Optional<StoredAnalysis> findByReuseKey(String key);
}
