#!/usr/bin/env bash
set -euo pipefail
umask 077
export TZ=Asia/Seoul

config_dir=/etc/codyverse/backup
bucket=codyverse-db-backups
database=codyverse
lock=/run/codyverse-deploy.lock
kind=${1:-daily}

# 정기 백업의 종료 결과만 전송한다. 배포 전 백업으로 예약 누락을 가리지 않는다.
if [[ "$kind" == notify ]]; then
  url_file="$config_dir/healthchecks.url"
  if [[ ! -s "$url_file" ]]; then
    echo "알림 실패: Healthchecks 주소 파일이 없거나 비어 있습니다." >&2
    exit 1
  fi
  url=$(<"$url_file")
  if [[ ! "$url" =~ ^https://hc-ping\.com/[[:xdigit:]]{8}-[[:xdigit:]]{4}-[[:xdigit:]]{4}-[[:xdigit:]]{4}-[[:xdigit:]]{12}/?$ ]]; then
    echo "알림 실패: Healthchecks의 UUID 방식 Ping URL을 확인하세요." >&2
    exit 1
  fi
  url=${url%/}
  if [[ "${SERVICE_RESULT:?systemd 종료 결과가 필요합니다}" != success ]]; then
    url+=/fail
  fi

  # 주소가 프로세스 인수나 오류 로그에 노출되지 않도록 표준 입력으로 전달한다.
  if ! reply=$(printf 'url = "%s"\n' "$url" |
    curl -q --config - --silent --fail --connect-timeout 4 --max-time 10 --retry 2); then
    echo "Healthchecks 전송 실패: 백업 결과=$SERVICE_RESULT" >&2
    exit 1
  fi
  if [[ "$reply" != OK ]]; then
    echo "Healthchecks 응답 오류: 연결한 체크의 주소와 상태를 확인하세요." >&2
    exit 1
  fi
  echo "Healthchecks 전송 성공: 백업 결과=$SERVICE_RESULT"
  exit 0
fi

# 배포 스크립트는 같은 잠금을 잡고 서버 교체와 기동 확인까지 유지한다.
# exec 9>>/run/codyverse-deploy.lock
# flock -w 1800 9 || exit 1
# /usr/local/sbin/codyverse-backup pre-deploy || exit 1
case "$kind" in
  daily)
    exec 9>>"$lock"
    ;;
  pre-deploy)
    if [[ ! /proc/self/fd/9 -ef "$lock" ]]; then
      echo "배포 스크립트에서 $lock 파일을 9번으로 열어 잠근 뒤 실행하세요." >&2
      exit 1
    fi
    ;;
  *)
    echo "사용법: $0 [daily|pre-deploy]" >&2
    exit 2
    ;;
esac

if ! flock -w 1800 9; then
  echo "백업 실패: $kind 작업이 배포 잠금을 얻지 못했습니다." >&2
  exit 1
fi

cd /tmp
name="$kind-$(date +%Y%m%d-%H%M%S-%N).dump.age"
remote="r2:$bucket/$kind/$name"
workdir=$(mktemp -d /tmp/codyverse-backup.XXXXXXXX)
archive="$workdir/$name"
stage=준비

cleanup() {
  local status=$?
  if (( status != 0 )); then
    echo "백업 실패: 단계=$stage 대상=$remote 종료코드=$status" >&2
  fi
  rm -f -- "$archive"
  rmdir -- "$workdir"
}
trap cleanup EXIT

stage=덤프·암호화
echo "백업 시작: DB=$database 대상=$remote"
runuser -u postgres -- pg_dump --no-password -Fc -d "$database" |
  age -R "$config_dir/backup.pub" -o "$archive"

stage=체크섬
bytes=$(stat -c %s "$archive")
checksum=$(sha256sum < "$archive")
echo "암호화 완료: 크기=$bytes SHA256=${checksum%% *}"

stage=R2업로드
rclone --config "$config_dir/rclone.conf" copyto --immutable "$archive" "$remote"

stage=R2검증
downloaded=$(rclone --config "$config_dir/rclone.conf" cat "$remote" | sha256sum)
if [[ "$checksum" != "$downloaded" ]]; then
  echo "R2에서 읽은 파일의 SHA256이 원본과 다릅니다." >&2
  exit 1
fi

echo "R2 대조 성공: $remote"
