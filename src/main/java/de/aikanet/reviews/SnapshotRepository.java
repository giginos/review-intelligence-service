package de.aikanet.reviews;

import java.util.Optional;

import org.springframework.data.repository.CrudRepository;

interface SnapshotRepository extends CrudRepository<DatasetSnapshot, Long> {

    Optional<DatasetSnapshot> findBySnapshotKey(String snapshotKey);
}
