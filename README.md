# 인천T2 발렛 대기순번 알리미 (Android)

`valet.amanopark.co.kr`의 **대기순번 확인** 페이지가 호출하는 API를 주기적으로 조회해
현재 대기순번을 **상단 알림에 상시 표시**하고, 순번이 바뀌면 **소리/진동 알림**을 띄우는 앱입니다.

## 동작 방식
- 조회 API: `GET https://api.amanopark.co.kr/api/web/booking/waitlist?carNumber=…&phone=…&limit=10&offset=0`
  (웹페이지가 쓰는 공개 API 그대로, 로그인/토큰 불필요)
- 휴대폰번호는 사이트와 똑같이 **숫자만** 전송합니다. (`010-1234-5678` → `01012345678`)
- 포그라운드 서비스 + `AlarmManager(setExactAndAllowWhileIdle)` 로 설정한 주기마다 조회합니다.
- 상시 알림(무음 채널): `내 대기순번: N번` + 출국일/예약유형/조회시각
- 변동 알림(소리 채널): 순번 변경, 대기 내역 사라짐(예약 확정 가능성), 상태 변경(만료/취소)
- 알림의 **지금 조회 / 중지** 버튼, 재부팅 후 자동 재시작(모니터링 중이었다면) 지원

## 새로고침 주기
- 화면의 **새로고침 주기** 행 또는 우측 상단 메뉴 → **새로고침 주기 설정**
- 1/2/3/5/10/15/30/60분 또는 직접 입력(1~1440분). 모니터링 중에 바꾸면 즉시 새 주기로 재예약됩니다.

## 순번 기록 그래프
- 조회에 성공할 때마다 각 대기 건의 순번을 `files/history.jsonl` 에 기록합니다 (30일 보관, 최대 6만 줄).
- 메인 화면의 **순번 기록 그래프 보기** 또는 메뉴 → **순번 기록 그래프**: 6시간/24시간/7일/전체 범위로 시간별 순번 꺽은선 그래프,
  대기 건(출국일·유형)별 색상 구분, 터치하면 해당 시각의 순번 툴팁, 변동량·시간당 변화·1번까지의 단순 추정치 표시.
- 그래프 화면 메뉴에서 기록을 삭제할 수 있습니다.

## 자동 업데이트
- 앱은 GitHub Releases(`https://api.github.com/repos/<owner>/<repo>/releases/latest`)의 최신 태그와 자기 버전을 비교합니다.
  - 앱을 열 때 하루 1회, 백그라운드 서비스에서 6시간마다 확인
  - 새 버전이 있으면 알림 → 탭하면 APK를 내려받고 시스템 설치 화면을 띄움
  - 메뉴 → **업데이트 확인**으로 수동 확인도 가능
- 스토어 밖에서 설치한 앱은 안드로이드 정책상 **마지막 "설치" 버튼은 사용자가 눌러야** 합니다.
  처음 한 번 "이 출처의 앱 허용"(알 수 없는 앱 설치)을 켜 달라는 안내가 나옵니다.
- 업데이트는 **같은 서명 키**로 빌드되어야 설치됩니다. `release.keystore` 와 `keystore.properties` 를 꼭 백업하세요
  (잃으면 기존 앱을 지우고 다시 설치해야 함). 이 두 파일은 git에 올라가지 않습니다.

### 새 버전 배포 방법
1. 코드 수정 후 PowerShell 에서
   ```powershell
   .\release.ps1 1.2.0
   ```
   → 커밋 + 태그 `v1.2.0` 푸시
2. GitHub Actions(`.github/workflows/release.yml`)가 서명된 APK를 빌드해 **Release v1.2.0**에 `AmanoWaitlist.apk`로 첨부
3. 휴대폰의 앱이 다음 확인 시점에 새 버전을 감지해 알림을 띄움

GitHub Actions 에 필요한 Secrets: `KEYSTORE_BASE64`(release.keystore 를 base64 인코딩), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`
(저장소 생성 시 자동으로 등록됩니다. 재등록은 `gh secret set <이름>`).

## 설치
1. GitHub Releases 의 최신 `AmanoWaitlist.apk` 를 휴대폰에 내려받아 설치 (또는 `adb install -r AmanoWaitlist.apk`)
2. 앱 실행 → 차량번호, 휴대폰번호 입력, 새로고침 주기 선택 → **모니터링 시작**
3. 알림 권한 허용, **배터리 최적화 제외** 버튼으로 백그라운드 조회를 안정화
   (삼성 기기는 설정 > 배터리 > 백그라운드 사용 제한 목록에서 이 앱을 "제한 없음"으로)

## 로컬 빌드
- JDK 17, Android SDK 34 필요 (`local.properties` 의 `sdk.dir`)
- `gradlew.bat assembleRelease` → `app/build/outputs/apk/release/app-release.apk`
- 버전은 환경변수 `APP_VERSION`(없으면 build.gradle.kts 의 기본값), 업데이트 저장소는 `UPDATE_REPO`(기본 `sughua-hash/amano-waitlist`)

## 파일 구조
- `MainActivity.kt` – 입력 화면, 메뉴(주기 설정/업데이트 확인), 시작/중지, 권한 요청
- `WaitlistService.kt` – 포그라운드 서비스, 주기 조회, 알림 갱신/변동 감지, 주기적 업데이트 확인
- `History.kt` – 조회 결과 시간별 기록(JSON Lines) 저장/정리
- `QueueChartView.kt` – 의존성 없는 Canvas 꺽은선 그래프 뷰
- `HistoryActivity.kt` – 기록 그래프 화면(기간 선택, 통계)
- `UpdateChecker.kt` – GitHub Releases 조회, APK 다운로드, 설치 화면 호출
- `WaitlistApi.kt` – 대기순번 API 호출 및 JSON 파싱
- `Notifications.kt` – 알림 채널/빌더
- `Prefs.kt` – 입력값·마지막 결과 저장
- `BootReceiver.kt` – 재부팅 후 재시작
- `.github/workflows/release.yml` – 태그 푸시 시 서명 빌드 + 릴리스 게시
