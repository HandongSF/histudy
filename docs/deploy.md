# 배포

프런트엔드와 백엔드는 하나의 산출물로 배포합니다. 루트 `Dockerfile`이 다음 순서로 이미지를 만듭니다.

1. `frontend/`를 빌드합니다 (`pnpm build`, Node 24, pnpm 12).
2. 빌드 결과 `dist/`와 `backend/api-docs.yaml`을 백엔드의 `src/main/resources/static/`에 넣고 `bootJar`를 빌드합니다.
3. jar만 JRE 이미지로 복사합니다. Spring Boot가 `classpath:static`의 정적 파일을 서빙하고, `WebController`가 클라이언트 라우트를 `index.html`로 돌려줍니다.

`src/main/resources/static/`은 빌드 중에만 채워지며 git에는 올리지 않습니다.

## 빌드 인자

Vite가 빌드 시점에 번들에 넣는 값입니다. 브라우저에 그대로 노출되므로 비밀 값을 넣지 않습니다.

| 이름 | 필수 | 설명 |
|---|---|---|
| `VITE_PUBLIC_URL` | | 정적 자원 기준 경로. 통합 이미지는 루트(`/`)에서 서빙하므로 **빈 값**을 씁니다(기본값). `http://...` 같은 URL을 넣으면 자원 경로가 깨집니다 |
| `VITE_BACK_BASE_URL` | | 백엔드 API 기준 URL. 통합 이미지는 같은 출처에서 API를 서빙하므로 **빈 값**(상대 경로 `/api/...`)을 씁니다. `http://localhost:8080`은 사용자 브라우저의 localhost를 가리키므로 원격 접속에서 실패합니다 |
| `VITE_BACK_FILE_BASE_URL` | | 업로드 파일 기준 경로. 프런트를 다른 주소에서 서빙할 때(`VITE_PUBLIC_URL`이 있을 때)만 이미지 주소에 백엔드 주소를 붙이는 데 쓰이고, 통합 이미지에서는 쓰이지 않습니다 |
| `VITE_CLOUD_FRONT_BASE_URL` | | CDN 기준 URL |
| `VITE_CLIENT_ID` | | Google 로그인 클라이언트 ID |

`docker-compose.yml`은 같은 이름의 환경 변수를 빌드 인자로 넘깁니다.

## 서버 배포

push하면 개발 서버에, `vX.Y.Z` 태그(예: `v1.4.0`)를 붙이면 운영 서버에 배포됩니다. `v1.4.0-rc1`, `vtest`처럼 형식이 다른 태그는 아무것도 하지 않습니다. CI는 jar를 GitHub Release에 올리기만 하고, 각 서버가 사용자 crontab으로 새 버전을 가져가 바꿔 끼웁니다(`deploy/deploy.sh`). 외부에서 서버로 들어가는 접속, self-hosted runner, sudo가 모두 필요 없습니다.

```
머지 큐 CI 통과 → main push → release.yml → Release "dev"(프리릴리스)의 jar 교체 → 개발 서버가 2분 안에 가져감
vX.Y.Z 태그 →         release.yml → Release "vX.Y.Z" 생성(최신 릴리스) → 운영 서버가 2분 안에 가져감
```

- 모든 `main` push가 개발 빌드를 올립니다(문서만 바뀌어도). main 커밋은 머지 큐에서 검사한 커밋 그대로라 CI를 다시 돌리지 않고, `release.yml`이 그 커밋의 `ci-gate` 통과를 확인한 뒤 올립니다.
- 태그는 `main`에 있고 `ci-gate`가 통과한 커밋에만 붙일 수 있습니다. 아니면 `release.yml`이 실패합니다. main 커밋은 머지 전에 큐에서 `ci-gate`를 통과하므로 머지 직후 바로 태그를 붙여도 됩니다.
- 운영 서버는 버전 번호가 아니라 **가장 나중에 만든 릴리스**를 가져갑니다. `v1.4.0` 뒤에 그보다 예전 커밋에 `v1.3.1`을 붙이면 운영이 `v1.3.1`로 내려가므로, 태그는 항상 최신 `main` 커밋에 붙입니다.
- Environment 변수 `VITE_CLIENT_ID`가 비어 있으면 빌드가 실패합니다(빈 값으로 빌드하면 Google 로그인이 깨지므로).
- jar에는 비밀 값이 없습니다. 서버별 `application-<profile>.yml`은 서버에 둡니다.
- 서버 설정에 `custom.google.client-id`(또는 환경 변수 `GOOGLE_CLIENT_ID`)를 `VITE_CLIENT_ID`와 같은 값으로 넣어야 합니다. 비어 있으면 Google 로그인과 가입이 모두 거부됩니다. `custom.google.dev-login`은 로컬 개발에서만 켭니다.
- 각 Release에는 `histudy.jar`와 `version.txt`(`<버전> <sha256>`)가 있습니다. 서버는 체크섬이 맞을 때만 배포합니다.

### 서버 명령

서버에서 `deploy/` 폴더의 `deploy.sh`를 실행합니다(로컬에서는 `ssh -t <서버> <경로>/deploy.sh --rollback` 처럼 한 줄로).

| 명령 | 동작 |
|---|---|
| `--poll` | crontab이 2분마다 실행. 새 버전이 있으면 받아서 교체 → 재시작 → 헬스체크. 실패하면 이전 버전으로 되돌리고 자동 배포를 보류 |
| `--rollback` | 직전 버전으로 되돌리고 자동 배포를 보류 |
| `<버전>` | 특정 버전으로 교체하고 자동 배포를 보류. 운영은 `v` 태그, 개발은 받아 둔 버전만 |
| `--resume` | 보류를 풀고 최신 버전으로 배포 |
| `--check` | 설정만 점검 |

최근 5개 버전의 jar를 서버의 `releases/`에 남기므로 롤백은 다운로드 없이 재시작 시간(1분 안팎)이면 끝납니다. 단, **DB 스키마는 되돌아가지 않습니다**(`ddl-auto: update`). 학기 중에는 nullable 컬럼·새 테이블 추가처럼 이전 버전과 함께 동작하는 변경만 내보내고, 삭제·이름 변경은 두 번에 나눠 배포합니다.

### 서버 준비 (처음 한 번)

공통: 서버에 **배포 전용 clone**을 두고 그 안의 `deploy/`에서 실행합니다. 개발 작업용 checkout과 같이 쓰지 않습니다. 브랜치 전환이나 수정이 1분마다 도는 배포에 바로 반영되고, `git clean`·`git stash -u`가 실행 중인 jar와 롤백용 jar를 지울 수 있기 때문입니다.

```bash
git clone https://github.com/HandongSF/histudy.git ~/histudy-deploy
cd ~/histudy-deploy/deploy
vi deploy.env          # 아래 표 참고
chmod 600 deploy.env   # 웹훅 URL 등 비밀 값 보호
./deploy.sh --check
```

- 이 폴더에서는 `git pull` 외의 git 작업을 하지 않습니다. `deploy.env`, `releases/`, `live/` 등은 `.gitignore`에 등록되어 있어 pull에 영향을 받지 않습니다.
- 스크립트는 자동으로 갱신되지 않습니다. `deploy/`가 바뀌면 `git fetch && git log HEAD..origin/main -- deploy/`로 변경을 확인한 뒤 `git pull`합니다. 지금 어느 버전으로 도는지는 `git log -1`로 봅니다.
- `deploy.env`와 서버 설정 파일(`application-*.yml`)은 저장소에 올리지 않습니다.

`deploy.env`에서 쓰는 값:

| 이름 | 기본값 | 설명 |
|---|---|---|
| `CHANNEL` | (필수) | `dev` 또는 `prod`. 어느 Release를 가져갈지 |
| `RESTART` | `systemd` | `systemd`(운영) 또는 `compose`(개발) |
| `LIVE_JAR` | (systemd에서 필수) | 서비스 `ExecStart`가 실행하는 jar 경로 |
| `HEALTH_URL` | `http://localhost:${HOST_PORT:-8080}/` | 재시작 후 확인할 주소 |
| `SERVICE`, `PROFILE`, `COMPOSE_FILE` | `histudy`, `CHANNEL`과 같음, `./compose.dev.yml` | 서비스 이름, 확인할 Spring 프로필, compose 파일. compose 파일을 다른 곳에 두어도 그 안의 상대 경로(`./live`)는 배포 폴더 기준으로 풀립니다 |
| `DISCORD_WEBHOOK_URL` | (비어 있음) | Discord 웹훅 URL(선택). 설정된 서버에서만 배포 완료·롤백·실패 결과를 임베드 알림으로 전송하며, git 이력 조회가 가능하면 최신순 최대 10건의 커밋(롤백·실패 시 되돌린/시도한 변경)을 함께 표시. `--check`에서만 `https://` 형식 오류를 거부하며, 실제 배포·롤백 시에는 URL 오류나 전송 실패가 나도 중단하지 않음(앱 예외 알림용 `WEBHOOK_DISCORD`와 별개) |

`deploy.env`의 값은 `docker compose`에도 그대로 전달되므로, 개발 서버의 `ACTIVE_PROFILE`, `HOST_PORT`, `CONFIG_PATH`, `ROOT_LOG_LEVEL` 등도 여기에 적습니다.

아직 그 채널의 릴리스가 없으면(운영은 첫 `vX.Y.Z` 전) `--poll`은 아무것도 하지 않고 끝나므로, crontab은 첫 릴리스 전에 등록해 두어도 됩니다.

```bash
crontab -e
* * * * * $HOME/histudy-deploy/deploy/deploy.sh --poll >> $HOME/histudy-deploy/deploy/deploy.log 2>&1
```

개발 서버는 매분, 운영 서버는 배포 시간대에만(예: `*/5 3-5 * * *`, 서버 시간대 기준) 실행합니다. 급한 운영 배포는 `--poll`을 직접 실행합니다.

**개발 서버** (Docker): 같은 폴더의 `compose.dev.yml`로 컨테이너를 띄웁니다. 기존 컨테이너와 볼륨(`histudy-be_*`)을 그대로 이어받고, 설정은 지금처럼 `/etc/histudy-be/`를 마운트합니다.

```bash
# deploy.env
CHANNEL=dev
RESTART=compose
```

- 컨테이너는 기존 이미지의 `app` 사용자와 같은 uid 999로 실행되어 기존 볼륨 파일을 씁니다. 전환 전에 `docker run --rm --entrypoint id histudy-be:latest app`으로 uid가 999인지 확인합니다. 다르면 `compose.dev.yml`의 `user:`를 맞춥니다.
- 첫 `--poll`은 실행 중인 기존 컨테이너에서 jar(`/webapp/app.jar`)를 꺼내 `initial`로 보관한 뒤 컨테이너를 교체합니다. 그래서 첫 배포가 실패해도 기존 버전으로 돌아갑니다. 전환은 crontab 등록 전에 `--poll`을 손으로 한 번 실행해 확인합니다.
- 기존 컨테이너가 없는 새 서버는 되돌릴 대상이 없어 배포를 거부합니다. Release의 jar를 먼저 `live/`에 받아 두면 그것을 `initial`로 씁니다.

  ```bash
  cd ~/histudy-deploy/deploy && mkdir -p live && curl -fL -o live/histudy.jar https://github.com/HandongSF/histudy/releases/download/dev/histudy.jar && chmod 644 live/histudy.jar
  ```

**운영 서버** (systemd, sudo 없음): 서비스 프로세스를 종료하면 systemd가 다시 띄우는 방식으로 재시작합니다. 유닛은 바꿀 수 없다고 보고 배포를 유닛에 맞춥니다. `--check`가 아래 조건을 모두 확인하고, 하나라도 어긋나면 배포하지 않습니다.

| 조건 | 이유 |
|---|---|
| `User=`가 배포 계정 | 자기 프로세스만 종료할 수 있음 |
| `Restart=always` 또는 `on-failure` | 종료 후 다시 뜨게. 둘 다 `SIGTERM`으로 정상 종료합니다. Java는 `SIGTERM`에 종료 코드 143으로 끝나 `on-failure`도 다시 띄우기 때문입니다. 유닛이 `SuccessExitStatus=143`이거나 `on-abnormal`이면, 또는 `on-failure`인데 `MainPID`가 java가 아니면(셸이 `exec` 없이 java를 띄움) `SIGKILL`을 씁니다. `--check`가 어느 신호를 쓰는지 보여 줍니다 |
| `RestartSec=` 3초 이상 (예: 5) | 기본값(100ms)이면 바로 죽는 jar를 10초 안에 5번 되살리다 systemd가 포기하고, sudo 없이는 다시 켤 수 없습니다 |
| `ExecStart`가 `LIVE_JAR`를 실행(경로 그대로, 또는 `histudy-*.jar` 같은 패턴에 맞는 파일이 `LIVE_JAR` 하나뿐)하고 `--spring.profiles.active=prod`(또는 `-Dspring.profiles.active=prod`, `Environment=SPRING_PROFILES_ACTIVE=prod`) | 프로필이 꺼져 있으면 운영 설정을 읽지 않습니다. 여러 곳에 있으면 Spring과 같은 순서(`--` 인자 > `-D` > 환경 변수)로 실제 값을 판단하고, 목록에 `prod`가 정확히 있어야 합니다 |
| `WorkingDirectory`에 `config/application-prod.yml` 존재 | CI jar에는 설정이 없어 Spring Boot가 실행 폴더의 `config/`에서 읽습니다. 없으면 기본값인 H2 메모리 DB로 '정상 기동'해 버립니다 |

서비스가 멈춰 있으면(`MainPID` 없음) jar를 바꾸지 않고 멈춥니다.

```bash
# deploy.env
CHANNEL=prod
LIVE_JAR=<서비스 ExecStart가 실행하는 jar의 절대 경로>
```

`ExecStart`가 jar를 패턴으로 고르는 유닛(예: `exec java -jar $(ls <폴더>/histudy-*.jar)`)은 시작할 때 그 패턴에 맞는 파일을 실행합니다. 파일 이름을 하나로 고정해 두고 `deploy.sh`가 그 파일만 바꿔 끼우게 합니다.

```bash
# 처음 한 번: 지금 실행 중인 jar의 이름을 고정 이름으로 바꿈 (실행 중이어도 안전)
cd <폴더> && ls histudy-*.jar && mv histudy-<지금 버전>.jar histudy-live.jar
# deploy.env: LIVE_JAR=<폴더>/histudy-live.jar
```

- 서버에서 직접 빌드하던 예전 배포 스크립트는 전환 전에 실행할 수 없게 옮겨 둡니다(`mv <스크립트> <스크립트>.disabled`). 그 스크립트의 `gradlew clean`이 `build/libs`를 지우면 다음 재시작 때 실행할 jar가 없어 서비스가 뜨지 않습니다.
- `WorkingDirectory`의 `config/application-prod.yml`에 `server.shutdown: graceful`을 넣으면 재시작할 때 처리 중인 요청을 마무리하고 종료합니다.

### GitHub 설정

| 종류 | 이름 | 비고 |
|---|---|---|
| Environment `dev`, `prod` variables | `VITE_CLIENT_ID`, `VITE_BACK_FILE_BASE_URL`(선택, 통합 배포에서는 쓰이지 않음) | 브라우저에 노출되는 공개 값. `VITE_PUBLIC_URL`, `VITE_BACK_BASE_URL`은 빈 값이어야 하므로 넘기지 않습니다 |
| Environment `prod` (선택) | Required reviewers | 태그 push 후 승인해야 운영 빌드가 올라갑니다 |

### 로컬에서 통합 이미지·jar 만들기

```bash
docker compose up --build          # 배포 결과와 같은 환경을 로컬에서 확인
docker build --target builder --build-arg VITE_CLIENT_ID=... -t histudy-builder .   # jar만 필요할 때
docker create --name histudy-jar histudy-builder
docker cp histudy-jar:/project/build/libs/. ./out/ && docker rm histudy-jar
```

## CI

`.github/workflows/ci.yml`은 PR과 머지 큐(`merge_group`)마다 바뀐 영역만 검사합니다. 큐에서 검사한 커밋이 그대로 main 커밋이 되므로 main push에서는 다시 돌지 않습니다.

| 잡 | 내용 |
|---|---|
| `Detect changes` | base(PR base 또는 머지 큐 base)와 비교해 `backend/`, `frontend/` 변경 여부 판정. `Dockerfile`, `.dockerignore`, `docker-compose.yml`, `ci.yml`이 바뀌면 둘 다, 수동 실행은 항상 둘 다 검사 |
| `Backend check` | (백엔드 변경 시) `./gradlew clean check`: 컴파일(경고는 오류, Error Prone), google-java-format 검사, 테스트 |
| `Frontend check` | (프런트엔드 변경 시) `pnpm verify`(TS 7 타입 체크, oxlint, oxfmt 포맷 검사)와 빌드 |
| `Deploy script check` | (항상) `shellcheck -S warning deploy/deploy.sh`, `docker compose -f deploy/compose.dev.yml config -q` |
| `ci-gate` | 위 잡 중 실패가 있으면 실패(건너뛴 잡은 통과). `main` 규칙셋의 필수 체크입니다 |

E2E(`pnpm test`)는 CI에서 돌지 않으니 로컬에서 실행합니다. 워크플로를 고친 뒤에는 `actionlint -ignore allow_fork_prs`로 검사합니다(actionlint가 이 액션 입력을 아직 모릅니다).

## PR 리뷰와 자동 머지

`main` 규칙셋은 squash 머지 큐를 쓰고, 필수 체크는 `ci-gate`와 `claude-review` 두 개입니다. 리뷰 스레드는 모두 resolve되어야 머지됩니다.

- **자동 머지**: 같은 저장소의 draft가 아닌 PR이 열리거나 ready가 될 때, 또는 PR의 첫 리뷰에서 Claude가 앱 토큰으로 자동 머지를 켭니다(GITHUB_TOKEN으로 켠 자동 머지는 머지 큐에 들어가지 않았습니다). 필수 체크가 통과하고 스레드가 모두 resolve되면 머지 큐로 들어갑니다. 끄려면 PR에서 자동 머지를 해제합니다. 리뷰 워크플로(`claude-code-review.yml`)를 고치는 PR은 액션이 기본 브랜치와 같은 파일에서만 동작해 리뷰할 수 없으므로, `claude-review`는 경고와 함께 통과하고 자동 머지는 꺼집니다. 이런 PR은 사람이 리뷰하고 직접 머지합니다. 그 밖의 `.github/workflows/` 파일을 고치는 PR은 리뷰는 정상 실행되지만 Claude 앱 토큰에 `workflows` 권한이 없어 자동 머지를 켜지 않고 경고를 남깁니다. 이런 PR도 사람이 직접 머지합니다. 오토픽스 워크플로(`claude-autofix.yml`)는 `workflow_run`으로 늘 기본 브랜치의 파일을 쓰므로, 이 파일을 고치는 PR은 리뷰는 정상으로 받고 바뀐 내용은 머지된 뒤부터 적용됩니다.
- **증분 리뷰**(`claude-review`): push마다 Claude가 직전 리뷰 이후 변경분만 리뷰해 PR 리뷰 하나(인라인 스레드 포함)로 게시합니다. 리뷰는 단일 `claude-review` 잡 안의 2단계로 나뉩니다. 1단계(`pr-review-explore`)에서 3개 병렬 서브에이전트(규칙 1·diff 버그 1·맥락 로직/보안 1)가 후보 지적과 순수 PR 변경 요약을 생성하고, 후보가 0건이면 2단계를 건너뛰고 즉시 게시합니다. 후보가 1건 이상이면 2단계(`pr-review-verify`)가 완전히 새 Claude 세션에서 병렬 교차 검증 서브에이전트로 각 후보를 코드·규칙과 대조해 검증한 뒤, 결정론적 파이프라인 스크립트가 체크리스트·신뢰도 필터링과 diff 라인 보정을 거쳐 JSON 페이로드로 게시합니다. 스킬·스크립트(`.claude/`)는 PR base 브랜치의 사본을 씁니다. 인라인 스레드는 CRITICAL·HIGH·MEDIUM 지적에만 달고 LOW(MINOR)는 올리지 않습니다. 리뷰하는 동안 Claude가 앱 토큰으로 PR에 "리뷰 중" 코멘트를 하나 달고, 끝나면 그 코멘트가 의사결정 중심의 PR 요약으로 바뀝니다(PR당 하나를 계속 고쳐 씁니다). 코드 세부사항은 리뷰 본문과 인라인 스레드에만 씁니다. 직전 리뷰가 없거나 force-push로 기준 커밋이 사라졌으면 PR 전체를 봅니다. 리뷰 중에 새 push가 오면 진행 중인 리뷰는 취소되고, 새 실행이 마지막으로 게시된 리뷰 이후 변경 전체를 리뷰합니다. 오토픽스는 취소되지 않고 답글과 resolve까지 마칩니다. 리뷰가 게시되지 않거나 2단계 검증이 실패하면 체크가 실패합니다. Claude API 장애 등으로 실패하면 잡을 다시 실행합니다.
- **오토픽스**: 리뷰 워크플로가 성공으로 끝나고 그 실행이 게시한 리뷰에 인라인 스레드가 있으면, `claude-autofix.yml` 워크플로에서 Claude가 고치고, 검증 후 `fix: 자동 리뷰 지적 반영` 커밋으로 push합니다. 결과는 각 인라인 스레드의 답글로 남기고, 고친 스레드는 resolve합니다. 오토픽스는 방금 게시된 리뷰의 스레드만 다루므로 인라인 스레드마다 한 번만 시도합니다. 오토픽스 push로 돈 다음 증분 리뷰가 새 스레드를 열면 그 스레드도 한 번 시도합니다. 다만 사람 커밋 없이 오토픽스 커밋이 연달아 2개 쌓이면 멈춥니다(반복 방지). 사람이 커밋하면 다시 셉니다. 못 고친 스레드는 사람이 리뷰하고 resolve해야 머지됩니다. `.github/workflows/` 파일은 고치지 않습니다.
- **포크 PR**: 자동 리뷰, 오토픽스, 자동 머지가 모두 없습니다. 멤버가 PR에서 `@claude`에게 리뷰를 요청하면 리뷰합니다. 포크 PR에서 Claude는 읽기와 인라인 리뷰 코멘트만 할 수 있고 push하지 않습니다. 머지는 사람이 합니다.
- 다시 리뷰받거나 직접 수정을 맡기려면 `@claude`를 멘션합니다(`claude.yml`).

## 로컬에서 프런트엔드 개발

통합 이미지는 배포 산출물만 바꿉니다. 로컬 개발 방식은 그대로입니다.

- `frontend/`에서 `pnpm start`(Vite, `http://localhost:3000`)로 띄우고, `VITE_BACK_BASE_URL`을 개발 서버 API로 지정해 호출합니다.
- 개발 서버는 `http://localhost:3000` 출처의 CORS 요청을 허용해야 합니다(서버의 `application-dev.yml`의 `custom.origin.allowed`). 이 설정은 이미지가 아니라 서버 설정 파일에 있으므로 통합 이미지로 바뀌어도 그대로입니다.
- 통합 이미지에서는 매핑되지 않은 경로(`/api/...` 포함)의 404 응답 본문이 비어 있지 않고 `index.html`입니다. 상태 코드는 404로 같고, 프런트엔드의 오류 처리(`src/utils/apiError.ts`)는 JSON이 아닌 본문을 무시하므로 화면 동작은 같습니다.
- 배포 결과와 같은 환경에서 확인하려면 루트에서 `docker compose up --build`로 통합 이미지를 띄웁니다. 이때는 같은 출처에서 서빙되므로 CORS가 필요 없습니다.
