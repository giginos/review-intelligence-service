package de.aikanet.reviews.inference.budget;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;

import de.aikanet.reviews.inference.InferenceConnector.Tokens;
import de.aikanet.reviews.inference.budget.SpendLedger.Method;
import de.aikanet.reviews.inference.budget.SpendLedger.Scope;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpendLedgerTest {

    private static final Scope SCOPE = new Scope(1, "a".repeat(64), "b".repeat(64));
    private static final String PRICE = "openai-gpt-5.4-mini-global-v1";

    @Test
    void holdsWorstCaseCostThenCountsOnlyKnownUsageAndThePreflightAllowance() {
        var fixture = new Fixture(authorization(9_600_125, PRICE, Instant.MAX));
        var ledger = fixture.ledger();
        long first = ledger.reserve(SCOPE, Method.STRUCTURED, 768);
        assertEquals(9_600_125, fixture.reservations.getFirst().reservedNanodollars());
        assertThrows(IllegalStateException.class, () -> ledger.reserve(SCOPE, Method.STRUCTURED, 768));
        assertThrows(IllegalStateException.class, () -> ledger.settle(first, new Tokens(8_193, 768)));
        assertTrue(fixture.charges.isEmpty());
        ledger.settle(first, new Tokens(30, 7));
        assertEquals(List.of(new Charge(first, 54_125, 30, 7)), fixture.charges);
        assertThrows(IllegalStateException.class, () -> ledger.reserve(SCOPE, Method.STRUCTURED, 768));
    }

    @Test
    void checksPriceExpiryAndBothFixtureHashesBeforeReserving() {
        var expired = new Fixture(authorization(1_000_000_000, PRICE, Instant.EPOCH));
        var unknownPrice = new Fixture(authorization(1_000_000_000, "unknown", Instant.MAX));
        var fixture = new Fixture(authorization(1_000_000_000, PRICE, Instant.MAX));
        var ledger = fixture.ledger();
        assertThrows(IllegalStateException.class, () -> expired.ledger().reserve(SCOPE, Method.BASELINE, 768));
        assertThrows(IllegalStateException.class, () -> unknownPrice.ledger().reserve(SCOPE, Method.BASELINE, 768));
        assertFalse(ledger.isAuthorized(new Scope(2, SCOPE.datasetHash(), SCOPE.referenceHash())));
        assertFalse(ledger.isAuthorized(new Scope(1, SCOPE.datasetHash(), SCOPE.datasetHash())));
        assertFalse(expired.ledger().isAuthorized(SCOPE));
        assertThrows(IllegalArgumentException.class, () -> ledger.reserve(SCOPE, Method.BASELINE, 769));
        assertTrue(fixture.reservations.isEmpty());
        assertTrue(ledger.isAuthorized(SCOPE));
    }

    @Test
    void enforcesSeparateMethodAndInputLimits() {
        var fixture = new Fixture(authorization(1_000_000_000, PRICE, Instant.MAX));
        var ledger = fixture.ledger();
        long first = ledger.reserve(SCOPE, Method.BASELINE, 768);
        ledger.releaseUnsent(first);
        assertEquals(List.of(new Charge(first, 0, 0, 0)), fixture.charges);
        assertThrows(IllegalStateException.class, () -> ledger.reserve(SCOPE, Method.BASELINE, 768));
        assertEquals(2, ledger.reserve(SCOPE, Method.STRUCTURED, 768));
        assertTrue(Method.BASELINE.acceptsInput(32_768));
        assertFalse(Method.BASELINE.acceptsInput(32_769));
        assertFalse(Method.STRUCTURED.acceptsInput(0));
    }

    private static Authorization authorization(long cap, String price, Instant expiry) {
        return new Authorization(1L, SCOPE.datasetHash(), SCOPE.referenceHash(), price, cap, 125, expiry);
    }

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static final class Fixture {

        private final Authorization authorization;
        private final List<Reservation> reservations = new ArrayList<>();
        private final List<Charge> charges = new ArrayList<>();

        private Fixture(Authorization authorization) {
            this.authorization = authorization;
        }

        SpendLedger ledger() {
            return new SpendLedger(stub(Authorizations.class, (_, _, args) ->
                    Optional.of(authorization).filter(item -> item.id().equals(args[0]))),
                    stub(Reservations.class, (_, method, args) -> reservationQuery(method.getName(), args)),
                    stub(Charges.class, (_, _, _) -> List.copyOf(charges)),
                    stub(JdbcAggregateOperations.class, (_, _, args) -> insert(args[0])));
        }

        private Object reservationQuery(String method, Object[] args) {
            return switch (method) {
                case "findAllByAuthorizationId" -> List.copyOf(reservations);
                case "findById" -> reservations.stream().filter(item -> item.id().equals(args[0])).findFirst();
                default -> throw new AssertionError(method);
            };
        }

        private Object insert(Object entity) {
            if (entity instanceof Reservation item) {
                var saved = new Reservation((long) reservations.size() + 1, item.authorizationId(), item.method(),
                        item.reservedNanodollars(), item.preflightNanodollars(), item.inputLimit(), item.outputLimit());
                reservations.add(saved);
                return saved;
            }
            charges.add((Charge) entity);
            return entity;
        }
    }
}
