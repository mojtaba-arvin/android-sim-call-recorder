# Agent operational metrics v1

Status: definitions and provisional guardrails only; no live measurements or baseline are claimed.

The machine-readable registry is [operational-metrics.v1.json](operational-metrics.v1.json). It defines seven operational metrics for issue #14/A3.6.

## Reporting contract

Every measurement must retain the numerator, denominator, sample size, rolling 30-day observation window, extraction timestamp, and GitHub source references. If the minimum sample size is not met, report `insufficient_sample` rather than a percentage. Report partial, blocked, and failed tasks separately.

| Metric | Initial guardrail | Safety interpretation |
|---|---:|---|
| Task success rate | >= 85% | Only fully evidenced passes count |
| Escaped defect rate | <= 2% | Any critical escaped defect triggers review |
| CI retry rate | <= 15% | Retries never erase original failures |
| Unsupported claim rate | 0% | Any critical unsupported claim is an incident |
| Human intervention rate | Report only | Never optimize away required escalation |
| Median time to PR | <= 8 hours | Report p90 and external wait separately |
| Runner minutes per accepted task | <= 60 | Never reduce mandatory verification to save time |

These are initial guardrails, not measured baselines. The minimum sample sizes are defined per metric in the JSON registry. Do not claim that a threshold is met until a reproducible extraction exists.

## Resource/cost boundary

The resource-cost proxy is GitHub Actions runner minutes per accepted task. No paid API, paid model, or external evaluation service is required or authorized. If future metering is added, it must be a separate owner-approved change and must not transmit repository secrets or personal data.

## Anti-gaming and privacy

- Keep denominators stable and include blocked/failed tasks.
- Do not suppress defects, retry counts, or unsupported claims.
- Human intervention is descriptive: a correct owner/device/security escalation is not a negative outcome.
- Never weaken API 24/26/35 tests, required checks, physical evidence requirements, consent, privacy, or release gates to improve a metric.
- Retain only aggregate operational data and public GitHub references; never store call audio or personal identifiers.
