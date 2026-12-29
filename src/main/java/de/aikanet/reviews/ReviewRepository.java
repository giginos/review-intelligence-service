package de.aikanet.reviews;

import org.springframework.data.repository.CrudRepository;

interface ReviewRepository extends CrudRepository<StoredReview, Long> {
}
