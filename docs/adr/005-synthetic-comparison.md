# ADR 005 · Synthetic comparison evidence

P9 implements one allowlisted fictional comparator alongside the standalone target. It reuses synthetic import, source identity, contact minimization, deterministic extraction and snapshot revocation. Comparator import is explicit. Both cohorts keep the same source identity namespace so a duplicated identifier cannot silently change companies.

A comparison records two snapshot foreign keys and an immutable report containing eligible denominators, evidence references, version information and the effective common date interval. The CLI and dashboard read the same stored report. Deleting either snapshot invalidates the report and its evidence through the foreign keys. A separate comparison row keeps the existing standalone result ID and reuse behavior intact.

Use the intersection of observed publication intervals inside the approved lookback. This keeps mismatched dates out of both denominators. A higher target sample rate can support a hypothesis only with a qualifying target request, and the result discloses unavailable offering verification and sample limitations. [D-04 synthetic comparison policy](../../specs/functional-constraints/synthetic-comparison.md)
