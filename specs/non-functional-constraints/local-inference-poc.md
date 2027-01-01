# P8 local inference proposal

**Status** · Deferred in favor of the [OpenAI-first slice](openai-inference-poc.md). The runtime and model details below describe the approved local experiment for a later slice. [AI reliability](ai-reliability.md) owns the evaluation requirements.

## Runtime and model

Use the official Ollama 0.40.26 image with multi-platform index `sha256:668c3d617fb5909328accbb74eb435e2fde5573a6b8227636c6d90fa0abf52b5`. Verify the selected platform digest and reported runtime version when preparing the image. Ollama source is MIT. Keep the image, its third-party notices, and the model artifacts out of Git. [Release](https://github.com/ollama/ollama/releases/tag/v0.40.26) · [Runtime license](https://github.com/ollama/ollama/blob/v0.40.26/LICENSE)

Use Qwen3 4B Q4_K_M from the Ollama registry. The 2.5 GB model package manifest has digest `sha256:359d7dd4bcdab3d86b87d73ac27966f4dbb9f5efdfcc75d34a8764a09474fae7`. The registry license layer matches its digest and contains Apache 2.0, consistent with the upstream model card. Verify the manifest and all referenced artifacts during provisioning. Reject an unverified alias before inference or cache reuse. [Ollama model package](https://ollama.com/library/qwen3:4b) · [Qwen model card](https://huggingface.co/Qwen/Qwen3-4B)

The 1 January 2027 Go OSV lookup returned nine records with open ranges. The linked GitHub advisories list affected versions through 0.20.2 or earlier. Those published ranges exclude 0.40.26. Keep the runtime private because model-management endpoints have historically been covered by access-control advisories and version ranges alone do not establish an isolation boundary. Check the actual pinned image and bundled dependencies before using it. [Model-management advisory](https://github.com/advisories/GHSA-f6mr-38g8-39rg) · [Latest matched Go report](https://pkg.go.dev/vuln/GO-2026-5750)

## Proposed limits and isolation

| Limit | Proposal |
| --- | --- |
| Runtime resources | One CPU-only worker, at most four CPUs, 8 GiB container memory and one concurrent generation. |
| Request budget | Up to eight reviews per batch, an 8,192-token context window, up to 768 generated tokens and a 60-second request deadline. Bound serialized input and response bytes. No automatic retries. |
| Evaluation run | At most 80 inference requests, 30 minutes from analysis start to stored result, and EUR 0 in external charges. A compatible warm reopen must issue zero inference requests. |

Provision the pinned artifacts separately before the experiment. During inference, expose no Ollama port on the host. Connect the CLI and worker on a private internal Docker network with external egress denied and cloud features disabled. Keep the worker off the database network and give it no database credential, Docker socket, host mounts beyond the verified model store, or executable tools. Limit the application to a fixed local endpoint and structured responses, with redirects disabled. Verify the effective network boundary and show that a timeout or cancellation stops the worker invocation and prevents incomplete results from becoming reusable. [Docker internal networks](https://docs.docker.com/reference/compose-file/networks/#internal) · [Ollama cloud controls](https://docs.ollama.com/faq#how-do-i-disable-ollama-s-cloud-features) · [Ollama structured outputs](https://docs.ollama.com/capabilities/structured-outputs)

Reuse the existing Spring HTTP client, deterministic precheck, strict output validation, and versioned results. Keep fixture runs and their existing keys valid. For the live demo, use the three existing themes with separate results for theme-only evidence and explicit requests, as required by [FC-005 and FC-006](../functional-constraints/README.md#fc-005-evidence-grouping-and-comparison). A live candidate must cite its qualifying request excerpts and retain the existing synthetic uncertainty. Record the model and runtime digests, prompt and schema versions, bounded run configuration, timing, outcome and observed local invocations. Display recorded usage and limitations in reopened results. Only a completed compatible result can bypass inference. Guard concurrent equivalent runs before dispatch so a cache miss does not generate duplicate work.

## Proposed demo and quality gate

- Freeze a synthetic fixture with 500 eligible reviews with distinct source IDs and distinct review text. Run import, precheck, cold inference, persistence and dashboard reopen on that fixture. Require 500 of 500 eligible reviews to complete for the demo. Record elapsed time, container peak memory, version identities, attempted and completed invocations and observed coverage. Verify zero external calls, zero external charges and zero inference invocations on the compatible cache hit.
- Freeze a 60-review reference sample before inference. Use 15 items for each of the three existing themes and 15 controls. Include paraphrased requests, theme-only mentions and instruction-like controls. Annotate the theme, exact supporting excerpt and whether the excerpt qualifies as an explicit request. Adjudicate ambiguous labels before scoring and keep a record of the decision.
- Require all persisted quotes and review IDs to pass structural traceability checks. Manually compare sampled extraction and candidate citations with the reference. Require at least 90% of audited evidence links to support their assigned theme and request status, and at least 80% recall of the annotated supported needs. Report both numerators and denominators, including false positives on controls. Under-threshold output leaves AC-08 open.
- Exercise oversized or invalid responses, timeout, cancellation and cache compatibility in CI against a deterministic local HTTP substitute. Keep the real-weight experiment separate from required CI. The comparative baseline remains part of the planned P10 evaluation.
