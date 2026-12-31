package de.aikanet.reviews.results;

import org.springframework.data.repository.CrudRepository;

interface AnalysisResults extends CrudRepository<StoredAnalysis, Long> {
}
