package de.aikanet.reviews.inference.openai;

import java.nio.file.Path;
import java.time.Duration;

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

    static MeteredOpenAiConnector live(Path secretFile, SpendLedger ledger, Scope scope, Method method) {
        return new MeteredOpenAiConnector(OpenAiTransport.live(secretFile, Duration.ofSeconds(60)), ledger, scope, method);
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
        int inputTokens = OpenAiResponsesConnector.inputTokens(transport.post(OpenAiTransport.Operation.COUNT, payload.count()));
        if (!method.acceptsInput(inputTokens)) {
            ledger.settle(reservation, new Tokens(0, 0));
            throw new IllegalStateException("Evaluation input exceeded its token limit.");
        }
        if (!ledger.isAuthorized(scope)) {
            ledger.settle(reservation, new Tokens(0, 0));
            throw new IllegalStateException("Evaluation authorization unavailable.");
        }
        var result = transport.post(OpenAiTransport.Operation.GENERATE, payload.generation());
        ledger.settle(reservation, OpenAiResponsesConnector.generationUsage(result, identity().modelVersion()));
        return OpenAiResponsesConnector.decode(result, identity().modelVersion());
    }

    @Override
    public void close() {
        transport.close();
    }
}
