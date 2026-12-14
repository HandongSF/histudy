#!/usr/bin/env python3
"""Deterministic candidate validation and GitHub review payload builder."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path
from typing import Any

REVIEW_MARKER = "<!-- claude-review -->"
SUMMARY_MARKER = "<!-- claude-review-summary -->"

VALID_CATEGORIES = {"bug", "logic", "security", "rule"}
SEVERITY_ORDER = {"CRITICAL": 0, "HIGH": 1, "MEDIUM": 2, "LOW": 3}
POSTABLE_SEVERITIES = ("CRITICAL", "HIGH", "MEDIUM")
CHECKLIST_KEYS = (
    "in_diff",
    "verified_in_code",
    "not_preexisting",
    "not_linter",
    "rule_scoped",
)

NUMERIC_ID_RE = re.compile(r"^[1-9][0-9]*$")
HUNK_RE = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@")
SUGGESTION_BLOCK_RE = re.compile(r"\n?```suggestion\b.*?```", re.DOTALL)


def _normalize_path(raw: str) -> str:
    return re.sub(r"^\./+", "", raw.strip())


def _require_non_empty_str(obj: dict[str, Any], key: str, ctx: str) -> str:
    val = obj.get(key)
    if not isinstance(val, str) or not val.strip():
        raise ValueError(f"{ctx}: '{key}' must be a non-empty string")
    return val.strip()


def _require_positive_int(obj: dict[str, Any], key: str, ctx: str) -> int:
    val = obj.get(key)
    if isinstance(val, bool) or not isinstance(val, int) or val <= 0:
        raise ValueError(f"{ctx}: '{key}' must be a positive integer")
    return val


def _unquote_git_path(raw: str) -> str:
    s = raw.strip()
    if len(s) >= 2 and s[0] == '"' and s[-1] == '"':
        inner = s[1:-1]
        out = bytearray()
        i = 0
        while i < len(inner):
            ch = inner[i]
            if ch == "\\" and i + 1 < len(inner):
                nxt = inner[i + 1]
                if nxt in "01234567" and i + 3 < len(inner):
                    octal = inner[i + 1 : i + 4]
                    if all(c in "01234567" for c in octal):
                        out.append(int(octal, 8))
                        i += 4
                        continue
                esc = {"n": b"\n", "t": b"\t", "r": b"\r", '"': b'"', "\\": b"\\"}.get(nxt)
                if esc is not None:
                    out.extend(esc)
                    i += 2
                    continue
            out.extend(ch.encode("utf-8"))
            i += 1
        return out.decode("utf-8", errors="replace")
    return s


def validate_candidates_doc(doc: Any, max_candidates: int = 10) -> dict[str, Any]:
    if not isinstance(doc, dict):
        raise ValueError("candidates.json root must be a JSON object")

    raw_comment_id = doc.get("summary_comment_id")
    if isinstance(raw_comment_id, int) and not isinstance(raw_comment_id, bool):
        summary_comment_id = str(raw_comment_id)
    elif isinstance(raw_comment_id, str):
        summary_comment_id = raw_comment_id.strip()
    else:
        raise ValueError("'summary_comment_id' must be a positive numeric string or integer")

    if not NUMERIC_ID_RE.match(summary_comment_id):
        raise ValueError(
            f"'summary_comment_id' must be a positive integer ID, got {summary_comment_id!r}"
        )

    range_summary = _require_non_empty_str(doc, "range_summary", "root")
    summary_markdown = _require_non_empty_str(doc, "summary_markdown", "root")

    raw_candidates = doc.get("candidates")
    if not isinstance(raw_candidates, list):
        raise ValueError("'candidates' must be a list")

    validated: list[tuple[int, dict[str, Any]]] = []
    seen_ids: set[str] = set()
    seen: dict[tuple[str, int, str], int] = {}

    for idx, item in enumerate(raw_candidates):
        ctx = f"candidates[{idx}]"
        if not isinstance(item, dict):
            raise ValueError(f"{ctx}: must be an object")

        cid = _require_non_empty_str(item, "id", ctx)
        if cid in seen_ids:
            raise ValueError(f"{ctx}: duplicate candidate id '{cid}'")
        seen_ids.add(cid)

        category = _require_non_empty_str(item, "category", ctx)
        if category not in VALID_CATEGORIES:
            raise ValueError(f"{ctx}: invalid category '{category}'")

        severity = _require_non_empty_str(item, "severity", ctx).upper()
        if severity not in SEVERITY_ORDER:
            raise ValueError(f"{ctx}: invalid severity '{severity}'")

        path = _normalize_path(_require_non_empty_str(item, "path", ctx))
        if not path:
            raise ValueError(f"{ctx}: 'path' must not be empty")
        line = _require_positive_int(item, "line", ctx)
        title = _require_non_empty_str(item, "title", ctx)
        description = _require_non_empty_str(item, "description", ctx)

        evidence = item.get("evidence")
        if not isinstance(evidence, dict):
            raise ValueError(f"{ctx}: 'evidence' must be an object")
        files_checked = evidence.get("files_checked")
        if (
            not isinstance(files_checked, list)
            or not files_checked
            or not all(isinstance(f, str) and f.strip() for f in files_checked)
        ):
            raise ValueError(f"{ctx}.evidence: 'files_checked' must be a non-empty string list")
        trigger_condition = _require_non_empty_str(evidence, "trigger_condition", f"{ctx}.evidence")
        rule_quote = evidence.get("rule_quote")
        if category == "rule" and (not isinstance(rule_quote, str) or not rule_quote.strip()):
            raise ValueError(f"{ctx}.evidence: 'rule_quote' is required for rule violations")

        suggestion = item.get("suggestion")
        if suggestion is not None and not isinstance(suggestion, str):
            raise ValueError(f"{ctx}: 'suggestion' must be a string or null")

        normalized = {
            "id": cid,
            "category": category,
            "severity": severity,
            "path": path,
            "line": line,
            "title": title,
            "description": description,
            "evidence": {
                "files_checked": [_normalize_path(f) for f in files_checked],
                "rule_quote": (
                    rule_quote.strip() if isinstance(rule_quote, str) and rule_quote.strip() else None
                ),
                "trigger_condition": trigger_condition,
            },
            "suggestion": suggestion,
        }

        dedup_key = (path, line, title.lower())
        if dedup_key in seen:
            existing_pos = seen[dedup_key]
            existing_sev = validated[existing_pos][1]["severity"]
            if SEVERITY_ORDER[severity] < SEVERITY_ORDER[existing_sev]:
                validated[existing_pos] = (validated[existing_pos][0], normalized)
            continue

        seen[dedup_key] = len(validated)
        validated.append((idx, normalized))

    validated.sort(key=lambda pair: (SEVERITY_ORDER[pair[1]["severity"]], pair[0]))
    capped = [item for _, item in validated[:max_candidates]]

    return {
        "summary_comment_id": summary_comment_id,
        "range_summary": range_summary,
        "summary_markdown": summary_markdown,
        "candidates": capped,
    }


def _strip_diff_prefix(raw: str, prefix: str) -> str | None:
    unquoted = _unquote_git_path(raw)
    if unquoted == "/dev/null":
        return None
    if unquoted.startswith(prefix):
        return _normalize_path(unquoted[len(prefix) :])
    return _normalize_path(unquoted)


def parse_diff_changed_lines(diff_text: str) -> dict[str, dict[str, set[int]]]:
    """Parse `git diff -U0` output and return right (new) and left (old) changed line numbers per path."""
    changed: dict[str, dict[str, set[int]]] = {}
    in_header = True
    old_path: str | None = None
    new_path: str | None = None
    old_rem = 0
    new_rem = 0

    for raw_line in diff_text.splitlines():
        if not in_header and (old_rem > 0 or new_rem > 0):
            if raw_line.startswith("\\"):
                continue
            if raw_line.startswith("+"):
                new_rem = max(0, new_rem - 1)
                continue
            if raw_line.startswith("-"):
                old_rem = max(0, old_rem - 1)
                continue
            if raw_line.startswith(" "):
                old_rem = max(0, old_rem - 1)
                new_rem = max(0, new_rem - 1)
                continue
            # Unexpected non-hunk line terminates current hunk
            old_rem = 0
            new_rem = 0

        if raw_line.startswith("diff --git "):
            in_header = True
            old_path = None
            new_path = None
            old_rem = 0
            new_rem = 0
            continue

        if in_header:
            if raw_line.startswith("--- "):
                old_path = _strip_diff_prefix(raw_line[4:], "a/")
                continue
            if raw_line.startswith("+++ "):
                new_path = _strip_diff_prefix(raw_line[4:], "b/")
                continue

        match = HUNK_RE.match(raw_line)
        if not match:
            continue

        in_header = False
        old_start = int(match.group(1))
        old_count = int(match.group(2)) if match.group(2) is not None else 1
        new_start = int(match.group(3))
        new_count = int(match.group(4)) if match.group(4) is not None else 1
        old_rem = old_count
        new_rem = new_count

        target = new_path or old_path
        if target is None:
            continue
        bucket = changed.setdefault(target, {"right": set(), "left": set()})
        if new_count > 0 and new_path is not None:
            bucket["right"].update(range(new_start, new_start + new_count))
        if old_count > 0:
            bucket["left"].update(range(old_start, old_start + old_count))

    return changed


def intersect_diff_lines(
    range_lines: dict[str, dict[str, set[int]]],
    pr_lines: dict[str, dict[str, set[int]]],
) -> dict[str, dict[str, set[int]]]:
    """Restrict range diff lines to lines valid in the PR diff so GitHub API never rejects with 422."""
    merged: dict[str, dict[str, set[int]]] = {}
    for path, pr_bucket in pr_lines.items():
        r_bucket = range_lines.get(path)
        if r_bucket is None:
            continue
        right = r_bucket["right"] & pr_bucket["right"]
        left = r_bucket["left"] & pr_bucket["left"]
        if not right and not left:
            # File was touched in both RANGE and PR diff, but exact lines shifted -> fall back to PR diff lines
            right = set(pr_bucket["right"])
            left = set(pr_bucket["left"])
        merged[path] = {"right": right, "left": left}
    return merged


def snap_line_to_diff(
    changed_lines: dict[str, dict[str, set[int]]], path: str, line: int
) -> tuple[str, int] | None:
    bucket = changed_lines.get(path)
    if not bucket:
        return None
    right = bucket["right"]
    if right:
        if line in right:
            return ("RIGHT", line)
        return ("RIGHT", min(right, key=lambda c: (abs(c - line), c)))
    left = bucket["left"]
    if left:
        if line in left:
            return ("LEFT", line)
        return ("LEFT", min(left, key=lambda c: (abs(c - line), c)))
    return None


def _load_diff_changed_lines(diff_range: str, repo_dir: Path) -> dict[str, dict[str, set[int]]]:
    result = subprocess.run(
        [
            "git",
            "-c",
            "core.quotepath=false",
            "diff",
            "-U0",
            "--no-color",
            "--src-prefix=a/",
            "--dst-prefix=b/",
            diff_range,
        ],
        cwd=repo_dir,
        capture_output=True,
        text=True,
        check=True,
    )
    return parse_diff_changed_lines(result.stdout)


def _format_tier_counts(counts: dict[str, int]) -> str:
    parts = [f"{tier} {counts[tier]}건" for tier in POSTABLE_SEVERITIES if counts.get(tier, 0) > 0]
    return ", ".join(parts)


def _build_summary_body(
    summary_markdown: str, counts: dict[str, int], unanchored_count: int = 0
) -> str:
    cleaned = summary_markdown.strip()
    if cleaned.startswith(SUMMARY_MARKER):
        cleaned = cleaned[len(SUMMARY_MARKER) :].lstrip()
    total = sum(counts.get(tier, 0) for tier in POSTABLE_SEVERITIES)
    if total == 0 and unanchored_count == 0:
        result_line = "**리뷰 결과**: 이 리뷰에서 열린 CRITICAL·HIGH·MEDIUM 스레드는 없습니다. 자세한 내용은 리뷰 본문을 참고하세요."
    elif total == 0 and unanchored_count > 0:
        result_line = f"**리뷰 결과**: 인라인 스레드는 없으나 diff 위치가 맞지 않아 본문에 기록된 지적 {unanchored_count}건이 있습니다. 리뷰 본문을 확인하세요."
    else:
        breakdown = _format_tier_counts(counts)
        extra = f" (본문 별도 기록 {unanchored_count}건)" if unanchored_count > 0 else ""
        result_line = f"**리뷰 결과**: 이 리뷰에서 인라인 스레드 {total}건({breakdown})을 열었습니다{extra}. 자세한 내용은 리뷰 본문과 스레드를 참고하세요."
    return f"{SUMMARY_MARKER}\n{cleaned}\n\n{result_line}"


def _build_review_body(
    range_summary: str,
    counts: dict[str, int],
    unanchored: list[dict[str, Any]] | None = None,
) -> str:
    unanchored = unanchored or []
    total = sum(counts.get(tier, 0) for tier in POSTABLE_SEVERITIES)
    if total == 0 and not unanchored:
        return f"{REVIEW_MARKER}\n{range_summary}를 리뷰했습니다. CRITICAL·HIGH·MEDIUM 지적은 없습니다."
    parts: list[str] = []
    if total > 0:
        breakdown = _format_tier_counts(counts)
        parts.append(f"{REVIEW_MARKER}\n{range_summary}를 리뷰했습니다. 인라인 지적 {total}건({breakdown})을 남겼습니다.")
    else:
        parts.append(
            f"{REVIEW_MARKER}\n{range_summary}를 리뷰했습니다. PR diff에 직접 매핑되지 않은 확인된 지적 {len(unanchored)}건을 본문에 기록합니다."
        )
    if unanchored:
        lines = ["\n**인라인 위치 미매칭 지적**"]
        for item in unanchored:
            lines.append(f"- `{item['path']}:{item['line']}` {item['body']}")
        parts.append("\n".join(lines))
    return "\n".join(parts)


def _format_comment_body(severity: str, body: str, *, strip_suggestion: bool = False) -> str:
    stripped = body.strip()
    if strip_suggestion:
        stripped = SUGGESTION_BLOCK_RE.sub("", stripped).strip()
    prefix = f"**[{severity}]**"
    if stripped.startswith(prefix):
        return stripped
    return f"{prefix} {stripped}"


def evaluate_verified_results(
    candidates_doc: dict[str, Any],
    verified_doc: Any,
    changed_lines: dict[str, dict[str, set[int]]] | None = None,
) -> tuple[list[dict[str, Any]], list[dict[str, Any]], list[dict[str, Any]]]:
    if not isinstance(verified_doc, dict) or not isinstance(verified_doc.get("results"), list):
        raise ValueError("verified.json must be an object containing a 'results' list")

    expected_ids = [c["id"] for c in candidates_doc["candidates"]]
    results_by_id: dict[str, dict[str, Any]] = {}

    for idx, item in enumerate(verified_doc["results"]):
        ctx = f"results[{idx}]"
        if not isinstance(item, dict):
            raise ValueError(f"{ctx}: must be an object")
        cid = _require_non_empty_str(item, "id", ctx)
        if cid in results_by_id:
            raise ValueError(f"{ctx}: duplicate result id '{cid}'")
        results_by_id[cid] = item

    missing = [cid for cid in expected_ids if cid not in results_by_id]
    if missing:
        raise ValueError(f"verified.json is missing candidate results: {', '.join(missing)}")

    kept_entries: list[tuple[int, dict[str, Any]]] = []
    unanchored_entries: list[dict[str, Any]] = []
    audit_rows: list[dict[str, Any]] = []
    seen_comments: set[tuple[str, str, int, str]] = set()

    for idx, cid in enumerate(expected_ids):
        item = results_by_id[cid]
        ctx = f"results[{cid}]"
        verdict = _require_non_empty_str(item, "verdict", ctx)
        if verdict not in {"confirmed", "rejected"}:
            raise ValueError(f"{ctx}: invalid verdict '{verdict}'")

        severity = _require_non_empty_str(item, "severity", ctx).upper()
        if severity not in SEVERITY_ORDER:
            raise ValueError(f"{ctx}: invalid severity '{severity}'")

        confidence = item.get("confidence")
        if isinstance(confidence, bool) or not isinstance(confidence, int) or not (0 <= confidence <= 100):
            raise ValueError(f"{ctx}: 'confidence' must be an integer 0..100")

        checklist = item.get("checklist")
        if not isinstance(checklist, dict):
            raise ValueError(f"{ctx}: 'checklist' must be an object")
        failed_checks = [k for k in CHECKLIST_KEYS if checklist.get(k) is not True]

        drop_reason = item.get("drop_reason")
        reason: str | None = None

        if verdict != "confirmed":
            reason = str(drop_reason or "rejected")
        elif severity == "LOW":
            reason = "severity_low"
        elif failed_checks:
            reason = f"checklist_failed({','.join(failed_checks)})"
        else:
            min_conf = 70 if severity == "CRITICAL" else 80
            if confidence < min_conf:
                reason = f"confidence_below_{min_conf}({confidence})"

        if reason is not None:
            audit_rows.append(
                {
                    "id": cid,
                    "verdict": verdict,
                    "severity": severity,
                    "confidence": confidence,
                    "status": "DROPPED",
                    "reason": reason,
                }
            )
            continue

        path = _normalize_path(_require_non_empty_str(item, "path", ctx))
        line = _require_positive_int(item, "line", ctx)
        comment_body = _require_non_empty_str(item, "comment_body", ctx)

        side = "RIGHT"
        snapped_note = "passed"
        if changed_lines is not None:
            snapped = snap_line_to_diff(changed_lines, path, line)
            if snapped is None:
                formatted_body = _format_comment_body(severity, comment_body, strip_suggestion=True)
                unanchored_entries.append(
                    {
                        "severity": severity,
                        "path": path,
                        "line": line,
                        "body": formatted_body,
                    }
                )
                audit_rows.append(
                    {
                        "id": cid,
                        "verdict": verdict,
                        "severity": severity,
                        "confidence": confidence,
                        "status": "BODY_ONLY",
                        "reason": "not_in_pr_diff",
                    }
                )
                continue
            side, target_line = snapped
            if side == "LEFT":
                snapped_note = f"left_side({line}->{target_line})" if target_line != line else "left_side"
            elif target_line != line:
                snapped_note = f"snapped({line}->{target_line})"
            line = target_line

        formatted_body = _format_comment_body(
            severity, comment_body, strip_suggestion=(side == "LEFT")
        )
        dedup_key = (path, side, line, formatted_body)
        if dedup_key in seen_comments:
            audit_rows.append(
                {
                    "id": cid,
                    "verdict": verdict,
                    "severity": severity,
                    "confidence": confidence,
                    "status": "DROPPED",
                    "reason": "duplicate_comment",
                }
            )
            continue
        seen_comments.add(dedup_key)

        kept_entries.append(
            (
                idx,
                {
                    "severity": severity,
                    "path": path,
                    "line": line,
                    "side": side,
                    "body": formatted_body,
                },
            )
        )
        audit_rows.append(
            {
                "id": cid,
                "verdict": verdict,
                "severity": severity,
                "confidence": confidence,
                "status": "KEPT",
                "reason": snapped_note,
            }
        )

    kept_entries.sort(
        key=lambda pair: (
            SEVERITY_ORDER[pair[1]["severity"]],
            pair[1]["path"],
            pair[1]["line"],
            pair[0],
        )
    )
    return [entry for _, entry in kept_entries], unanchored_entries, audit_rows


def _cmd_validate_candidates(args: argparse.Namespace) -> int:
    input_path = Path(args.input)
    raw = json.loads(input_path.read_text(encoding="utf-8"))
    normalized = validate_candidates_doc(raw, max_candidates=args.max_candidates)
    input_path.write_text(json.dumps(normalized, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    count = len(normalized["candidates"])
    need_verify = "true" if count > 0 else "false"
    print(f"candidates={count} need_verify={need_verify} summary_comment_id={normalized['summary_comment_id']}")

    if args.github_output:
        with Path(args.github_output).open("a", encoding="utf-8") as fh:
            fh.write(f"need_verify={need_verify}\n")
            fh.write(f"candidate_count={count}\n")
            fh.write(f"summary_comment_id={normalized['summary_comment_id']}\n")
    return 0


def _cmd_build_payloads(args: argparse.Namespace) -> int:
    candidates_raw = json.loads(Path(args.candidates).read_text(encoding="utf-8"))
    candidates_doc = validate_candidates_doc(
        candidates_raw, max_candidates=max(10, len(candidates_raw.get("candidates", [])))
    )

    kept: list[dict[str, Any]] = []
    unanchored: list[dict[str, Any]] = []
    if args.mode == "empty":
        if candidates_doc["candidates"]:
            raise ValueError("--mode empty requires candidates.json to have 0 candidates")
    elif args.mode == "verified":
        if not args.verified:
            raise ValueError("--verified is required when --mode verified")
        verified_raw = json.loads(Path(args.verified).read_text(encoding="utf-8"))
        changed_lines = None
        if args.snap_diff:
            repo_dir = Path(args.repo_dir)
            range_lines = _load_diff_changed_lines(args.range, repo_dir)
            if args.pr_range and args.pr_range != args.range:
                pr_lines = _load_diff_changed_lines(args.pr_range, repo_dir)
                changed_lines = intersect_diff_lines(range_lines, pr_lines)
            else:
                changed_lines = range_lines
        kept, unanchored, audit_rows = evaluate_verified_results(
            candidates_doc, verified_raw, changed_lines
        )
        print("id | verdict | severity | confidence | status | reason")
        for row in audit_rows:
            print(
                f"{row['id']} | {row['verdict']} | {row['severity']} | "
                f"{row['confidence']} | {row['status']} | {row['reason']}"
            )
    else:
        raise ValueError(f"unsupported mode: {args.mode}")

    counts = {tier: 0 for tier in POSTABLE_SEVERITIES}
    comments: list[dict[str, Any]] = []
    for entry in kept:
        counts[entry["severity"]] += 1
        comments.append(
            {
                "path": entry["path"],
                "line": entry["line"],
                "side": entry["side"],
                "body": entry["body"],
            }
        )

    review_payload: dict[str, Any] = {
        "commit_id": args.commit_sha,
        "event": "COMMENT",
        "body": _build_review_body(candidates_doc["range_summary"], counts, unanchored),
    }
    if comments:
        review_payload["comments"] = comments

    summary_payload = {
        "body": _build_summary_body(
            candidates_doc["summary_markdown"], counts, unanchored_count=len(unanchored)
        ),
    }

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    (out_dir / "review-payload.json").write_text(
        json.dumps(review_payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    (out_dir / "summary-payload.json").write_text(
        json.dumps(summary_payload, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(f"wrote payloads to {out_dir} (comments={len(comments)}, unanchored={len(unanchored)})")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="PR review pipeline helper")
    sub = parser.add_subparsers(dest="command", required=True)

    p_val = sub.add_parser("validate-candidates")
    p_val.add_argument("--input", required=True)
    p_val.add_argument("--max-candidates", type=int, default=10)
    p_val.add_argument("--github-output", default=None)

    p_build = sub.add_parser("build-payloads")
    p_build.add_argument("--mode", choices=("empty", "verified"), required=True)
    p_build.add_argument("--candidates", required=True)
    p_build.add_argument("--verified", default=None)
    p_build.add_argument("--commit-sha", required=True)
    p_build.add_argument("--range", required=True)
    p_build.add_argument("--pr-range", default=None)
    p_build.add_argument("--out-dir", required=True)
    p_build.add_argument("--repo-dir", default=".")
    p_build.add_argument("--snap-diff", action="store_true")

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "validate-candidates":
            return _cmd_validate_candidates(args)
        if args.command == "build-payloads":
            return _cmd_build_payloads(args)
        return 2
    except (ValueError, KeyError, json.JSONDecodeError, OSError, subprocess.CalledProcessError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
