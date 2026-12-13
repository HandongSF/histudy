---
name: pr-review
description: 리뷰 워크플로(claude-code-review.yml)가 PR 변경분을 증분 리뷰하고 단일 PR 리뷰로 게시할 때 사용합니다. 공식 code-review 플러그인을 고친 버전입니다.
allowed-tools: Bash(git diff:*), Bash(git log:*), Bash(git show:*), Bash(gh pr view:*), Bash(gh api repos/*/pulls/*/reviews:*), Bash(gh pr merge:*), Bash(gh api repos/*/issues/*/comments:*), Bash(gh api repos/*/issues/comments/*), Bash(gh api -X PATCH repos/*/issues/comments/*), Bash(gh api --method PATCH repos/*/issues/comments/*), Agent
disable-model-invocation: true
---

<!--
Based on the official code-review plugin (anthropics/claude-plugins-official, plugins/code-review,
commit c976f697a0dd0ea98e9836908c6954f490674239). Changes from it:
- No skip step: the workflow decides what to review, and the required check needs a review on every head.
- Reviews only REVIEW RANGE (incremental), not the whole PR.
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
- The change under review is `git diff RANGE` (with `git log RANGE` for commit messages). Code outside RANGE is pre-existing.

To do this, follow these steps precisely:

0. Before anything else, mark the review as in progress with this body (`<short sha>` is the first 7 characters of HEAD_SHA):

   ```
   <!-- claude-review-summary -->
   🔍 Claude가 `<short sha>`까지의 변경을 리뷰하는 중입니다. 끝나면 이 코멘트가 요약으로 바뀝니다.
   ```

   If SUMMARY_COMMENT_ID is `new`, post it with `gh api repos/REPO/issues/PR/comments -f body='...' --jq .id` and use the printed id as SUMMARY_COMMENT_ID from here on. Otherwise replace that comment with `gh api -X PATCH repos/REPO/issues/comments/SUMMARY_COMMENT_ID -f body='...'`. If that answers 404 (the comment was deleted), post a new one as for `new`.

   Then, if `--auto-merge` was given, run `gh pr merge PR --repo REPO --auto --squash`. It is safe before the review: the PR merges only after this review's required check passes and its threads are resolved. Turning it on first means a run cancelled after posting the review cannot leave it off.

1. Launch a haiku agent to return a list of file paths (not their contents) for all relevant rule files including:
   - The root `AGENTS.md` and `.claude/skills/review/SKILL.md`
   - Any `AGENTS.md` files in directories containing files modified in RANGE

2. Launch a sonnet agent to view the pull request (`gh pr view PR --repo REPO`) and the change in RANGE and return a summary of the changes

3. Launch 4 agents in parallel to independently review the changes in RANGE. Each agent should return the list of issues, where each issue includes a description, the file and new-file line, and the reason it was flagged (e.g. "AGENTS.md adherence", "bug"). The agents should do the following:

   Agents 1 + 2: rule compliance sonnet agents
   Audit changes for compliance with the rule files from step 1 in parallel. Note: When evaluating `AGENTS.md` compliance for a file, you should only consider `AGENTS.md` files that share a file path with the file or parents.

   Agent 3: Opus bug agent (parallel subagent with agent 4)
   Scan for obvious bugs. Focus only on the diff itself without reading extra context. Flag only significant bugs; ignore nitpicks and likely false positives. Do not flag issues that you cannot validate without looking at context outside of the git diff.

   Agent 4: Opus bug agent (parallel subagent with agent 3)
   Look for problems that exist in the introduced code. This could be security issues, incorrect logic, etc. Only look for issues that fall within the changed code.

   **CRITICAL: We only want HIGH SIGNAL issues.** Flag issues where:
   - The code will fail to compile or parse (syntax errors, type errors, missing imports, unresolved references)
   - The code will definitely produce wrong results regardless of inputs (clear logic errors)
   - Clear, unambiguous rule violations where you can quote the exact rule being broken

   Do NOT flag:
   - Code style or quality concerns
   - Potential issues that depend on specific inputs or state
   - Subjective suggestions or improvements

   If you are not certain an issue is real, do not flag it. False positives erode trust and waste reviewer time.

   In addition to the above, each subagent should be told the PR title and description. This will help provide context regarding the author's intent.

4. For each issue found in the previous step, launch parallel subagents to validate the issue. These subagents should get the PR title and description along with a description of the issue. The agent's job is to review the issue to validate that the stated issue is truly an issue with high confidence. For example, if an issue such as "variable is not defined" was flagged, the subagent's job would be to validate that is actually true in the code. Another example would be rule violations. The agent should validate that the rule that was violated is scoped for this file and is actually violated. Use Opus subagents for bugs and logic issues, and sonnet agents for rule violations.

5. Filter out any issues that were not validated in step 4. Rate each remaining issue with one tier and drop LOW:

   - **CRITICAL**: security holes, data loss or corruption, or a change that breaks the build, deploy or the app for everyone
   - **HIGH**: definitely wrong behavior on a main path, compile or type errors, a broken API contract between backend and frontend
   - **MEDIUM**: definitely wrong behavior on an edge or error path, or a clear `AGENTS.md` rule violation
   - **LOW (MINOR)**: anything less (naming, style, small cleanups, speculative concerns). Do not post these anywhere.

   What is left is the list of issues for our review.

6. Post the review as ONE pull request review, even when there are no issues (it is the base of the next incremental review and what the workflow checks):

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
   - For each comment: give a brief description of the issue. For small, self-contained fixes, include a committable suggestion block. For larger fixes (6+ lines, structural changes, or changes spanning multiple locations), describe the issue and suggested fix without a suggestion block. Never post a committable suggestion UNLESS committing the suggestion fixes the issue entirely.
   - **IMPORTANT: Only post ONE comment per unique issue. Do not post duplicate comments.**

7. Replace the "reviewing" PR comment with a summary of the whole pull request (not only RANGE), from `gh pr view PR --repo REPO --json title,body,commits,files` and the step 2 summary:

   ```
   gh api -X PATCH repos/REPO/issues/comments/SUMMARY_COMMENT_ID -f body='<!-- claude-review-summary -->
   ## 변경 요약
   ...'
   ```

   - The body must start with the line `<!-- claude-review-summary -->`.
   - Write it around decisions: what the PR changes and why, which approach it takes (and what it rules out, if the PR says so), and what it affects or risks for users, deploys or other areas.
   - End with one line of review result: how many CRITICAL/HIGH/MEDIUM threads this review opened, or that it opened none, pointing to the review for details.
   - No code details here: no file paths, line numbers, code snippets or per-issue explanations. Those belong only in the review body and inline threads.


Use this list when evaluating issues in Steps 3 to 5 (these are false positives, do NOT flag):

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
