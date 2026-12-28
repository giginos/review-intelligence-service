# Cost efficiency

| ID | Constraint |
|---|---|
| COST-001 | Reuse acquired data within granted retention limits. |
| COST-002 | Avoid redundant LLM calls by checking compatible stored artifacts first. |
| COST-003 | Reuse compatible embeddings if introduced. |
| COST-004 | Trace external calls by operation and run. Record provider/model identity, usage and estimated versus actual cost when available. Surface unknown usage or charge. |
| COST-005 | Prefer deterministic processing when sufficient. |
| COST-006 | Enforce configurable service limits and fail closed when cost cannot be bounded without explicit approval. |
| COST-007 | Require explicit authorization for paid calls. Avoid hidden automatic paid retries. |
| COST-008 | Support local processing where appropriate. |

Keep Fetch Reviews, Run Analysis and View Results independently executable. The initial proposed external ceiling is EUR 30 total. The first slice has a zero external spend allowance. Separate price ceiling from permission. A later paid operation would need a reliable unit-price basis, bounded input/output and request count, an operation/run ceiling and sufficient aggregate budget. Proposed paid accounting reserves a conservative upper bound atomically before a call and reconciles usage later. A timeout with unknown billing keeps the reservation until reconciled, with explicit approval required before another paid attempt. Include acquisition and inference independently in the ledger. Pricing, currency conversion, taxes and reconciliation rules remain open before paid use.

Include dataset or content hash, model/provider and verified version, prompt/schema versions, configuration and algorithm versions in compatibility checks. Include source permissions and relevant preprocessing versions. An unresolved mutable model alias prevents cache reuse. Use validated artifacts only and invalidate on relevant input changes or deletions. Distinguish an intentional cold repeat for evaluation from ordinary cache reuse.
