---
name: pr-review-verify
description: 리뷰 워크플로(claude-code-review.yml) 2단계 독립 세션에서 후보 지적을 교차 검증하고 최종 PR 리뷰와 요약을 게시합니다.
allowed-tools: Bash(git diff:*), Bash(git log:*), Bash(git show:*), Bash(gh pr view:*), Bash(gh pr diff:*), Bash(gh api repos/*/pulls/*/reviews:*), Bash(gh api repos/*/issues/*/comments:*), Bash(gh api -X PATCH repos/*/issues/comments/*), Bash(gh api --method PATCH repos/*/issues/comments/*), Bash(python3 .claude/scripts/review_pipeline.py:*), Edit(./.review-context/**), Agent
disable-model-invocation: true
---

<!--
Step 2 of HIStudy's 2-step PR review pipeline (adapted from anthropics/claude-plugins-official,
plugins/code-review, Step 5 independent cross-validation).
- Runs in a completely fresh Claude session with no Step 1 history to eliminate confirmation bias.
- Validates every candidate against actual code/rules using parallel validation subagents.
- Writes full verification results to .review-context/verified.json and lets review_pipeline.py
  deterministically filter (checklist + tier + confidence) and build --input JSON payloads.
-->

Independently cross-validate candidate review issues from Step 1 and post the final PR review and summary.

Arguments: $ARGUMENTS

The arguments are, in order: `REPO PR HEAD_SHA RANGE PR_RANGE SUMMARY_COMMENT_ID CANDIDATES_PATH`. The PR branch is checked out in the current directory.

**Agent assumptions (applies to all agents and subagents):**
- All tools are functional and will work without error. Do not test tools or make exploratory calls. Make sure this is clear to every subagent that is launched.
- Only call a tool if it is required to complete the task. Every tool call should have a clear purpose.
- The change under review is `git diff RANGE`. Code outside `RANGE` is pre-existing.
- **Never edit or create any tracked repository file.** Only write under `.review-context/`.
- **CLI call rules (strict):** Run each `gh` and `python3` command on a **single line** (never wrap with `\`) in its own standalone Bash call — never chain with `&&` or `;`, and never use command substitution (`$(...)` or backticks) inside arguments. Always post via `--input <json-file>`.

Follow these steps precisely:

1. Read `CANDIDATES_PATH` (using `Read`) and run `gh pr view PR --repo REPO --json title,body` in its own Bash call to obtain the PR title and author intent.

2. **REQUIRED — launch parallel validation subagents for every candidate** in `candidates` (do not skip validation, even for a single candidate). Use `opus` subagents for `bug`, `logic`, `security`, and `error` candidates, and `sonnet` subagents for `rule` candidates.

   Give each validation subagent:
   - The PR title and description
   - `RANGE` and `HEAD_SHA`
   - One candidate object (including its `evidence`)

   Each validation subagent must act as a skeptical, adversarial verifier: start from `evidence`, read the actual code, `git diff RANGE`, and scoped rule files (`AGENTS.md`, area `AGENTS.md`, `.claude/skills/review/SKILL.md`), and verify every item on this checklist:
   - `in_diff`: the defective code was added or changed in `RANGE`
   - `verified_in_code`: confirmed directly against actual code/rules, not speculation
   - `not_preexisting`: not a pre-existing issue outside `RANGE`
   - `not_linter`: not something a linter or formatter catches (compile/type errors count as real bugs, so `not_linter: true` for them)
   - `rule_scoped`: for `rule` candidates, the rule applies to that file's directory/parents (or `.claude/skills/review/SKILL.md`) and is genuinely violated without an explicit ignore comment (always `true` for non-rule bugs)

   Each subagent returns:
   - `verdict`: `"confirmed"` or `"rejected"`
   - `severity`: `"CRITICAL"`, `"HIGH"`, `"MEDIUM"`, or `"LOW"`
     - **CRITICAL**: security holes, data loss or corruption, or a change that breaks the build, deploy, or app for everyone
     - **HIGH**: definitely wrong behavior on a main path, compile or type errors, or a broken API contract between backend and frontend
     - **MEDIUM**: definitely wrong behavior on an edge or error path, or a clear `AGENTS.md` / `review` skill violation
     - **LOW**: naming, style, small cleanups, speculative concerns
   - `confidence`: integer `0` to `100` (be calibrated: `review_pipeline.py` keeps confirmed `CRITICAL` issues at `>= 70` and `HIGH`/`MEDIUM` issues at `>= 80`. Whenever you are uncertain or rely on unproven runtime assumptions, set `verdict: "rejected"` and `verified_in_code: false` — do NOT mark an uncertain `CRITICAL` issue `"confirmed"` with confidence `70–79`!)
   - `drop_reason`: short explanation if rejected or uncertain, else `null`
   - `path` and `line` (new-file line changed in `RANGE`)
   - `title` (Korean): concise 1-line headline summarizing the defect (used in the inline thread header and review summary table)
   - `comment_body` (Korean): optimize for fast scanning by human reviewers:
     - Start directly with the concise core explanation (1–2 sentences on what breaks or violates a rule and why). Do NOT repeat `title` or include a severity badge/`**[TIER]**` prefix (added deterministically by `review_pipeline.py`).
     - When citing a rule, use a short blockquote (`> \`파일\`: 핵심 규칙 한 줄`). When listing 2+ affected methods/locations, use a short bullet list instead of comma-separated prose.
     - **Never paste bare GitHub URLs** (GitHub renders giant duplicate code preview boxes). Do not link the exact file/line the inline comment is already anchored to; link other referenced files or rule docs using Markdown links `[filename#Lstart-Lend](https://github.com/REPO/blob/HEAD_SHA/path/to/file#Lstart-Lend)`.
     - End with either a committable ` ```suggestion ` block (ONLY for small, self-contained 1–5 line fixes that completely resolve the issue) OR a 1-sentence `**수정 방향**: ...` guidance for larger/multi-location fixes.
     - Do NOT include `<details>` or an AI agent prompt inside `comment_body` (rendered deterministically from `agent_prompt`).
   - `agent_prompt` (English, `null` when `verdict` is `"rejected"`): a concise, self-contained 2–5 line English prompt for an AI coding agent to verify and fix the issue. State the exact file path(s), symbol/line context, concrete fix requirement, and relevant verification step; treat finding context neutrally (`Verify this finding against the current code before editing.`).

3. Write `.review-context/verified.json` using the `Write` tool. **Include EVERY candidate ID from `CANDIDATES_PATH`** — never silently omit rejected or low-confidence candidates (filtering is performed deterministically in step 4 for auditability):

   ```json
   {
     "results": [
       {
         "id": "C1",
         "verdict": "confirmed | rejected",
         "severity": "CRITICAL | HIGH | MEDIUM | LOW",
         "confidence": 88,
         "checklist": {
           "in_diff": true,
           "verified_in_code": true,
           "not_preexisting": true,
           "not_linter": true,
           "rule_scoped": true
         },
         "drop_reason": null,
         "path": "relative/path/to/file",
         "line": 42,
         "title": "한 줄 핵심 이슈 제목",
         "comment_body": "구조화된 간결한 한국어 지적 본문",
         "agent_prompt": "Verify this finding against the current code before editing.\nIn `relative/path/to/file` around line 42, ..."
       }
     ]
   }
   ```

4. Run the deterministic filter, diff-line snapper, and payload builder on a **single line** (do not wrap with `\`):

   `python3 .claude/scripts/review_pipeline.py build-payloads --mode verified --candidates CANDIDATES_PATH --verified .review-context/verified.json --commit-sha HEAD_SHA --range RANGE --pr-range PR_RANGE --out-dir .review-context --snap-diff`

   This script enforces the checklist, severity (`CRITICAL`–`MEDIUM` only), and confidence cutoffs (`>= 70` for `CRITICAL`, `>= 80` for `HIGH`/`MEDIUM`), intersects `RANGE` with `PR_RANGE` so every inline line exists in GitHub's PR diff (using `LEFT` side for pure deletions/deleted files), prints an audit table, and writes `.review-context/review-payload.json` and `.review-context/summary-payload.json`.

5. Post the review and update the summary comment in **two separate standalone single-line Bash calls** (even if all candidates were rejected and the review has 0 inline threads):
   1. `gh api repos/REPO/pulls/PR/reviews --input .review-context/review-payload.json`
   2. `gh api -X PATCH repos/REPO/issues/comments/SUMMARY_COMMENT_ID --input .review-context/summary-payload.json` (if PATCH answers 404 because the comment was deleted, post a new one with `gh api repos/REPO/issues/PR/comments --input .review-context/summary-payload.json`)

   If the review POST still returns 422, inspect the error, fix the offending line in `.review-context/verified.json` to an added/changed/deleted line in `PR_RANGE`, re-run step 4, and post once. Never post duplicate reviews.
