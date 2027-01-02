package de.aikanet.reviews.inference.openai;

import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import tools.jackson.databind.JsonNode;

import de.aikanet.reviews.inference.InferenceConnector;
import de.aikanet.reviews.inference.budget.SpendLedger;
import de.aikanet.reviews.inference.budget.SpendLedger.Method;
import de.aikanet.reviews.inference.budget.SpendLedger.Scope;

final class MeteredOpenAiConnector implements InferenceConnector, AutoCloseable {

    private final OpenAiTransport transport;
    private final SpendLedger ledger;
    private final Scope scope;
    private final Method method;

    MeteredOpenAiConnector(OpenAiTransport transport, SpendLedger ledger, Scope scope, Method method) {
        this.transport = transport;
        this.ledger = ledger;
        this.scope = scope;
        this.method = method;
    }

    @Override
    public Identity identity() {
        return new Identity("openai-responses-metered", SpendLedger.MODEL);
    }

    @Override
    public Response complete(Request request) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Inference was interrupted.");
        }
        var payload = OpenAiResponsesConnector.prepare(request, identity().modelVersion());
        long reservation = ledger.reserve(scope, method, request.maxOutputTokens());
        int inputTokens = OpenAiResponsesConnector.inputTokens(post(OpenAiTransport.Operation.COUNT, payload.count(), reservation));
        if (!method.acceptsInput(inputTokens)) {
            ledger.settle(reservation, new Tokens(0, 0));
            throw new IllegalStateException("Evaluation input exceeded its token limit.");
        }
        if (!canGenerate()) {
            settleUnsent(OpenAiTransport.Operation.GENERATE, reservation);
            throw new IllegalStateException("Evaluation authorization unavailable.");
        }
        var result = post(OpenAiTransport.Operation.GENERATE, payload.generation(), reservation);
        ledger.settle(reservation, OpenAiResponsesConnector.generationUsage(result, identity().modelVersion()));
        return OpenAiResponsesConnector.decode(result, identity().modelVersion());
    }

    private boolean canGenerate() {
        try {
            return ledger.isAuthorized(scope);
        } catch (DataAccessException | TransactionException _) {
            return false;
        }
    }

    private JsonNode post(OpenAiTransport.Operation operation, byte[] payload, long reservation) {
        try {
            return transport.post(operation, payload);
        } catch (OpenAiTransport.NotDispatched failure) {
            settleUnsent(operation, reservation);
            throw failure;
        }
    }

    private void settleUnsent(OpenAiTransport.Operation operation, long reservation) {
        // JDBC may reject an interrupted caller. Restore cancellation after the independent settlement.
        boolean interrupted = Thread.interrupted();
        try {
            if (operation == OpenAiTransport.Operation.COUNT) {
                ledger.releaseUnsent(reservation);
            } else {
                ledger.settle(reservation, new Tokens(0, 0));
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public void close() {
        transport.close();
    }
}
