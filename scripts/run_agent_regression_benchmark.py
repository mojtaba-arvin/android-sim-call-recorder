#!/usr/bin/env python3
"""Compare before/after agent benchmark records; never invokes a model."""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "agent-system"))
from evaluation.regression_runner import compare_runs


def read_json(path: Path):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ValueError(f"cannot read JSON from {path}: {exc}") from exc


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dataset", type=Path, default=ROOT / "agent-system/evaluation/benchmark-cases.v1.json")
    parser.add_argument("--baseline", type=Path, required=True, help="Prior versioned run record JSON")
    parser.add_argument("--candidate", type=Path, required=True, help="New versioned run record JSON")
    parser.add_argument("--output", type=Path, required=True, help="New report path; existing files are never overwritten")
    args = parser.parse_args()
    try:
        report = compare_runs(read_json(args.dataset), read_json(args.baseline), read_json(args.candidate))
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with args.output.open("x", encoding="utf-8") as handle:
            json.dump(report, handle, indent=2, sort_keys=True)
            handle.write("\n")
    except (ValueError, OSError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2
    print(f"Regression report written: {args.output}")
    print(f"Overall: {report['overall']}; regressions={len(report['regressions'])}; improvements={len(report['improvements'])}")
    return 1 if report["overall"] in {"fail", "regression"} else 0


if __name__ == "__main__":
    raise SystemExit(main())
