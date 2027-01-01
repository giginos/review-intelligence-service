# ADR 002 · Use library contact redaction for synthetic imports

The [P2 import contract](../../specs/functional-constraints/import-json-v1.md) uses Phileas Core's built-in email and libphonenumber-based phone filters in the Spring Boot process. The application supplies a fixed policy and stores the minimized text. The filters require no model or external service. Spring Bean Validation checks already identified values, and libphonenumber alone covers phone numbers only.

The change from custom matching to the library changes the interpretation of some synthetic contact formats. Import profile version 2 defines the library's supported formats and requires pre-scrubbed feedback for unsupported contact details. This changes neither the input JSON schema version nor the original review and membership of any committed snapshot. Version 1 snapshots remain readable. The conflict policy still applies if re-importing produces different normalized text for a previously committed source review.
