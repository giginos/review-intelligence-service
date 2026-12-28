# review-intelligence-service
AI-Powered review analysis to uncover business opportunities and competitive insights.

The current slice provides a local CLI bootstrap. See the [ARI specifications](specs/README.md) for the delivery plan.

Use Java 25 with the approved Corretto 25.0.5.1.2 distribution and Maven 3.10.3. From the repository root, run:

```sh
mvn clean verify
java -jar target/review-intelligence.jar --help
```

Verification runs the unit and integration suites and enforces the unit-only line coverage threshold. The build uses Maven Central.

## GitHub verification

GitHub Actions runs `ARI Verify` on pull requests, including PRs in a stack. During rollout, activate the `main` requirement after a successful GitHub Actions run and after the open stack reports the check. See the [repository rules](https://github.com/giginos/review-intelligence-service/rules) for active merge requirements. Run the same Maven container check locally with `sh .github/ci/verify.sh`. See [ENG-008](specs/non-functional-constraints/engineering-quality.md) for the merge requirement.
