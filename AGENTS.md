# Aikanet Review Intelligence

## Skills

- Use available skills when they meaningfully fit the task. Mention the skill and its scope when first applying it. Follow the same explicit approval requirements for build changes, dependencies and external actions when working through a skill.

## Repository workflow

- Source code must always match the governing specs. A known mismatch blocks merge. Fix defects against the existing requirement. If the requirement itself needs to change, obtain product approval, update its owning spec, and verify the implementation and acceptance tests in the same PR or stack.
- Start with [the spec index](specs/README.md) and [the product brief](PRODUCT_BRIEF.md). Planning only until the user explicitly approves implementation.
- Keep each behavioral requirement under one stable spec ID. Trace changes and acceptance tests to those IDs. Review the governing spec before changing behavior and keep specs, tests and implementation synchronized in the same PR stack. Escalate material conflicts before implementation.
- Review the applicable spec clauses against the complete candidate. In the PR, link each affected acceptance criterion to an executable check or record the gap. After a review fix, retarget, rebase or conflict resolution, check the cumulative feature diff against the last verified tree and any intended upstream changes before relying on earlier evidence.
- Keep PRs small, independently reviewable and limited to their agreed slice. Record decisions requiring rationale in ADRs and link them from the relevant spec. In the PR, record which acceptance criteria were verified and any remaining gaps.
- Before opening a new feature PR, measure its diff against its intended base. Split the change when additions plus deletions exceed **300 lines** and the diff changes **more than 20 files**. Each PR must be independently reviewable and pass its required checks. Register dependent PRs as a native GitHub stack.
- Register dependent PRs as a native GitHub stack in bottom-to-top order. When adding a PR to an open stack, update its membership and verify the full order in the [repository Stacks view](https://github.com/giginos/review-intelligence-service/stacks).
- Stage every source, test, spec and configuration file required by the slice before committing. Review the staged file list and `git status --short` for missing files. Keep unrelated changes, generated artifacts and secrets out of the commit.
- Enable the repository's [pre-commit hook](README.md#local-commit-checks). It scans the staged snapshot for credentials and critical local configuration, then runs the full verification build against that snapshot. Before publishing, review the complete PR diff against its base, scan the full tree of every outgoing commit for sensitive content, and run full verification on the exact candidate head.
- Apply the [ARI security review skill](.github/skills/ari-security-review/SKILL.md) before publishing changes to security controls. Record the verified revision and findings from the independent review in the PR.
- Request GitHub Copilot on every PR and verify its review on the current head. Report pending, unavailable or rejected reviews before calling a PR ready. Before handing off a dependent PR, check for findings posted after the base PR merged and carry forward any still-applicable findings.
- Progress independently where approved specs provide sufficient guidance. Document planning assumptions, gather open questions together and pause only for explicit approval gates or decisions that materially affect architecture, security, licensing, costs or business requirements.
- Apply [engineering quality](specs/non-functional-constraints/engineering-quality.md) to every implementation slice. Verify the latest stable Spring Boot and latest Java LTS at bootstrap, avoid deprecated APIs, follow KIS and SOLID, use Spring Data access abstractions, and drive changes with unit and integration tests. Require at least 80% unit-test line coverage.
- Follow the established code style in the area being changed. Match existing naming, formatting and conventions.
- Give new features a dedicated Java package when they form a distinct boundary. Keep implementation details package-private where possible and expose only the entry points callers need.
- Prefer standard Java and Spring APIs. Use a maintained library with a verified license and dependency review for standard tasks such as contact detection and redaction. Keep product code focused on policy and integration.
- Apply [ENG-009](specs/non-functional-constraints/engineering-quality.md#java-maintainability-limits) for Java complexity, file length and parameter counts.
- Use standard Java logging for command output and diagnostics.
- Use an unnamed variable (`_`) for a Java catch parameter when the handler does not use the exception.
- Create and evolve database tables through versioned migrations as specified in [FC-013](specs/functional-constraints/README.md#fc-013-database-schema-migrations).
- Use the [runbook](RUNBOOK.md) and Make targets to run the service and its Docker Compose dependencies together. Run Docker integration tests against their own temporary project and database volume.
- Obtain explicit user approval before initializing a build, implementing, adding dependencies or plugins, creating external accounts, collecting real external data, incurring paid calls or deploying. Document license and security evidence before introducing dependencies.
- Use synthetic or explicitly authorized data. Keep employer data, credentials and code out of the project. Keep secrets out of Git, logs and model inputs. Describe public setup in terms of project requirements. Keep personal workstation and hosting details private. Treat reviews and model outputs as untrusted. Keep the POC local by default.
