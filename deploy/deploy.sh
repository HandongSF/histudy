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

base=$(cd "$(dirname "$0")" && pwd)
# shellcheck source=/dev/null
if [ -f "$base/deploy.env" ]; then . "$base/deploy.env"; fi
CHANNEL=${CHANNEL:?deploy.env에 CHANNEL=prod 또는 CHANNEL=dev 필요}
RESTART=${RESTART:-systemd}               # systemd: 프로세스 종료 → systemd가 재기동 | compose: docker compose 재생성
SERVICE=${SERVICE:-histudy}
PROFILE=${PROFILE:-$CHANNEL}
HEALTH_URL=${HEALTH_URL:-http://localhost:8080/}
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

log() { echo "[$(date '+%F %T')] $*"; }
die() { log "ERROR: $*" >&2; exit 1; }
prop() { systemctl show "$SERVICE" -p "$1" --value; }
current() { cat "$releases/CURRENT" 2>/dev/null || true; }

check() {
  local user restart exec wd
  if [ "$RESTART" = compose ]; then
    docker compose -f "$COMPOSE_FILE" config -q || die "$COMPOSE_FILE 를 읽을 수 없음"
  elif [ "$RESTART" = systemd ]; then
    # sudo 없이 재시작하려면 systemd가 '내' 프로세스를 다시 띄워 줘야 한다.
    user=$(prop User); restart=$(prop Restart); exec=$(prop ExecStart); wd=$(prop WorkingDirectory)
    [ "$user" = "$(id -un)" ] || die "서비스 실행 계정이 '${user:-root}'라 $(id -un)이 종료할 수 없음"
    case $restart in
      always) sig=TERM ;;
      on-failure|on-abnormal) sig=KILL ;;   # 정상 종료(TERM)는 재기동하지 않으므로 KILL
      *) die "Restart=$restart 라 종료 후 다시 뜨지 않음 (관리자에게 Restart=always 요청)" ;;
    esac
    grep -qF "$LIVE_JAR" <<<"$exec" || die "ExecStart가 $LIVE_JAR 를 쓰지 않음: $exec"
    # CI jar에는 설정이 없다. 없으면 기본값(H2 메모리 DB)으로 '정상 기동'해 버리므로 반드시 막는다.
    [ -f "${wd:-}/config/application-$PROFILE.yml" ] \
      || die "${wd:-(WorkingDirectory 없음)}/config/application-$PROFILE.yml 이 없음 (Spring Boot가 실행 폴더의 config/에서 읽음)"
  else
    die "RESTART는 systemd 또는 compose"
  fi
}

restart_and_check() {
  local old='' new
  if [ "$RESTART" = compose ]; then
    docker compose -f "$COMPOSE_FILE" up -d --force-recreate
  else
    old=$(prop MainPID)
    [ "$old" != 0 ] || die "서비스가 실행 중이 아님 (systemd가 다시 띄우지 않으므로 관리자 필요)"
    kill -"$sig" "$old"
  fi
  for _ in $(seq 60); do          # 최대 약 3분
    sleep 3
    if [ -n "$old" ]; then        # 죽어 가는 옛 프로세스의 응답을 성공으로 착각하지 않게
      new=$(prop MainPID); { [ "$new" != 0 ] && [ "$new" != "$old" ]; } || continue
    fi
    if curl -fsS -o /dev/null --max-time 5 "$HEALTH_URL"; then log "기동 확인"; return 0; fi
  done
  return 1
}

# 실행 중인 JVM은 옛 파일을 계속 쥐고 있으므로 덮어쓰지 않고 mv로 바꿔 끼운다.
activate() { mkdir -p "$(dirname "$LIVE_JAR")" && cp "$1" "$LIVE_JAR.new" && mv -f "$LIVE_JAR.new" "$LIVE_JAR"; }

# $1의 version.txt를 읽어 ver를 정하고, 처음 보는 버전이면 jar를 받아 체크섬을 검증한다.
fetch() {
  local url=$1 sum tmp
  read -r ver sum < <(curl -fsSL --max-time 30 "$url/version.txt") || die "version.txt를 받지 못함: $url"
  [[ $ver =~ ^[A-Za-z0-9._-]+$ && $sum =~ ^[0-9a-f]{64}$ ]] || die "version.txt 형식이 잘못됨: $url"
  [ -f "$releases/$ver.jar" ] && return 0
  tmp=$(mktemp "$releases/.download.XXXXXX")
  if ! curl -fsSL --max-time 600 -o "$tmp" "$url/histudy.jar" || ! echo "$sum  $tmp" | sha256sum -c --quiet -; then
    rm -f "$tmp"; die "jar 다운로드 또는 체크섬 실패 (업로드 중일 수 있으니 다음 주기에 다시 시도)"
  fi
  mv "$tmp" "$releases/$ver.jar"
  log "받음: $ver"
}

latest_url() { [ "$CHANNEL" = prod ] && echo "$releases_url/latest/download" || echo "$releases_url/download/dev"; }

switch_to() {   # $1 = releases 안의 버전 이름
  local prev; prev=$(current)
  [ "$1" != "$prev" ] || { log "이미 $1 실행 중"; return 0; }
  log "배포 시작: ${prev:-(없음)} → $1"
  activate "$releases/$1.jar"
  if restart_and_check; then
    echo "$1" > "$releases/CURRENT"
    if [ -n "$prev" ]; then echo "$prev" > "$releases/PREVIOUS"; fi
    prune; log "배포 완료: $1"
  else
    [ -n "$prev" ] || die "헬스체크 실패, 되돌릴 이전 버전 없음"
    log "헬스체크 실패 → $prev 로 롤백"
    activate "$releases/$prev.jar"
    restart_and_check || die "롤백 후에도 기동 실패. 즉시 서버 로그 확인 필요"
    touch "$hold"   # 같은 버전을 다음 주기에 또 시도하지 않게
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
mkdir -p "$releases"
exec 9>"$base/.deploy.lock"
if ! flock -n 9; then
  [ "$1" = --poll ] && exit 0
  die "다른 배포가 진행 중"
fi

check
case $1 in
  --check) log "점검 통과 (CHANNEL=$CHANNEL RESTART=$RESTART 현재=$(current))"; exit 0 ;;
  --poll) [ ! -f "$hold" ] || exit 0 ;;
  --resume) rm -f "$hold"; log "자동 배포 보류 해제" ;;
esac

# 첫 실행: 지금 돌고 있는 jar를 되돌릴 대상으로 보관
if [ -z "$(current)" ] && [ -f "$LIVE_JAR" ]; then
  cp "$LIVE_JAR" "$releases/initial.jar" && echo initial > "$releases/CURRENT"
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
