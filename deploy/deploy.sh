#!/bin/bash
# HIStudy 서버 배포. CI가 GitHub Release에 올린 jar를 받아 교체하고, 헬스체크에 실패하면 되돌린다.
# 서버가 직접 가져가므로(pull) 외부에서 서버로 들어오는 접속도, sudo도 필요 없다.
# 설정은 같은 폴더의 deploy.env (docs/deploy.md 참고).
#
#   ./deploy.sh --check      설정만 점검
#   ./deploy.sh --poll       새 버전이 있으면 배포 (crontab에서 실행). 보류 중이면 아무것도 안 함
#   ./deploy.sh <버전>       특정 버전 배포 (운영은 v 태그) 후 자동 배포 보류
#   ./deploy.sh --rollback   직전 버전으로 되돌리고 자동 배포 보류
#   ./deploy.sh --resume     보류를 풀고 최신 버전으로 배포
set -euo pipefail
trap '' HUP   # SSH가 끊겨도 교체·기록 도중에 멈추지 않게

base=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=/dev/null
# set -a: deploy.env의 값(ACTIVE_PROFILE, HOST_PORT, CONFIG_PATH 등)이 docker compose에도 전달되게
if [ -f "$base/deploy.env" ]; then set -a; . "$base/deploy.env"; set +a; fi
CHANNEL=${CHANNEL:?deploy.env에 CHANNEL=prod 또는 CHANNEL=dev 필요}
RESTART=${RESTART:-systemd}               # systemd: 프로세스 종료 → systemd가 재기동 | compose: docker compose 재생성
SERVICE=${SERVICE:-histudy}
PROFILE=${PROFILE:-$CHANNEL}
HEALTH_URL=${HEALTH_URL:-http://localhost:${HOST_PORT:-8080}/}
COMPOSE_FILE=${COMPOSE_FILE:-$base/compose.dev.yml}
if [ "$RESTART" = compose ]; then
  LIVE_JAR=$base/live/histudy.jar         # compose.dev.yml이 ./live를 마운트
else
  LIVE_JAR=${LIVE_JAR:?deploy.env에 서비스 ExecStart가 실행하는 jar 경로 LIVE_JAR 필요}
fi
releases_url=https://github.com/HandongSF/histudy/releases
releases=$base/releases
hold=$base/HOLD
keep=5
DISCORD_WEBHOOK_URL=${DISCORD_WEBHOOK_URL:-}
discord_url_re='^https://[^[:space:]"\]+$'

log() { echo "[$(date '+%F %T')] $*"; }
die() { log "ERROR: $*" >&2; exit 1; }
prop() { systemctl show "$SERVICE" -p "$1" --value; }
current() { cat "$releases/CURRENT" 2>/dev/null || true; }
# compose.dev.yml의 ./live가 COMPOSE_FILE의 위치와 관계없이 이 폴더의 live/(LIVE_JAR)를 가리키게 한다.
compose() { docker compose --project-directory "$base" -f "$COMPOSE_FILE" "$@"; }

json_escape() {
  shopt -u patsub_replacement 2>/dev/null || true
  local s=${1:-}
  s=${s//\\/\\\\}
  s=${s//\"/\\\"}
  s=${s//$'\n'/\\n}
  s=${s//$'\r'/\\r}
  s=${s//$'\t'/\\t}
  printf '%s' "$s"
}

is_git_ref() {
  [[ ${1:-} =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ || ${1:-} =~ ^[0-9a-f]{7,40}$ ]]
}

# $1=from_ref, $2=to_ref (최신 커밋순 최대 10건, 초과 시 … 외 N건)
format_commits() {
  local total line out=""
  total=$(git -C "$base" rev-list --count "$1..$2" 2>/dev/null) || return 0
  [ "${total:-0}" -gt 0 ] || return 0
  while IFS= read -r line; do
    line=${line%"${line##*[![:space:]]}"}
    [ -n "$line" ] || continue
    if [ -n "$out" ]; then out+=$'\n'; fi
    out+="- $line"
  done < <(git -C "$base" log -n 10 --format='%<(100,trunc)%s' "$1..$2" 2>/dev/null | tr -d '\000-\010\013\014\016-\037')
  [ -n "$out" ] || return 0
  if [ "$total" -gt 10 ]; then
    out+=$'\n'"… 외 $((total - 10))건"
  fi
  printf '%s' "$out"
  return 0
}

# $1=prev, $2=target, $3=deploy|auto_rollback|critical
commit_summary() {
  local prev=${1:-} target=${2:-} ctx=${3:-deploy} commits=""
  is_git_ref "$prev" && is_git_ref "$target" && [ "$prev" != "$target" ] || return 0
  git -C "$base" rev-parse --is-inside-work-tree >/dev/null 2>&1 || return 0
  if ! git -C "$base" rev-parse --verify --quiet "$prev^{commit}" >/dev/null 2>&1 \
     || ! git -C "$base" rev-parse --verify --quiet "$target^{commit}" >/dev/null 2>&1; then
    GIT_TERMINAL_PROMPT=0 git -C "$base" -c http.lowSpeedLimit=1 -c http.lowSpeedTime=5 \
      fetch --quiet --tags --no-recurse-submodules origin >/dev/null 2>&1 || true
  fi
  git -C "$base" rev-parse --verify --quiet "$prev^{commit}" >/dev/null 2>&1 || return 0
  git -C "$base" rev-parse --verify --quiet "$target^{commit}" >/dev/null 2>&1 || return 0
  case $ctx in
    deploy)
      commits=$(format_commits "$prev" "$target")
      if [ -n "$commits" ]; then
        printf '%s' "$commits"
      else
        commits=$(format_commits "$target" "$prev")
        [ -z "$commits" ] || printf '**되돌린 변경**\n%s' "$commits"
      fi ;;
    auto_rollback)
      commits=$(format_commits "$prev" "$target")
      if [ -n "$commits" ]; then
        printf '**되돌린 변경**\n%s' "$commits"
      else
        commits=$(format_commits "$target" "$prev")
        [ -z "$commits" ] || printf '**시도한 롤백 변경**\n%s' "$commits"
      fi ;;
    critical)
      commits=$(format_commits "$prev" "$target")
      [ -n "$commits" ] || commits=$(format_commits "$target" "$prev")
      [ -z "$commits" ] || printf '**시도한 변경**\n%s' "$commits" ;;
  esac
  return 0
}

join_blocks() {
  local out="" b
  for b in "$@"; do
    [ -n "$b" ] || continue
    if [ -n "$out" ]; then out+=$'\n\n'; fi
    out+="$b"
  done
  printf '%s' "$out"
}

release_url() {
  if [[ $CHANNEL = prod && ${1:-} =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "$releases_url/tag/$1"
  fi
  return 0
}

# $1=color(10진), $2=title, $3=url(빈 값이면 생략), $4=description(실제 개행 포함 가능)
notify_discord() {
  [ -n "$DISCORD_WEBHOOK_URL" ] || return 0
  if ! [[ $DISCORD_WEBHOOK_URL =~ $discord_url_re ]]; then
    log "WARN: DISCORD_WEBHOOK_URL 형식이 올바르지 않아 알림을 건너뜀"
    return 0
  fi
  local title_esc desc_esc url_part="" desc_part="" ts payload code rc=0
  title_esc=$(json_escape "$2")
  [ -z "${3:-}" ] || url_part="\"url\":\"$3\","
  if [ -n "${4:-}" ]; then
    desc_esc=$(json_escape "$4")
    desc_part="\"description\":\"$desc_esc\","
  fi
  ts=$(date -u '+%Y-%m-%dT%H:%M:%SZ' 2>/dev/null) || ts=""
  payload="{\"username\":\"HIStudy\",\"embeds\":[{\"title\":\"$title_esc\",${url_part}${desc_part}\"color\":$1${ts:+,\"timestamp\":\"$ts\"}}]}"
  code=$(curl -s -o /dev/null --max-time 5 -w '%{http_code}' \
    -H 'Content-Type: application/json' \
    --data-raw "$payload" \
    -K <(printf 'url = "%s"\n' "$DISCORD_WEBHOOK_URL") 2>/dev/null) || rc=$?
  if [ "$rc" -ne 0 ]; then
    log "WARN: 디스코드 알림 전송 실패 (curl 종료 코드 $rc)"
  elif [[ $code != 2?? ]]; then
    log "WARN: 디스코드 알림 전송 실패 (HTTP $code)"
  fi
  return 0
}

# 서비스가 실제로 켜는 Spring 프로필 목록. Spring 우선순위대로 --인자 > -D 시스템 속성 > 환경 변수.
active_profiles() {   # $1 = ExecStart, $2 = Environment
  local v
  v=$(grep -oE -e '--spring\.profiles\.active=[^ ;"]*' <<<"$1" | tail -n1) \
    || v=$(grep -oE -e '-Dspring\.profiles\.active=[^ ;"]*' <<<"$1" | tail -n1) \
    || v=$(grep -oE -e '(^|[ "])SPRING_PROFILES_ACTIVE=[^ "]*' <<<"$2" | tail -n1) \
    || true
  echo "${v#*=}"
}

check() {
  local user restart exec wd env delay profiles
  if [ "$RESTART" = compose ]; then
    compose config -q || die "$COMPOSE_FILE 를 읽을 수 없음"
  elif [ "$RESTART" = systemd ]; then
    # sudo 없이 재시작하려면 systemd가 '내' 프로세스를 다시 띄워 줘야 한다.
    user=$(prop User); restart=$(prop Restart); exec=$(prop ExecStart); wd=$(prop WorkingDirectory)
    env=$(prop Environment); delay=$(prop RestartUSec)
    [ "$user" = "$(id -un)" ] || [ "$user" = "$(id -u)" ] \
      || die "서비스 실행 계정이 '${user:-root}'라 $(id -un)이 종료할 수 없음"
    case $restart in
      always) sig=TERM ;;
      # Java는 SIGTERM을 받으면 정리한 뒤 종료 코드 143으로 끝나고, on-failure는 0이 아닌 코드면 다시 띄운다.
      # 143을 정상 종료로 등록한 유닛(SuccessExitStatus)에서는 다시 뜨지 않으므로 그때만 강제 종료한다.
      # MainPID가 java가 아니면(exec 없이 셸이 java를 띄움) 셸이 SIGTERM에 신호로 죽어 다시 뜨지 않으므로 역시 강제 종료한다.
      on-failure) if [[ " $(prop SuccessExitStatus) " == *" 143 "* ]] \
                    || [ "$(cat "/proc/$(prop MainPID)/comm" 2>/dev/null)" != java ]; then sig=KILL; else sig=TERM; fi ;;
      on-abnormal) sig=KILL ;;   # 종료 코드가 아니라 신호로 죽을 때만 다시 띄움
      *) die "Restart=$restart 라 종료 후 다시 뜨지 않음 (관리자에게 Restart=always 요청)" ;;
    esac
    check_jar "$exec"
    profiles=$(active_profiles "$exec" "$env")
    [[ ",$profiles," == *",$PROFILE,"* ]] \
      || die "서비스가 켜는 프로필이 '${profiles:-(없음)}'라 $PROFILE 이 아님 (ExecStart의 --spring.profiles.active 또는 Environment 확인)"
    # 1초 안에 죽는 jar를 100ms 간격으로 되살리면 10초에 5번 제한(StartLimitBurst)에 걸려 서비스가 멈춘다.
    # 그러면 sudo 없이는 다시 켤 수 없으므로 재시작 간격이 3초 이상인지 본다.
    [[ $delay =~ min || ( $delay =~ ^([0-9]+)s$ && ${BASH_REMATCH[1]} -ge 3 ) ]] \
      || die "RestartSec=$delay 가 너무 짧음 (관리자에게 RestartSec=5 요청)"
    # CI jar에는 설정이 없다. 없으면 기본값(H2 메모리 DB)으로 '정상 기동'해 버리므로 반드시 막는다.
    [ -f "${wd:-}/config/application-$PROFILE.yml" ] \
      || die "${wd:-(WorkingDirectory 없음)}/config/application-$PROFILE.yml 이 없음 (Spring Boot가 실행 폴더의 config/에서 읽음)"
  else
    die "RESTART는 systemd 또는 compose"
  fi
}

# ExecStart가 LIVE_JAR를 실행하는지 본다. 경로를 패턴(예: histudy-*.jar)으로 적은 유닛은 시작할 때
# 셸이 맞는 파일을 고르므로, 패턴에 맞는 파일이 LIVE_JAR 하나뿐이어야 한다(둘 이상이면 엉뚱한 jar가 뜬다).
check_jar() {
  local tok pat='' f
  # 한 줄씩 읽어야 패턴(*)이 비교 전에 실제 파일 이름으로 펼쳐지지 않는다.
  while read -r tok; do
    # shellcheck disable=SC2053  # tok는 패턴으로 비교한다
    if [[ $LIVE_JAR == $tok ]]; then pat=$tok; break; fi
  done < <(grep -oE '[^ ;=()]+\.jar' <<<"$1")
  [ -n "$pat" ] || die "ExecStart가 $LIVE_JAR 를 실행하지 않음: $1"
  # 배포 기록이 있으면 배포·롤백이 LIVE_JAR를 다시 놓으므로 처음 실행할 때만 요구한다.
  [ -f "$LIVE_JAR" ] || [ -n "$(current)" ] || die "$LIVE_JAR 가 없음 (처음이면 지금 실행 중인 jar의 이름을 이것으로 바꿀 것)"
  for f in $pat; do
    [ -e "$f" ] || continue   # 맞는 파일이 없으면 패턴이 그대로 남는다
    [ "$f" = "$LIVE_JAR" ] || die "$pat 에 맞는 파일이 $LIVE_JAR 말고도 있음: $f (지우거나 옮길 것)"
  done
}

restart_and_check() {
  local old='' new
  if [ "$RESTART" = compose ]; then
    # if 조건 안에서 호출되어 set -e가 꺼지므로 실패를 직접 돌려준다.
    compose up -d --force-recreate || return 1
  else
    old=$(prop MainPID)
    if [ "$old" != 0 ]; then
      kill -"$sig" "$old" || return 1
    elif [ "$(prop ActiveState)" != activating ]; then
      return 1   # 멈춰 있고 재시작 예정도 없음
    fi           # activating: 직전 jar가 죽어 systemd가 RestartSec 뒤 다시 띄우는 중이니 그대로 기다린다
  fi
  for _ in $(seq 60); do          # 최대 약 3분
    sleep 3
    if [ -n "$old" ]; then        # 죽어 가는 옛 프로세스의 응답을 성공으로 착각하지 않게
      [ "$(prop ActiveState)" != failed ] || return 1   # systemd가 재시작을 포기함
      new=$(prop MainPID); { [ "$new" != 0 ] && [ "$new" != "$old" ]; } || continue
    fi
    # 기동 중 연결 실패는 로그에 남기지 않음
    if curl -fs -o /dev/null --max-time 5 "$HEALTH_URL"; then log "기동 확인"; return 0; fi
  done
  return 1
}

# 실행 중인 JVM은 옛 파일을 계속 쥐고 있으므로 덮어쓰지 않고 mv로 바꿔 끼운다.
activate() { mkdir -p "$(dirname "$LIVE_JAR")" && install -m 644 "$1" "$LIVE_JAR.new" && mv -f "$LIVE_JAR.new" "$LIVE_JAR"; }

# $1의 version.txt를 읽어 ver를 정하고, 처음 보는 버전이면 jar를 받아 체크섬을 검증한다.
fetch() {
  local url=$1 sum tmp res code
  res=$(curl -sSL --max-time 30 -w '\n%{http_code}' "$url/version.txt") || die "version.txt를 받지 못함: $url"
  code=${res##*$'\n'}
  if [ "$code" = 404 ] && [ "$url" = "$(latest_url)" ] && ! release_exists; then
    # 이 채널의 첫 릴리스(운영은 첫 vX.Y.Z) 전. crontab 로그를 2분마다 채우지 않게 poll은 조용히 끝낸다.
    # 릴리스는 있는데 파일만 없으면(UI에서 직접 만든 릴리스 등) 아래에서 오류로 남긴다.
    [ "$mode" = --poll ] && exit 0
    die "아직 $CHANNEL 릴리스가 없음: $url"
  fi
  [ "$code" = 200 ] || die "version.txt를 받지 못함 (HTTP $code): $url"
  read -r ver sum <<<"${res%$'\n'*}" || true
  [[ $ver =~ ^[A-Za-z0-9._-]+$ && $sum =~ ^[0-9a-f]{64}$ ]] || die "version.txt 형식이 잘못됨: $url"
  if [ -f "$releases/$ver.jar" ] && echo "$sum  $releases/$ver.jar" | sha256sum -c --quiet - >/dev/null 2>&1; then return 0; fi
  tmp=$(mktemp "$releases/.download.XXXXXX")
  if ! curl -fsSL --max-time 600 -o "$tmp" "$url/histudy.jar" || ! echo "$sum  $tmp" | sha256sum -c --quiet -; then
    rm -f "$tmp"; die "jar 다운로드 또는 체크섬 실패 (업로드 중일 수 있으니 다음 주기에 다시 시도)"
  fi
  chmod 644 "$tmp" && mv "$tmp" "$releases/$ver.jar"
  log "받음: $ver"
}

# 이 채널이 가져갈 릴리스가 GitHub에 있는지. 확인하지 못하면(네트워크 등) 있다고 보고 오류를 남기게 한다.
release_exists() {
  local res
  if [ "$CHANNEL" = prod ]; then
    # 최신 릴리스가 있으면 /releases/tag/<버전>으로, 없으면 /releases로 넘어간다.
    res=$(curl -sS -o /dev/null --max-time 30 -w '%{redirect_url}' "$releases_url/latest") || return 0
    [[ $res == */releases/tag/* ]]
  else
    res=$(curl -sS -o /dev/null --max-time 30 -w '%{http_code}' "$releases_url/tag/dev") || return 0
    [ "$res" != 404 ]
  fi
}

latest_url() { [ "$CHANNEL" = prod ] && echo "$releases_url/latest/download" || echo "$releases_url/download/dev"; }

switch_to() {   # $1 = releases 안의 버전 이름
  local prev prefix="" url ver_desc="" commits="" desc
  prev=$(current)
  [ "$1" != "$prev" ] || { log "이미 $1 실행 중"; return 0; }
  if [ "$RESTART" = systemd ] && [ "$(prop MainPID)" = 0 ]; then
    die "서비스가 실행 중이 아니라 배포하지 않음 (sudo 없이는 켤 수 없으므로 관리자 필요)"
  fi
  [ "$CHANNEL" = prod ] || prefix="[$CHANNEL] "
  url=$(release_url "$1")
  [ -z "$prev" ] || ver_desc='`'"$prev"'` → `'"$1"'`'
  log "배포 시작: ${prev:-(없음)} → $1"
  activate "$releases/$1.jar"
  if restart_and_check; then
    echo "$1" > "$releases/CURRENT"
    if [ -n "$prev" ]; then echo "$prev" > "$releases/PREVIOUS"; fi
    prune; log "배포 완료: $1"
    [ -z "$DISCORD_WEBHOOK_URL" ] || commits=$(commit_summary "$prev" "$1" deploy)
    case ${mode:-} in
      --poll|--resume)
        desc=$(join_blocks "$ver_desc" "$commits")
        notify_discord 3066993 "${prefix}$1 배포 완료" "$url" "$desc" ;;
      --rollback)
        desc=$(join_blocks "$ver_desc" "$commits" "자동 배포 보류 중")
        notify_discord 15105570 "${prefix}$1 수동 롤백" "$url" "$desc" ;;
      *)
        desc=$(join_blocks "$ver_desc" "$commits" "자동 배포 보류 중")
        notify_discord 3447003 "${prefix}$1 수동 배포" "$url" "$desc" ;;
    esac
  else
    # 복구가 도중에 끊겨도 같은 버전을 다음 주기에 또 시도하지 않게 먼저 보류한다.
    touch "$hold"
    if [ -z "$prev" ]; then
      desc=$(join_blocks "헬스체크 실패, 되돌릴 이전 버전 없음" "자동 배포 보류 중 · **즉시 서버 확인 필요**")
      notify_discord 15548997 "${prefix}$1 배포/롤백 실패" "$url" "$desc"
      die "헬스체크 실패, 되돌릴 이전 버전 없음. 자동 배포를 보류함"
    fi
    log "헬스체크 실패 → $prev 로 롤백"
    if ! activate "$releases/$prev.jar"; then
      [ -z "$DISCORD_WEBHOOK_URL" ] || commits=$(commit_summary "$prev" "$1" critical)
      desc=$(join_blocks "$prev jar를 되돌려 놓지 못함" "$commits" "자동 배포 보류 중 · **즉시 서버 확인 필요**")
      notify_discord 15548997 "${prefix}$1 배포/롤백 실패" "$url" "$desc"
      die "$prev jar를 되돌려 놓지 못함(디스크 공간 등). 자동 배포를 보류함. 즉시 서버 확인 필요"
    fi
    if ! restart_and_check; then
      [ -z "$DISCORD_WEBHOOK_URL" ] || commits=$(commit_summary "$prev" "$1" critical)
      desc=$(join_blocks "롤백 후에도 기동 실패" "$commits" "자동 배포 보류 중 · **즉시 서버 확인 필요**")
      notify_discord 15548997 "${prefix}$1 배포/롤백 실패" "$url" "$desc"
      die "롤백 후에도 기동 실패. 자동 배포를 보류함. 즉시 서버 로그 확인 필요"
    fi
    [ -z "$DISCORD_WEBHOOK_URL" ] || commits=$(commit_summary "$prev" "$1" auto_rollback)
    desc=$(join_blocks "헬스체크 실패로 복구됨" "$commits" "자동 배포 보류 중")
    notify_discord 15105570 "${prefix}$1 배포 실패 → $prev 자동 롤백" "$url" "$desc"
    die "배포 실패, $prev 로 복구하고 자동 배포를 보류함 (원인 수정 후 --resume)"
  fi
}

prune() {
  local keep_cur keep_prev f
  keep_cur=$(current); keep_prev=$(cat "$releases/PREVIOUS" 2>/dev/null || true)
  ls -1t "$releases"/*.jar | tail -n +$((keep + 1)) | while read -r f; do
    case $(basename "$f" .jar) in "$keep_cur"|"$keep_prev") ;; *) rm -f "$f" ;; esac
  done
}

[ $# -eq 1 ] || die "사용법: $0 --check | --poll | --rollback | --resume | <버전>"
mode=$1
mkdir -p "$releases"
exec 9>"$base/.deploy.lock"
if ! flock -n 9; then
  [ "$1" = --poll ] && exit 0
  die "다른 배포가 진행 중"
fi

rm -f "$releases"/.download.*   # 중단된 다운로드 정리
check
case $1 in
  --check)
    discord_state=꺼짐
    if [ -n "$DISCORD_WEBHOOK_URL" ]; then
      [[ $DISCORD_WEBHOOK_URL =~ $discord_url_re ]] \
        || die "DISCORD_WEBHOOK_URL 형식이 올바르지 않음 (https://로 시작해야 함)"
      discord_state=켜짐
    fi
    log "점검 통과 (CHANNEL=$CHANNEL RESTART=$RESTART 현재=$(current)${sig:+ 재시작 신호=SIG$sig} 디스코드=$discord_state)"
    exit 0 ;;
  --poll) [ ! -f "$hold" ] || exit 0 ;;
  --resume) rm -f "$hold"; log "자동 배포 보류 해제" ;;
esac

# 첫 실행: 지금 돌고 있는 jar를 되돌릴 대상으로 보관
if [ -z "$(current)" ]; then
  if [ -f "$LIVE_JAR" ]; then
    install -m 644 "$LIVE_JAR" "$releases/initial.jar"
  elif [ "$RESTART" = compose ]; then
    # 루트 docker-compose.yml로 띄운 기존 컨테이너는 jar를 이미지 안(/webapp/app.jar)에 갖고 있다.
    cid=$(compose ps -q histudy-be)
    if [ -z "$cid" ] || ! docker cp "$cid:/webapp/app.jar" "$releases/initial.jar" || ! chmod 644 "$releases/initial.jar"; then
      die "기존 컨테이너에서 jar를 꺼내지 못함. 되돌릴 대상이 없으니 docs/deploy.md의 새 서버 절차를 따를 것"
    fi
  fi
  if [ -f "$releases/initial.jar" ]; then echo initial > "$releases/CURRENT"; fi
fi

case $1 in
  --poll|--resume)
    fetch "$(latest_url)"
    [ "$ver" = "$(current)" ] || switch_to "$ver" ;;
  --rollback)
    prev=$(cat "$releases/PREVIOUS" 2>/dev/null) || die "되돌릴 이전 버전 없음"
    touch "$hold"
    switch_to "$prev"
    log "자동 배포를 보류함. 다시 최신 버전을 받으려면 --resume" ;;
  -*) die "알 수 없는 옵션: $1" ;;
  *)
    [[ $1 =~ ^[A-Za-z0-9._-]+$ ]] || die "버전 형식이 잘못됨: $1"
    if [ ! -f "$releases/$1.jar" ]; then
      [ "$CHANNEL" = prod ] || die "개발 서버는 최신 빌드와 받아 둔 버전만 배포 가능: $(cd "$releases" && echo *.jar)"
      fetch "$releases_url/download/$1"
      [ "$ver" = "$1" ] || die "릴리스 $1 의 version.txt가 $ver 를 가리킴"
    fi
    touch "$hold"
    switch_to "$1"
    log "자동 배포를 보류함. 다시 최신 버전을 받으려면 --resume" ;;
esac
