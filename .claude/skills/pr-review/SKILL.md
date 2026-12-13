---
name: pr-review
description: 리뷰 워크플로(claude-code-review.yml)가 PR 변경분을 증분 리뷰하고 단일 PR 리뷰로 게시할 때 사용합니다. 공식 code-review 플러그인을 고친 버전입니다.
allowed-tools: Bash(git diff:*), Bash(git log:*), Bash(git show:*), Bash(gh pr view:*), Bash(gh pr diff:*), Bash(gh api repos/*/pulls/*/reviews:*), Bash(gh pr merge:*), Bash(gh api repos/*/issues/*/comments:*), Bash(gh api -X PATCH repos/*/issues/comments/*), Bash(gh api --method PATCH repos/*/issues/comments/*), Agent
disable-model-invocation: true
---

<!--
Based on the official code-review plugin (anthropics/claude-plugins-official, plugins/code-review,
commit c976f697a0dd0ea98e9836908c6954f490674239). Changes from it:
- No skip step: the workflow decides what to review, and the required check needs a review on every head.
- Reviews only REVIEW RANGE (incremental), not the whole PR.
- Main agent gathers PR metadata, diff stats, and rule paths directly, then runs 3 parallel review subagents (1 sonnet rule compliance, 2 opus bug/logic) plus validation subagents.
- Rules come from AGENTS.md (CLAUDE.md imports it) and .claude/skills/review/SKILL.md.
- Rates each issue CRITICAL/HIGH/MEDIUM/LOW and posts inline threads for CRITICAL to MEDIUM only.
- Posts one PR review with inline comments (starting with the marker), even without issues.
- Posts a "reviewing" PR comment first (one per PR, reused) and turns it into a decision-focused summary; code details stay in the review.
- Optionally turns on auto-merge, which must be done with the Claude app token.
- Writes in Korean.
-->

Provide a code review for the given pull request range.

Arguments: $ARGUMENTS

The arguments are, in order: `REPO PR HEAD_SHA RANGE SUMMARY_COMMENT_ID`, optionally followed by `--auto-merge`. SUMMARY_COMMENT_ID is `new` when the PR has no summary comment yet. The PR branch is checked out in the current directory.

**Agent assumptions (applies to all agents and subagents):**
- All tools are functional and will work without error. Do not test tools or make exploratory calls. Make sure this is clear to every subagent that is launched.
- Only call a tool if it is required to complete the task. Every tool call should have a clear purpose.
- The change under review is `git diff RANGE`. For commit messages, replace `...` with `..` in RANGE and run `git log <two-dot-range>` (do not pass a three-dot range to `git log`, which includes commits from the base branch). Code outside RANGE is pre-existing.
- **`gh` CLI call rules (strict):** Run each `gh` command in its own Bash call — never chain with `&&` or `;`, and never use command substitution (`$(...)` or backticks) inside arguments. Pass multiline bodies with single quotes (`-f body='...'`), and never put `#` at the start of any line inside a quoted argument (the Bash permission checker rejects a newline followed by `#`; use `**제목**` instead of `#`/`##` headings, and if a fix involves lines starting with `#`, describe it in prose instead of a suggestion block).

To do this, follow these steps precisely:

0. Before anything else, mark the review as in progress with this body (`<short sha>` is the first 7 characters of HEAD_SHA):

   ```
   <!-- claude-review-summary -->
   🔍 Claude가 `<short sha>`까지의 변경을 리뷰하는 중입니다. 끝나면 이 코멘트가 요약으로 바뀝니다.
   ```

   If SUMMARY_COMMENT_ID is `new`, post it with `gh api repos/REPO/issues/PR/comments -f body='...' --jq .id` and use the printed id as SUMMARY_COMMENT_ID from here on. Otherwise replace that comment with `gh api -X PATCH repos/REPO/issues/comments/SUMMARY_COMMENT_ID -f body='...'`. If that answers 404 (the comment was deleted), post a new one as for `new`.

   Then, if `--auto-merge` was given, run `gh pr merge PR --repo REPO --auto --squash` in a **separate** Bash call (do not chain with the comment call). It is safe before the review: the PR merges only after this review's required check passes and its threads are resolved. Turning it on first means a run cancelled after posting the review cannot leave it off.

1. Gather PR context and relevant rule files directly (no subagent needed here):
   - Run `gh pr view PR --repo REPO --json title,body,commits,files` (in its own Bash call) to read the PR title, description, commits, and changed files.
   - Run `git diff --name-only RANGE` and `git log <two-dot-range>` (replacing `...` with `..` in RANGE) to inspect the exact files and commits under review.
   - Collect the relevant rule file paths: always include root `AGENTS.md` and `.claude/skills/review/SKILL.md`, plus any `AGENTS.md` files in directories containing files modified in RANGE (e.g., `backend/AGENTS.md`, `frontend/AGENTS.md`).

2. **REQUIRED — launch all 3 review subagents in parallel** to independently review the changes in RANGE. Do **not** skip, merge, or reduce these 3 subagents even when the diff is small. Each agent must return a list of issues, where each issue includes a description, the file and new-file line, and the reason it was flagged (e.g. "AGENTS.md adherence", "bug"):

   - **Agent 1 (`sonnet`, rule compliance):** Audit changes in RANGE for compliance with the rule files collected in step 1. Note: When evaluating `AGENTS.md` compliance for a file, only consider `AGENTS.md` files that share a file path with the file or its parent directories (plus `.claude/skills/review/SKILL.md`).
   - **Agent 2 (`opus`, diff-only bug scan):** Scan `git diff RANGE` for obvious bugs. Focus only on the diff itself without reading extra context. Flag only significant bugs; ignore nitpicks and likely false positives. Do not flag issues that cannot be validated without looking at context outside the git diff.
   - **Agent 3 (`opus`, context-aware logic & security review):** Inspect the introduced code in RANGE together with surrounding codebase context for logic errors, security issues, broken contracts, or edge-case defects. Only look for issues that fall within the changed code.

   **CRITICAL: We only want HIGH SIGNAL issues.** Flag issues where:
   - The code will fail to compile or parse (syntax errors, type errors, missing imports, unresolved references)
   - The code will definitely produce wrong results regardless of inputs (clear logic errors)
   - Clear, unambiguous rule violations where you can quote the exact rule being broken

   Do NOT flag:
   - Code style or quality concerns
   - Potential issues that depend on specific inputs or state
   - Subjective suggestions or improvements

   If you are not certain an issue is real, do not flag it. False positives erode trust and waste reviewer time.

   Pass the PR title, description, RANGE (and the rule file paths for Agent 1) to every subagent so each has the author's intent.

3. **REQUIRED when step 2 finds any issue:** For each candidate issue found in step 2, launch a parallel validation subagent (do not skip validation). Give each validation subagent the PR title, description, and the candidate issue. Its job is to verify with high confidence that the issue is truly present in the code (or that the rule is actually scoped to the file and violated). Use `opus` subagents for bugs, logic, and security issues, and `sonnet` subagents for rule violations. (If step 2 found zero issues, proceed directly to step 5.)

4. Filter out any issues that were not validated in step 3. Rate each remaining issue with one tier and drop LOW:

   - **CRITICAL**: security holes, data loss or corruption, or a change that breaks the build, deploy or the app for everyone
   - **HIGH**: definitely wrong behavior on a main path, compile or type errors, a broken API contract between backend and frontend
   - **MEDIUM**: definitely wrong behavior on an edge or error path, or a clear `AGENTS.md` rule violation
   - **LOW (MINOR)**: anything less (naming, style, small cleanups, speculative concerns). Do not post these anywhere.

   What is left is the list of issues for our review.

5. Post the review as ONE pull request review in its own standalone Bash call (do not chain with step 6, and do not use `$(...)` or leading `#` lines), even when there are no issues (it is the base of the next incremental review and what the workflow checks):

   ```
   gh api repos/REPO/pulls/PR/reviews \
     -f commit_id=HEAD_SHA -f event=COMMENT \
     -f body='<!-- claude-review -->
   <요약: 범위와 결론 한두 문장>' \
     -f 'comments[][path]=<파일 경로>' -F 'comments[][line]=<줄>' -f 'comments[][side]=RIGHT' \
     -f 'comments[][body]=**[CRITICAL|HIGH|MEDIUM]** <지적>'
   ```

   - The body must start with the line `<!-- claude-review -->`. After it, summarize the code-level result: what RANGE covers and the issues by tier (or that there are none).
   - Start each comment with its tier in bold, e.g. `**[HIGH]**`.
   - Add one `comments[]` group (path, line, side, body) per issue; none when there are no issues. `line` is the new-file line, and it must be a line added or changed in RANGE.
   - If GitHub answers 422, move each comment whose line is outside the diff to the nearest line changed in RANGE in the same file, and post again. Keep comments inline (a comment in the body opens no thread, so it cannot block the merge). Post exactly one review.
   - For each comment: give a brief description of the issue. For small, self-contained fixes, include a committable suggestion block (unless the fix contains a line starting with `#`, in which case describe the fix in prose). For larger fixes (6+ lines, structural changes, or changes spanning multiple locations), describe the issue and suggested fix without a suggestion block. Never post a committable suggestion UNLESS committing the suggestion fixes the issue entirely.
   - **IMPORTANT: Only post ONE comment per unique issue. Do not post duplicate comments.**

6. Replace the "reviewing" PR comment in its own standalone Bash call (do not chain with step 5, and do not use `$(...)`) with a summary of the whole pull request (not only RANGE), using the PR details gathered in step 1:

   ```
   gh api -X PATCH repos/REPO/issues/comments/SUMMARY_COMMENT_ID -f body='<!-- claude-review-summary -->
   **변경 요약**
   ...'
   ```

   - The body must start with the line `<!-- claude-review-summary -->`.
   - Never start any line in the body with `#` (use `**변경 요약**` and bold labels instead of `#`/`##` markdown headings).
   - Write it around decisions: what the PR changes and why, which approach it takes (and what it rules out, if the PR says so), and what it affects or risks for users, deploys or other areas.
   - End with one line of review result: how many CRITICAL/HIGH/MEDIUM threads this review opened, or that it opened none, pointing to the review for details.
   - No code details here: no file paths, line numbers, code snippets or per-issue explanations. Those belong only in the review body and inline threads.


Use this list when evaluating issues in Steps 2 to 4 (these are false positives, do NOT flag):

- Pre-existing issues (outside RANGE)
- Something that appears to be a bug but is actually correct
- Pedantic nitpicks that a senior engineer would not flag
- Issues that a linter will catch (do not run the linter to verify)
- General code quality concerns (e.g., lack of test coverage, general security issues) unless explicitly required in `AGENTS.md`
- Issues mentioned in `AGENTS.md` but explicitly silenced in the code (e.g., via a lint ignore comment)

Notes:

- Use gh CLI to interact with GitHub. Do not use web fetch.
- Write the review body, comments and summary in Korean.
- Cite and link each rule violation in its comment (e.g., link to the `AGENTS.md` rule).
- When linking to code, use this format precisely, otherwise the Markdown preview won't render correctly: `https://github.com/REPO/blob/HEAD_SHA/path/to/file#L10-L15`
  - Requires the full git sha
  - Line range format is L[start]-L[end]
  - Provide at least 1 line of context before and after, centered on the line you are commenting about (eg. if you are commenting about lines 5-6, you should link to `L4-7`)
