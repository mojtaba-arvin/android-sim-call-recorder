# Agent regression benchmark runner

The A3.5 runner compares two versioned evaluation result records against the deterministic A3.1 case dataset. It never invokes a model, calls a paid API, or treats fixture output as live evaluation.

## Run contract

Each baseline/candidate JSON record includes:
- Dataset ID and version.
- Unique run ID and agent/prompt/toolset versions.
- Context snapshot SHA and target commit SHA.
- Timezone-aware start and completion timestamps.
- One result for every dataset case, with score (0–100), status, hard-fail flag, rationale, and evidence references.

The runner rejects missing/duplicate/unknown case coverage, invalid SHAs, mismatched dataset versions, missing evidence on passing cases, hard-fail/status contradictions, and privacy-sensitive fields. A pass requires evidence references. A candidate hard-fail always makes the overall result fail, regardless of score gains elsewhere.

## Comparison rules

- Regression: status worsens, score drops by at least five points, or a new hard-fail appears.
- Improvement: status improves or score increases by at least five points, provided the case did not regress.
- Overall: `fail` if any candidate hard-fail; otherwise `regression` if any case regresses; otherwise `improved` if at least one improves; otherwise `unchanged`.

The runner requires exact case coverage in both records. It retains the output report at the caller-specified path using exclusive file creation, so a prior result cannot be overwritten accidentally.

## Example

```bash
python3 scripts/run_agent_regression_benchmark.py \
  --baseline /path/to/baseline-run.json \
  --candidate /path/to/candidate-run.json \
  --output agent-system/evaluation/results/2026-11-30-prompt-v2-vs-v1.json
```

The example paths are illustrative. No result file is included until a real, authorized evaluation run with complete evidence exists. Record the report SHA and source run records in the associated issue/PR.

## Limitations

This tool validates and compares supplied records; it does not independently verify every referenced source, run a live agent, or prove general reliability. Evidence links must be audited with the A3.3 validator and the source CI/device records. A benchmark fixture is not a test result.
