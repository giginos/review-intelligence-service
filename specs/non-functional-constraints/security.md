# Security

Requirements derive from [the product brief, section 10](../../PRODUCT_BRIEF.md#10-security-privacy-and-ai-reliability).

| ID | Constraint |
|---|---|
| SEC-001 | Document dependency rationale and evidence. |
| SEC-002 | Never execute model-generated code dynamically. |
| SEC-003 | Treat reviews, imports and model output as untrusted. Keep review data separate from instructions, bound sizes and validate at each boundary. |
| SEC-004 | Validate structured model outputs and evidence references. Reject malformed or unsupported output. |
| SEC-005 | Keep credentials and secrets out of the repository, model contexts and logs. Grant least privilege. |
| SEC-006 | Give the analysis model zero executable tools and deny runtime egress. |
| SEC-007 | Bound HTTP destinations, request/response sizes, timeouts and retries. Reject unsafe redirects and SSRF paths. Use configured endpoints with endpoint-specific allowlists. Evidence URLs are display data and trigger no server fetch. |
| SEC-008 | Minimize and protect personal data as described in [privacy](privacy.md). |
| SEC-009 | Regularly check direct and transitive dependencies for known CVEs. |
| SEC-010 | Obtain explicit user approval before adding dependencies. |

Bind the ARI UI, database and local inference service to loopback by default. Bind query values through Spring Data under ENG-004 and escape untrusted UI content by context. Validate outbound evidence-link schemes before offering links. For the proposed read-only browser UI, validate expected hosts, serve local assets and keep mutations in the CLI so cross-site browser requests cannot trigger runs or import data. Test maliciously framed review text, malformed inputs and model outputs, invalid evidence links and blocked network/cost paths.
