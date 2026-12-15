import io
import json
import subprocess
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

import review_pipeline as rp  # noqa: E402


def make_candidate(
    cid: str = "C1",
    *,
    category: str = "bug",
    severity: str = "HIGH",
    path: str = "backend/src/Foo.java",
    line: int = 42,
    title: str = "Null pointer on empty input",
    description: str = "foo can be null here.",
    rule_quote=None,
    trigger_condition: str = "when list is empty",
    suggestion=None,
):
    return {
        "id": cid,
        "category": category,
        "severity": severity,
        "path": path,
        "line": line,
        "title": title,
        "description": description,
        "evidence": {
            "files_checked": [path],
            "rule_quote": rule_quote,
            "trigger_condition": trigger_condition,
        },
        "suggestion": suggestion,
    }


def make_candidates_doc(
    candidates,
    *,
    summary_markdown="## 변경 요약\n\n핵심 변경 설명입니다.",
    checked_points=None,
):
    doc = {
        "summary_comment_id": "7674216797",
        "range_summary": "`origin/main...a1b2c3d` 범위(테스트 변경)",
        "summary_markdown": summary_markdown,
        "candidates": candidates,
    }
    if checked_points is not None:
        doc["checked_points"] = checked_points
    return doc


def make_verified_item(
    cid: str = "C1",
    *,
    verdict: str = "confirmed",
    severity: str = "HIGH",
    confidence: int = 85,
    checklist=None,
    drop_reason=None,
    path: str = "backend/src/Foo.java",
    line: int = 42,
    title=None,
    comment_body: str = "빈 입력에서 NPE가 발생합니다.",
    agent_prompt=None,
):
    default_checklist = {
        "in_diff": True,
        "verified_in_code": True,
        "not_preexisting": True,
        "not_linter": True,
        "rule_scoped": True,
    }
    if checklist:
        default_checklist.update(checklist)
    item = {
        "id": cid,
        "verdict": verdict,
        "severity": severity,
        "confidence": confidence,
        "checklist": default_checklist,
        "drop_reason": drop_reason,
        "path": path,
        "line": line,
        "comment_body": comment_body,
    }
    if title is not None:
        item["title"] = title
    if agent_prompt is not None:
        item["agent_prompt"] = agent_prompt
    return item


class ValidateCandidatesTest(unittest.TestCase):
    def test_empty_candidates_sets_need_verify_false(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cand_path = p / "candidates.json"
            out_path = p / "github_output.txt"
            cand_path.write_text(json.dumps(make_candidates_doc([])), encoding="utf-8")

            code = rp.main(
                [
                    "validate-candidates",
                    "--input",
                    str(cand_path),
                    "--max-candidates",
                    "10",
                    "--github-output",
                    str(out_path),
                ]
            )
            self.assertEqual(code, 0)
            outputs = dict(
                line.split("=", 1) for line in out_path.read_text(encoding="utf-8").splitlines()
            )
            self.assertEqual(outputs["need_verify"], "false")
            self.assertEqual(outputs["candidate_count"], "0")
            self.assertEqual(outputs["summary_comment_id"], "7674216797")

    def test_deduplicates_and_caps_by_severity_priority(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cand_path = p / "candidates.json"
            out_path = p / "github_output.txt"
            cands = [
                make_candidate("C1", severity="MEDIUM", line=10, title="Dup"),
                make_candidate("C2", severity="MEDIUM", line=10, title="Dup"),
                make_candidate("C3", severity="LOW", line=11, title="Low issue"),
                make_candidate("C4", severity="CRITICAL", line=12, title="Crit issue"),
                make_candidate("C5", severity="HIGH", line=13, title="High issue"),
            ]
            cand_path.write_text(json.dumps(make_candidates_doc(cands)), encoding="utf-8")

            code = rp.main(
                [
                    "validate-candidates",
                    "--input",
                    str(cand_path),
                    "--max-candidates",
                    "3",
                    "--github-output",
                    str(out_path),
                ]
            )
            self.assertEqual(code, 0)
            outputs = dict(
                line.split("=", 1) for line in out_path.read_text(encoding="utf-8").splitlines()
            )
            self.assertEqual(outputs["need_verify"], "true")
            self.assertEqual(outputs["candidate_count"], "3")

            saved = json.loads(cand_path.read_text(encoding="utf-8"))
            ids = [c["id"] for c in saved["candidates"]]
            self.assertEqual(ids, ["C4", "C5", "C1"])

    def test_accepts_error_category_and_labels_it(self):
        with tempfile.TemporaryDirectory() as tmp:
            f = Path(tmp) / "error.json"
            f.write_text(
                json.dumps(make_candidates_doc([make_candidate("C1", category="error")])),
                encoding="utf-8",
            )
            self.assertEqual(rp.main(["validate-candidates", "--input", str(f)]), 0)
        body = rp._format_comment_body("MEDIUM", "예외를 삼킵니다.", category="error", title="실패를 성공으로 반환")
        self.assertIn("🟡 **MEDIUM** · 예외 처리 — **실패를 성공으로 반환**", body)

    def test_rejects_unknown_category(self):
        with tempfile.TemporaryDirectory() as tmp:
            f = Path(tmp) / "unknown.json"
            f.write_text(
                json.dumps(make_candidates_doc([make_candidate("C1", category="style")])),
                encoding="utf-8",
            )
            self.assertNotEqual(rp.main(["validate-candidates", "--input", str(f)]), 0)

    def test_rejects_missing_evidence_or_rule_quote(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            bad1 = make_candidates_doc([make_candidate("C1", trigger_condition="")])
            f1 = p / "bad1.json"
            f1.write_text(json.dumps(bad1), encoding="utf-8")
            self.assertNotEqual(
                rp.main(["validate-candidates", "--input", str(f1)]),
                0,
            )

            bad2 = make_candidates_doc(
                [make_candidate("C1", category="rule", rule_quote=None)]
            )
            f2 = p / "bad2.json"
            f2.write_text(json.dumps(bad2), encoding="utf-8")
            self.assertNotEqual(
                rp.main(["validate-candidates", "--input", str(f2)]),
                0,
            )

    def test_rejects_non_numeric_summary_comment_id_and_duplicate_candidate_ids(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            for bad_id in ("new", "abc", "123\ninjected=true", "0"):
                doc = make_candidates_doc([])
                doc["summary_comment_id"] = bad_id
                f = p / f"bad_id_{abs(hash(bad_id))}.json"
                f.write_text(json.dumps(doc), encoding="utf-8")
                self.assertNotEqual(
                    rp.main(["validate-candidates", "--input", str(f)]),
                    0,
                    f"should reject summary_comment_id={bad_id!r}",
                )

            dup_doc = make_candidates_doc(
                [
                    make_candidate("C1", line=10, title="First"),
                    make_candidate("C1", line=20, title="Second"),
                ]
            )
            f_dup = p / "dup_id.json"
            f_dup.write_text(json.dumps(dup_doc), encoding="utf-8")
            self.assertNotEqual(
                rp.main(["validate-candidates", "--input", str(f_dup)]),
                0,
            )

    def test_normalizes_leading_dot_slash_in_paths(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cand_path = p / "candidates.json"
            cand_path.write_text(
                json.dumps(make_candidates_doc([make_candidate("C1", path="./backend/src/Foo.java")])),
                encoding="utf-8",
            )
            self.assertEqual(rp.main(["validate-candidates", "--input", str(cand_path)]), 0)
            saved = json.loads(cand_path.read_text(encoding="utf-8"))
            self.assertEqual(saved["candidates"][0]["path"], "backend/src/Foo.java")

    def test_validates_and_caps_checked_points(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cand_path = p / "candidates.json"
            points = [
                "  **API 계약**: 일치 확인  ",
                "**API 계약**: 일치 확인",
                "",
                "**보안**: 토큰 검증 확인",
                "**성능**: N+1 없음",
                "**CI**: 배선 확인",
                "**영역 경계**: 준수",
                "**초과 항목**: 잘려야 함",
            ]
            cand_path.write_text(
                json.dumps(make_candidates_doc([], checked_points=points)),
                encoding="utf-8",
            )
            self.assertEqual(rp.main(["validate-candidates", "--input", str(cand_path)]), 0)
            saved = json.loads(cand_path.read_text(encoding="utf-8"))
            self.assertEqual(len(saved["checked_points"]), 5)
            self.assertEqual(saved["checked_points"][0], "**API 계약**: 일치 확인")
            self.assertNotIn("**초과 항목**: 잘려야 함", saved["checked_points"])

            bad_path = p / "bad_checked.json"
            bad_doc = make_candidates_doc([])
            bad_doc["checked_points"] = "not-a-list"
            bad_path.write_text(json.dumps(bad_doc), encoding="utf-8")
            self.assertNotEqual(rp.main(["validate-candidates", "--input", str(bad_path)]), 0)


class BuildPayloadsTest(unittest.TestCase):
    def test_empty_mode_generates_zero_issue_review_and_summary(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cand_path = p / "candidates.json"
            cand_path.write_text(
                json.dumps(make_candidates_doc([])),
                encoding="utf-8",
            )
            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "empty",
                    "--candidates",
                    str(cand_path),
                    "--commit-sha",
                    "1234567890abcdef1234567890abcdef12345678",
                    "--range",
                    "origin/main...1234567",
                    "--out-dir",
                    str(p),
                ]
            )
            self.assertEqual(code, 0)

            review = json.loads((p / "review-payload.json").read_text(encoding="utf-8"))
            self.assertEqual(review["commit_id"], "1234567890abcdef1234567890abcdef12345678")
            self.assertEqual(review["event"], "COMMENT")
            self.assertTrue(review["body"].startswith("<!-- claude-review -->\n"))
            self.assertNotIn("comments", review)

            summary = json.loads((p / "summary-payload.json").read_text(encoding="utf-8"))
            self.assertTrue(summary["body"].startswith("<!-- claude-review-summary -->\n"))
            self.assertIn("## 변경 요약", summary["body"])
            self.assertIn("열린 CRITICAL·HIGH·MEDIUM 스레드는 없습니다", summary["body"])

    def test_verified_mode_filters_by_checklist_tier_and_confidence(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cands = [
                make_candidate("C1", severity="HIGH", line=10),
                make_candidate("C2", severity="MEDIUM", line=20),
                make_candidate("C3", severity="CRITICAL", line=30),
                make_candidate("C4", severity="CRITICAL", line=40),
                make_candidate("C5", severity="LOW", line=50),
                make_candidate("C6", severity="HIGH", line=60),
                make_candidate("C7", severity="HIGH", line=70),
            ]
            cand_path = p / "candidates.json"
            cand_path.write_text(json.dumps(make_candidates_doc(cands)), encoding="utf-8")

            verified = {
                "results": [
                    make_verified_item(
                        "C1",
                        severity="HIGH",
                        confidence=80,
                        line=10,
                        comment_body="NPE 발생\n```suggestion\n# guard comment\nif (x != null) {}\n```",
                    ),
                    make_verified_item("C2", severity="MEDIUM", confidence=79, line=20),
                    make_verified_item(
                        "C3",
                        severity="CRITICAL",
                        confidence=72,
                        line=30,
                        comment_body="**[CRITICAL]** SQL 인젝션 위험",
                    ),
                    make_verified_item("C4", severity="CRITICAL", confidence=69, line=40),
                    make_verified_item("C5", severity="LOW", confidence=95, line=50),
                    make_verified_item(
                        "C6",
                        severity="HIGH",
                        confidence=95,
                        line=60,
                        checklist={"not_preexisting": False},
                        drop_reason="pre-existing",
                    ),
                    make_verified_item(
                        "C7",
                        verdict="rejected",
                        severity="HIGH",
                        confidence=95,
                        line=70,
                        drop_reason="false positive",
                    ),
                ]
            }
            ver_path = p / "verified.json"
            ver_path.write_text(json.dumps(verified), encoding="utf-8")

            buf = io.StringIO()
            with redirect_stdout(buf):
                code = rp.main(
                    [
                        "build-payloads",
                        "--mode",
                        "verified",
                        "--candidates",
                        str(cand_path),
                        "--verified",
                        str(ver_path),
                        "--commit-sha",
                        "abcdefabcdefabcdefabcdefabcdefabcdefabcd",
                        "--range",
                        "origin/main...abcdefa",
                        "--out-dir",
                        str(p),
                    ]
                )
            self.assertEqual(code, 0)
            audit_log = buf.getvalue()
            self.assertIn("C1", audit_log)
            self.assertIn("KEPT", audit_log)
            self.assertIn("DROPPED", audit_log)

            review = json.loads((p / "review-payload.json").read_text(encoding="utf-8"))
            self.assertEqual(len(review["comments"]), 2)
            # Sorted CRITICAL first, then HIGH; legacy **[CRITICAL]** stripped cleanly
            self.assertEqual(review["comments"][0]["line"], 30)
            self.assertEqual(
                review["comments"][0]["body"],
                "🔴 **CRITICAL** · 버그 — **Null pointer on empty input**\n\nSQL 인젝션 위험",
            )
            self.assertEqual(review["comments"][1]["line"], 10)
            self.assertTrue(
                review["comments"][1]["body"].startswith(
                    "🟠 **HIGH** · 버그 — **Null pointer on empty input**\n\n"
                )
            )
            self.assertIn("# guard comment", review["comments"][1]["body"])
            self.assertIn("### 🔴 인라인 지적 2건 (CRITICAL 1건, HIGH 1건)", review["body"])
            self.assertIn("| 등급 | 위치 | 요약 |", review["body"])
            self.assertIn("<details>\n<summary>교차 검증 상세 (후보 7건 · 반영 2건 · 기각 5건)</summary>", review["body"])

            summary = json.loads((p / "summary-payload.json").read_text(encoding="utf-8"))
            self.assertIn("---\n🔴 **리뷰 결과** (`abcdefa`):", summary["body"])
            self.assertIn("CRITICAL 1건", summary["body"])
            self.assertIn("HIGH 1건", summary["body"])

    def test_verified_mode_all_rejected_posts_zero_issue_review(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = Path(tmp)
            cand_path = p / "candidates.json"
            cand_path.write_text(
                json.dumps(make_candidates_doc([make_candidate("C1")])),
                encoding="utf-8",
            )
            ver_path = p / "verified.json"
            ver_path.write_text(
                json.dumps(
                    {
                        "results": [
                            make_verified_item("C1", verdict="rejected", drop_reason="not a bug")
                        ]
                    }
                ),
                encoding="utf-8",
            )
            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "verified",
                    "--candidates",
                    str(cand_path),
                    "--verified",
                    str(ver_path),
                    "--commit-sha",
                    "1111111111111111111111111111111111111111",
                    "--range",
                    "origin/main...1111111",
                    "--out-dir",
                    str(p),
                ]
            )
            self.assertEqual(code, 0)
            review = json.loads((p / "review-payload.json").read_text(encoding="utf-8"))
            self.assertNotIn("comments", review)
            summary = json.loads((p / "summary-payload.json").read_text(encoding="utf-8"))
            self.assertIn("열린 CRITICAL·HIGH·MEDIUM 스레드는 없습니다", summary["body"])

    def test_diff_line_snapping_and_deleted_file_handling(self):
        diff_text = (
            "diff --git a/src/App.tsx b/src/App.tsx\n"
            "--- a/src/App.tsx\n"
            "+++ b/src/App.tsx\n"
            "@@ -10,0 +11,3 @@\n"
            "+line11\n"
            "+++ counter;\n"
            "+line13\n"
            "@@ -40,1 +43 @@\n"
            "-old\n"
            "+new43\n"
            "diff --git a/src/Guard.java b/src/Guard.java\n"
            "--- a/src/Guard.java\n"
            "+++ b/src/Guard.java\n"
            "@@ -20,2 +19,0 @@\n"
            "-if (!isAdmin) return;\n"
            "-checkAuth();\n"
            "diff --git a/src/Removed.tsx b/src/Removed.tsx\n"
            "--- a/src/Removed.tsx\n"
            "+++ /dev/null\n"
            "@@ -1,3 +0,0 @@\n"
            "-gone1\n"
            "-gone2\n"
            "-gone3\n"
        )
        changed = rp.parse_diff_changed_lines(diff_text)
        # Added line "++ counter;" rendered as "+++ counter;" must NOT corrupt path tracking
        self.assertEqual(changed["src/App.tsx"]["right"], {11, 12, 13, 43})
        self.assertEqual(changed["src/Guard.java"]["right"], set())
        self.assertEqual(changed["src/Guard.java"]["left"], {20, 21})
        self.assertEqual(changed["src/Removed.tsx"]["left"], {1, 2, 3})

        self.assertEqual(rp.snap_line_to_diff(changed, "src/App.tsx", 12), ("RIGHT", 12))
        self.assertEqual(rp.snap_line_to_diff(changed, "src/App.tsx", 100), ("RIGHT", 43))
        self.assertEqual(rp.snap_line_to_diff(changed, "src/Guard.java", 20), ("LEFT", 20))
        self.assertEqual(rp.snap_line_to_diff(changed, "src/Removed.tsx", 2), ("LEFT", 2))

    def test_pure_deletion_hunk_posts_left_side_comment_and_strips_suggestion(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            subprocess.run(["git", "init", "-q", "-b", "main"], cwd=repo, check=True)
            f = repo / "auth.py"
            f.write_text("def handle(u):\n    if not u:\n        raise ValueError()\n    return u\n", encoding="utf-8")
            subprocess.run(["git", "add", "."], cwd=repo, check=True)
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init"],
                cwd=repo,
                check=True,
            )
            subprocess.run(["git", "checkout", "-q", "-b", "feat"], cwd=repo, check=True)
            f.write_text("def handle(u):\n    return u\n", encoding="utf-8")
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-am", "drop guard"],
                cwd=repo,
                check=True,
            )
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

            cand_path = repo / "candidates.json"
            cand_path.write_text(
                json.dumps(make_candidates_doc([make_candidate("C1", severity="CRITICAL", path="auth.py", line=2)])),
                encoding="utf-8",
            )
            ver_path = repo / "verified.json"
            ver_path.write_text(
                json.dumps(
                    {
                        "results": [
                            make_verified_item(
                                "C1",
                                severity="CRITICAL",
                                confidence=95,
                                path="auth.py",
                                line=2,
                                comment_body="인증 가드가 삭제됐습니다.\n```suggestion\n    if not u:\n        raise ValueError()\n```",
                            )
                        ]
                    }
                ),
                encoding="utf-8",
            )
            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "verified",
                    "--candidates",
                    str(cand_path),
                    "--verified",
                    str(ver_path),
                    "--commit-sha",
                    head_sha,
                    "--range",
                    "HEAD~1..HEAD",
                    "--pr-range",
                    "main...HEAD",
                    "--out-dir",
                    str(repo),
                    "--repo-dir",
                    str(repo),
                    "--snap-diff",
                ]
            )
            self.assertEqual(code, 0)
            review = json.loads((repo / "review-payload.json").read_text(encoding="utf-8"))
            self.assertEqual(len(review["comments"]), 1)
            self.assertEqual(review["comments"][0]["side"], "LEFT")
            self.assertEqual(review["comments"][0]["line"], 2)
            self.assertNotIn("```suggestion", review["comments"][0]["body"])
            self.assertNotIn("지적은 없습니다", review["body"])

    def test_incremental_range_intersected_with_pr_range_and_non_ascii_filename(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            subprocess.run(["git", "init", "-q", "-b", "main"], cwd=repo, check=True)
            f_rev = repo / "reverted.py"
            f_kr = repo / "문서.txt"
            f_rev.write_text("orig = 1\n", encoding="utf-8")
            f_kr.write_text("첫줄\n", encoding="utf-8")
            subprocess.run(["git", "add", "."], cwd=repo, check=True)
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init"],
                cwd=repo,
                check=True,
            )
            subprocess.run(["git", "checkout", "-q", "-b", "feat"], cwd=repo, check=True)
            # Commit 1: edit reverted.py
            f_rev.write_text("changed = 2\n", encoding="utf-8")
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-am", "c1"],
                cwd=repo,
                check=True,
            )
            prev_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()
            # Commit 2: revert reverted.py back to main AND edit non-ASCII file
            f_rev.write_text("orig = 1\n", encoding="utf-8")
            f_kr.write_text("첫줄\n둘째줄\n", encoding="utf-8")
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-am", "c2"],
                cwd=repo,
                check=True,
            )
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

            cand_path = repo / "candidates.json"
            cand_path.write_text(
                json.dumps(
                    make_candidates_doc(
                        [
                            make_candidate("C1", path="reverted.py", line=1),
                            make_candidate("C2", path="./문서.txt", line=2),
                        ]
                    )
                ),
                encoding="utf-8",
            )
            ver_path = repo / "verified.json"
            ver_path.write_text(
                json.dumps(
                    {
                        "results": [
                            make_verified_item("C1", path="reverted.py", line=1, comment_body="되돌린 파일 지적"),
                            make_verified_item("C2", path="./문서.txt", line=2, comment_body="한글 파일 지적"),
                        ]
                    }
                ),
                encoding="utf-8",
            )
            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "verified",
                    "--candidates",
                    str(cand_path),
                    "--verified",
                    str(ver_path),
                    "--commit-sha",
                    head_sha,
                    "--range",
                    f"{prev_sha}..{head_sha}",
                    "--pr-range",
                    f"main...{head_sha}",
                    "--out-dir",
                    str(repo),
                    "--repo-dir",
                    str(repo),
                    "--snap-diff",
                ]
            )
            self.assertEqual(code, 0)
            review = json.loads((repo / "review-payload.json").read_text(encoding="utf-8"))
            # C1 is not in PR diff (reverted back to main) -> NOT posted as 422-triggering inline comment,
            # but surfaced in review body; C2 (non-ASCII path) IS posted inline on line 2.
            self.assertEqual(len(review["comments"]), 1)
            self.assertEqual(review["comments"][0]["path"], "문서.txt")
            self.assertEqual(review["comments"][0]["line"], 2)
            self.assertIn("되돌린 파일 지적", review["body"])

    def test_snap_diff_end_to_end_in_real_git_repo(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            subprocess.run(["git", "init", "-q", "-b", "main"], cwd=repo, check=True)
            f = repo / "app.py"
            f.write_text("a = 1\nb = 2\nc = 3\n", encoding="utf-8")
            subprocess.run(["git", "add", "."], cwd=repo, check=True)
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init"],
                cwd=repo,
                check=True,
            )
            f.write_text("a = 1\nb = 2\nc = 3\nd = 4\ne = 5\n", encoding="utf-8")
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-am", "add"],
                cwd=repo,
                check=True,
            )
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

            cand_path = repo / "candidates.json"
            cand_path.write_text(
                json.dumps(make_candidates_doc([make_candidate("C1", path="app.py", line=99)])),
                encoding="utf-8",
            )
            ver_path = repo / "verified.json"
            ver_path.write_text(
                json.dumps({"results": [make_verified_item("C1", path="app.py", line=99)]}),
                encoding="utf-8",
            )
            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "verified",
                    "--candidates",
                    str(cand_path),
                    "--verified",
                    str(ver_path),
                    "--commit-sha",
                    head_sha,
                    "--range",
                    "HEAD~1..HEAD",
                    "--out-dir",
                    str(repo),
                    "--repo-dir",
                    str(repo),
                    "--snap-diff",
                ]
            )
            self.assertEqual(code, 0)
            review = json.loads((repo / "review-payload.json").read_text(encoding="utf-8"))
            self.assertEqual(len(review["comments"]), 1)
            self.assertEqual(review["comments"][0]["line"], 5)

    def test_inline_agent_prompt_dynamic_fence_and_readable_review_sections(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            subprocess.run(["git", "init", "-q", "-b", "main"], cwd=repo, check=True)
            (repo / "backend").mkdir()
            (repo / "frontend").mkdir()
            (repo / "backend" / "Test.java").write_text("class Test {}\n", encoding="utf-8")
            (repo / "frontend" / "Test.java").write_text("// dummy\n", encoding="utf-8")
            subprocess.run(["git", "add", "."], cwd=repo, check=True)
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init"],
                cwd=repo,
                check=True,
            )
            (repo / "backend" / "Test.java").write_text("class Test {\n  void a() {}\n}\n", encoding="utf-8")
            (repo / "frontend" / "Test.java").write_text("// updated\n// line2\n", encoding="utf-8")
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-am", "edit"],
                cwd=repo,
                check=True,
            )
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

            cands = [
                make_candidate(
                    "C1",
                    category="rule",
                    severity="MEDIUM",
                    path="backend/Test.java",
                    line=2,
                    title="테스트 given/when/then 누락",
                    rule_quote="given-when-then",
                ),
                make_candidate(
                    "C2",
                    category="security",
                    severity="HIGH",
                    path="frontend/Test.java",
                    line=2,
                    title="검증 | 파이프 포함 제목",
                ),
            ]
            cand_path = repo / "candidates.json"
            cand_path.write_text(
                json.dumps(
                    make_candidates_doc(
                        cands,
                        checked_points=["**API 계약**: 스키마 일치 확인", "**영역 경계**: 이상 없음"],
                    )
                ),
                encoding="utf-8",
            )
            prompt_with_backticks = (
                "Verify this finding against the current code before editing.\n"
                "In `backend/Test.java` around line 2, wrap the block:\n"
                "```java\n//given\n```"
            )
            ver_path = repo / "verified.json"
            ver_path.write_text(
                json.dumps(
                    {
                        "results": [
                            make_verified_item(
                                "C1",
                                severity="MEDIUM",
                                confidence=90,
                                path="backend/Test.java",
                                line=2,
                                title="테스트 메서드에 given/when/then 주석 누락",
                                comment_body="> `backend/docs/test/structure.md`: given-when-then 필수\n\n**수정 방향**: 주석을 추가하세요.",
                                agent_prompt=prompt_with_backticks,
                            ),
                            make_verified_item(
                                "C2",
                                severity="HIGH",
                                confidence=88,
                                path="frontend/Test.java",
                                line=2,
                                comment_body="보안 검사가 빠져 있습니다.",
                                agent_prompt="Verify and add the missing validation in `frontend/Test.java` line 2.",
                            ),
                        ]
                    }
                ),
                encoding="utf-8",
            )

            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "verified",
                    "--candidates",
                    str(cand_path),
                    "--verified",
                    str(ver_path),
                    "--commit-sha",
                    head_sha,
                    "--range",
                    "HEAD~1..HEAD",
                    "--out-dir",
                    str(repo),
                    "--repo-dir",
                    str(repo),
                    "--snap-diff",
                ]
            )
            self.assertEqual(code, 0)
            review = json.loads((repo / "review-payload.json").read_text(encoding="utf-8"))

            # Diff stat, checked points, escaped pipe, and disambiguated duplicate basenames in table
            self.assertIn("`backend` 1파일, `frontend` 1파일 (+5 / -2)", review["body"])
            self.assertIn("**점검한 항목**\n- **API 계약**: 스키마 일치 확인\n- **영역 경계**: 이상 없음", review["body"])
            self.assertIn("| 🟠 HIGH | `frontend/Test.java:2` | 검증 \\| 파이프 포함 제목 |", review["body"])
            self.assertIn("| 🟡 MEDIUM | `backend/Test.java:2` | 테스트 메서드에 given/when/then 주석 누락 |", review["body"])

            # Inline comment 0 (HIGH security) has standard ```text fence in collapsed <details>
            c_high = review["comments"][0]["body"]
            self.assertTrue(c_high.startswith("🟠 **HIGH** · 보안 — **검증 | 파이프 포함 제목**\n\n"))
            self.assertIn("<details>\n<summary>🤖 Prompt for AI Agents</summary>\n\n```text\n", c_high)

            # Inline comment 1 (MEDIUM rule) uses dynamic 4-backtick fence because prompt contains ```
            c_med = review["comments"][1]["body"]
            self.assertTrue(c_med.startswith("🟡 **MEDIUM** · 규칙 — **테스트 메서드에 given/when/then 주석 누락**\n\n"))
            self.assertIn("<details>\n<summary>🤖 Prompt for AI Agents</summary>\n\n````text\n", c_med)
            self.assertIn("\n````\n\n</details>", c_med)

    def test_empty_mode_renders_diff_stat_and_checked_points(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            subprocess.run(["git", "init", "-q", "-b", "main"], cwd=repo, check=True)
            (repo / "deploy").mkdir()
            (repo / "deploy" / "deploy.sh").write_text("echo 1\n", encoding="utf-8")
            subprocess.run(["git", "add", "."], cwd=repo, check=True)
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init"],
                cwd=repo,
                check=True,
            )
            (repo / "deploy" / "deploy.sh").write_text("echo 1\necho 2\n", encoding="utf-8")
            subprocess.run(
                ["git", "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-am", "update"],
                cwd=repo,
                check=True,
            )
            head_sha = subprocess.check_output(["git", "rev-parse", "HEAD"], cwd=repo, text=True).strip()

            cand_path = repo / "candidates.json"
            cand_path.write_text(
                json.dumps(make_candidates_doc([], checked_points=["**배포 안전성**: 웹훅 실패 시 롤백 중단 없음 확인"])),
                encoding="utf-8",
            )
            code = rp.main(
                [
                    "build-payloads",
                    "--mode",
                    "empty",
                    "--candidates",
                    str(cand_path),
                    "--commit-sha",
                    head_sha,
                    "--range",
                    "HEAD~1..HEAD",
                    "--out-dir",
                    str(repo),
                    "--repo-dir",
                    str(repo),
                ]
            )
            self.assertEqual(code, 0)
            review = json.loads((repo / "review-payload.json").read_text(encoding="utf-8"))
            self.assertIn("### ✅ 발견된 지적 없음", review["body"])
            self.assertIn("`deploy` 1파일 (+1 / -0)", review["body"])
            self.assertIn("**점검한 항목**\n- **배포 안전성**: 웹훅 실패 시 롤백 중단 없음 확인", review["body"])
            self.assertNotIn("교차 검증 상세", review["body"])


if __name__ == "__main__":
    unittest.main()
