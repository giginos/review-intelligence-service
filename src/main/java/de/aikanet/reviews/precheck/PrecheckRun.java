package de.aikanet.reviews.precheck;

import java.time.LocalDate;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table(name = "precheck_run", schema = "ari")
record PrecheckRun(@Id Long id, long snapshotId, int minimum, LocalDate asOfDate) {
}
