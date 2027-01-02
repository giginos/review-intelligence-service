package de.aikanet.reviews.inference.budget;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.inference.InferenceConnector.Tokens;

@Service
public class SpendLedger {

    public static final String MODEL = "gpt-5.4-mini-2026-03-17";
    private static final String PRICE_VERSION = "openai-gpt-5.4-mini-global-v1";
    private static final int OUTPUT_LIMIT = 768;
    private static final long INPUT_PRICE = 750;
    private static final long OUTPUT_PRICE = 4_500;

    private final Authorizations authorizations;
    private final Reservations reservations;
    private final Charges charges;
    private final JdbcAggregateOperations aggregates;

    SpendLedger(Authorizations authorizations, Reservations reservations, Charges charges,
                JdbcAggregateOperations aggregates) {
        this.authorizations = authorizations;
        this.reservations = reservations;
        this.charges = charges;
        this.aggregates = aggregates;
    }

    // Commit the hold before dispatch. Serializable isolation prevents two callers from spending the same balance.
    @Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.SERIALIZABLE)
    public long reserve(Scope scope, Method method, int outputLimit) {
        var authorization = authorized(scope);
        if (outputLimit < 1 || outputLimit > OUTPUT_LIMIT) {
            throw new IllegalArgumentException("Invalid evaluation output limit.");
        }
        var previous = reservations.findAllByAuthorizationId(scope.authorizationId());
        var settled = settledCharges(previous);
        long amount = charge(authorization.preflightNanodollars(), new Tokens(method.inputLimit, outputLimit));
        requireCapacity(method, authorization, amount, new History(previous, settled));
        return aggregates.insert(new Reservation(null, scope.authorizationId(), method, amount,
                authorization.preflightNanodollars(), method.inputLimit, outputLimit)).id();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void settle(long reservationId, Tokens tokens) {
        var reservation = reservations.findById(reservationId).orElseThrow();
        long amount = charge(reservation.preflightNanodollars(), tokens);
        if (tokens.input() > reservation.inputLimit() || tokens.output() > reservation.outputLimit()
                || amount > reservation.reservedNanodollars()) {
            throw new IllegalStateException("Evaluation usage exceeded its reservation.");
        }
        aggregates.insert(new Charge(reservationId, amount, tokens.input(), tokens.output()));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public boolean isAuthorized(Scope scope) {
        return authorizations.findById(scope.authorizationId())
                .filter(authorization -> matches(scope, authorization)).isPresent();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseUnsent(long reservationId) {
        aggregates.insert(new Charge(reservationId, 0, 0, 0));
    }

    private Authorization authorized(Scope scope) {
        return authorizations.findById(scope.authorizationId()).filter(authorization -> matches(scope, authorization))
                .orElseThrow(() -> new IllegalStateException("Evaluation authorization unavailable."));
    }

    private static boolean matches(Scope scope, Authorization authorization) {
        return authorization.datasetHash().equals(scope.datasetHash())
                && authorization.referenceHash().equals(scope.referenceHash())
                && PRICE_VERSION.equals(authorization.priceVersion())
                && authorization.expiresAt().isAfter(Instant.now());
    }

    private Map<Long, Charge> settledCharges(List<Reservation> previous) {
        if (previous.isEmpty()) {
            return Map.of();
        }
        var ids = previous.stream().map(Reservation::id).toList();
        return charges.findAllByReservationIdIn(ids).stream()
                .collect(Collectors.toMap(Charge::reservationId, Function.identity()));
    }

    private static void requireCapacity(Method method, Authorization authorization, long amount, History history) {
        if (history.reservations().size() != history.charges().size()) {
            throw new IllegalStateException("An earlier evaluation charge is unresolved.");
        }
        long attempts = history.reservations().stream().filter(entry -> entry.method() == method).count();
        long spent = history.charges().values().stream().mapToLong(Charge::chargedNanodollars).sum();
        if (attempts >= method.attempts || amount > authorization.capNanodollars() - spent) {
            throw new IllegalStateException("Evaluation budget or request limit reached.");
        }
    }

    private static long charge(long preflight, Tokens tokens) {
        return preflight + tokens.input() * INPUT_PRICE + tokens.output() * OUTPUT_PRICE;
    }

    public record Scope(long authorizationId, String datasetHash, String referenceHash) {
    }

    public enum Method {
        STRUCTURED(8_192, 63), BASELINE(32_768, 1);

        private final int inputLimit;
        private final int attempts;

        Method(int inputLimit, int attempts) {
            this.inputLimit = inputLimit;
            this.attempts = attempts;
        }

        public boolean acceptsInput(int tokens) {
            return tokens > 0 && tokens <= inputLimit;
        }
    }

    private record History(List<Reservation> reservations, Map<Long, Charge> charges) {
    }
}
