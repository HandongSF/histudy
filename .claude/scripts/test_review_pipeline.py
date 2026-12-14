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


def make_candidates_doc(candidates, *, summary_markdown="## 변경 요약\n\n핵심 변경 설명입니다."):
    return {
        "summary_comment_id": "7674216797",
        "range_summary": "`origin/main...a1b2c3d` 범위(테스트 변경)",
        "summary_markdown": summary_markdown,
        "candidates": candidates,
    }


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
    comment_body: str = "빈 입력에서 NPE가 발생합니다.",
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
    return {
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
            # Sorted CRITICAL first, then HIGH; no double **[CRITICAL]** prefix
            self.assertEqual(review["comments"][0]["line"], 30)
            self.assertEqual(review["comments"][0]["body"], "**[CRITICAL]** SQL 인젝션 위험")
            self.assertEqual(review["comments"][1]["line"], 10)
            self.assertTrue(review["comments"][1]["body"].startswith("**[HIGH]** "))
            self.assertIn("# guard comment", review["comments"][1]["body"])

            summary = json.loads((p / "summary-payload.json").read_text(encoding="utf-8"))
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


if __name__ == "__main__":
    unittest.main()
