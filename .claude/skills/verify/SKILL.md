---
name: verify
description: 변경된 영역(backend/frontend/deploy)을 감지해 해당 영역의 테스트와 빌드를 실행합니다. 커밋이나 PR 전에 변경을 검증할 때 사용합니다.
---

# 영역별 검증

## 절차

1. 변경 영역을 정합니다: `git diff --name-only <base>...HEAD`와 `git status --short`를 합쳐 봅니다.
   - `backend/`로 시작하면 백엔드, `frontend/`로 시작하면 프런트엔드, `deploy/`로 시작하면 배포 스크립트입니다.
   - `Dockerfile`, `docker-compose.yml`, `.dockerignore`, `.github/workflows/ci.yml`, `.github/workflows/release.yml`이 바뀌었으면 모든 영역입니다(`ci.yml`의 `changes` 잡과 같은 규칙).
2. 해당 영역만 실행합니다.
   - 백엔드: `cd backend && ./gradlew spotlessApply && ./gradlew clean check`
   - 프런트엔드: `cd frontend && pnpm install --frozen-lockfile && pnpm format && pnpm verify && VITE_PUBLIC_URL= pnpm build`
   - 포맷 적용으로 바뀐 파일은 변경에 포함합니다. 린트 규칙을 끄거나 억제 주석을 넣어 통과시키지 않습니다.
   - 배포 스크립트(루트에서): `shellcheck -S warning deploy/deploy.sh && docker compose -f deploy/compose.dev.yml config -q`. `shellcheck`나 `docker`가 없으면 설치하거나 건너뛰었다고 적습니다.
3. E2E는 `.env.test`가 있을 때만 `pnpm exec playwright install chromium`으로 브라우저를 준비한 뒤 `pnpm test`로 실행하고, 없으면 건너뛰었다고 적습니다.

## 결과

- 영역별로 통과/실패와 실행한 명령을 적습니다.
- 실패하면 첫 번째 실패 메시지를 그대로 옮기고, 고치기 전에는 통과했다고 말하지 않습니다.
