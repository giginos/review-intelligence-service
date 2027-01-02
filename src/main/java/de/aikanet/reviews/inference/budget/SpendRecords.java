package de.aikanet.reviews.inference.budget;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.repository.CrudRepository;

@Table(name = "inference_authorization", schema = "ari")
record Authorization(@Id Long id, String datasetHash, String referenceHash, String priceVersion, long capNanodollars,
                     long preflightNanodollars, Instant expiresAt) {
}

@Table(name = "inference_reservation", schema = "ari")
record Reservation(@Id Long id, long authorizationId, SpendLedger.Method method, long reservedNanodollars,
                   long preflightNanodollars, int inputLimit, int outputLimit) {
}

@Table(name = "inference_charge", schema = "ari")
record Charge(@Id Long reservationId, long chargedNanodollars, int inputTokens, int outputTokens) {
}

interface Authorizations extends CrudRepository<Authorization, Long> {
}

interface Reservations extends CrudRepository<Reservation, Long> {
    List<Reservation> findAllByAuthorizationId(long authorizationId);
}

interface Charges extends CrudRepository<Charge, Long> {
    List<Charge> findAllByReservationIdIn(Collection<Long> ids);
}
