# ADR 004 · Provider-neutral extraction

P8 uses a single `InferenceConnector` interface for a structured text request and a response with reported token counts. The connector identifies an immutable model version and translates the provider protocol. The application owns precheck, batching, exact evidence validation, grouping, reuse and persistence. Using the JDK HTTP client and existing Jackson support keeps the connector independent of a provider SDK.

The OpenAI implementation speaks the Responses wire format over a credential-free loopback transport. Application and CI verification run against a local substitute. Production endpoint access, credential injection and a durable spend reservation and reconciliation workflow require separately approved live integration. The existing deterministic adapter remains the normal CLI path. The dashboard reads stored usage without invoking any connector.

Connector analyses claim their snapshot in PostgreSQL before checking the cache. The claim serializes dispatch across connections and keeps the snapshot available through result storage. The next transaction reads the committed reuse entry after acquiring the claim. The claim is deleted before commit and rollback releases it on failure. Revocation cascades to any stale claim that was committed outside this flow.

Adding a provider requires a connector with an immutable identity, bounded transport and strict structured output, plus provider-specific contract tests. Provider output does not establish that a review actually supports a hypothesis. ARI validates references and applies the same qualifying-request rule regardless of connector, and the live evaluation measures evidence fidelity separately. [AC-08 scope](../../specs/non-functional-constraints/openai-inference-poc.md)
