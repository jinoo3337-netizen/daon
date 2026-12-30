# 다온 현장 일정·지출 (daon-field-app)

현장에서 쓰는 지출 기록 · 일정 정리 안드로이드 앱입니다.
하나의 WebView 화면(`app/src/main/assets/index.html`)과 Android 브리지(`MainActivity.kt`)로 구성된 가벼운 네이티브 앱입니다.

- 패키지: `com.daonhaus.field`
- 최소 지원: Android 8.0 (API 26) / 대상: Android 14 (API 34)
- 권한: **`READ_CALENDAR`(폰 캘린더 읽기, 선택)만 사용** · 인터넷 권한 미사용 · 데이터는 기기 안(`localStorage` · 폰 캘린더)에서만 다룸
- 버전: **1.1.0** (`versionCode 2`)

## 기능

### 캘린더 자동 동기화 (v1.1.0)
- 앱을 열거나 **새로고침**을 누르면 폰 캘린더를 읽어 **캘린더에 등록된 지출**과 **다가오는 일정**을 갱신합니다.
- `READ_CALENDAR` 권한이 없으면 상단에 **캘린더 동기화 허용하기** 배너가 뜨고, 처음 실행 때 한 번 런타임 권한을 요청합니다. (거절하면 설정 화면으로 안내)
- 지출 이벤트: 이름에 **`현장 지출`**이 들어간 캘린더를 우선 읽고, 없으면 보이는 캘린더 전체에서 제목·메모에 `지출`이 들어간 일정을 찾습니다. 최근 90일 ~ 향후 60일, 삭제되지 않은 이벤트만.
- 지출 메모 파싱 규칙(`ExpenseMemoParser.kt`): `합계`로 시작하는 줄 무시, 단위가 없으면 만 원(× 10,000), `원`을 붙이면 원 단위, 구분은 자재/인건비/식비/운반/장비/기타. 해석하지 못한 줄은 금액 0 · `금액 확인 필요`로 남깁니다.
- 앱에 직접 입력한 지출·일정과 캘린더 항목이 같은 내용이면 한 번만 합산하고 `캘린더에 있음` / `앱 입력과 동일` 태그로 알려 줍니다.
- 다가오는 일정: 지출 이벤트와 생일(생일 캘린더 포함)은 제외하고 오늘부터 60일 이내 일정을 표시합니다.

### 지출 탭
- 날짜 · 현장명(이전 현장 자동완성) · 구분(자재/인건비/식비/운반/장비/기타) · 항목/업체 · 금액(만 원 단위 입력 → 원 자동 환산)
- 합계 및 구분별 통계(앱 입력 + 캘린더 지출 합산), 현장 필터 칩, **+ 현장 추가**(새 현장 등록 → 현장명 자동 채움), 목록 추가/삭제
- **캘린더 지출 일정으로 보내기**: 날짜별로 묶어 `현장명 지출` 제목과 `자재 조명 20`, `인건비 ○○팀 200` 같은 메모가 채워진 캘린더 앱 추가 화면을 엽니다. (캘린더 앱에서 저장을 눌러야 등록)
- **메모 복사**, **CSV 공유** (카톡 · 메일 · 원드라이브 등 안드로이드 공유 시트)

### 일정 탭
- 제목 · 날짜 · 시작/종료 시간 · 장소 · 메모 저장
- 저장한 일정 목록에서 **캘린더에 등록하기**(알림 1시간 전, 60분)로 캘린더 앱 추가 화면 열기
- **다가오는 일정**: 폰 캘린더의 앞으로 60일 일정 표시

## APK 받기

GitHub **Releases**의 `latest` 태그에서 `daon-field-app.apk`를 내려받습니다.

1. 폰에서 APK 파일을 엽니다.
2. "출처를 알 수 없는 앱 설치"를 허용합니다.
3. 설치 후 홈 화면의 **다온 현장 일정·지출** 아이콘을 실행합니다.

## 서명 키

`signing/daon.jks`는 개인 사이드로드용 고정 키입니다(비밀번호는 `app/build.gradle`에 있음).
로컬 빌드와 GitHub Actions 빌드가 같은 키로 서명하므로, 새 APK를 이전 버전 위에 덮어 설치해 데이터를 유지할 수 있습니다.

## 빌드

### 자동 빌드 (GitHub Actions)

워크플로 정의는 **`ci/build-apk.yml`** 에 있습니다.
GitHub 웹에서 파일을 열어 경로만 `.github/workflows/build-apk.yml`로 옮기면(또는 `workflows` 쓰기 권한이 있는 토큰으로 푸시하면) 활성화됩니다.
활성화되면 `main` 푸시마다 APK를 빌드해 Artifact와 `latest` Release에 올립니다.

### 로컬 빌드

환경: JDK 17, Android SDK `platforms;android-34` / `build-tools;34.0.0`, Gradle 8.7 (AGP 8.5.2, Kotlin 1.9.24)

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk  (서명: signing/daon.jks)
```

## 구조

```
app/
  build.gradle
  src/main/
    AndroidManifest.xml
    java/com/daonhaus/field/MainActivity.kt   # WebView + AndroidBridge + 캘린더 읽기
    java/com/daonhaus/field/ExpenseMemoParser.kt  # 지출 메모 파서 (순수 Kotlin)
    assets/index.html                          # UI · 로컬 저장 · 로직
    res/                                       # 앱 이름 · 테마 · 벡터 아이콘
signing/daon.jks                               # 고정 사이드로드 서명 키
ci/build-apk.yml                               # GitHub Actions 워크플로 (→ .github/workflows/)
```

### AndroidBridge (JavaScript → Android)

| 메서드 | 동작 |
| --- | --- |
| `addCalendarEvent(title, startMillis, endMillis, location, description, reminderMinutes)` | `Intent.ACTION_INSERT` + `CalendarContract.Events.CONTENT_URI`로 캘린더 앱 추가 화면 열기 (알림 분 ≥ 1이면 60분 알림 설정) |
| `shareText(title, text)` | `Intent.ACTION_SEND` 공유 시트 |
| `copyToClipboard(text)` | 클립보드 복사 |
| `readCalendarData()` | 폰 캘린더를 읽어 JSON 문자열 반환 (`ok`, `hasPermission`, `expenseCalendarFound`, `expenses[]`, `schedules[]`, `sites[]`) |
| `hasCalendarPermission()` | `READ_CALENDAR` 권한 보유 여부 |
| `requestCalendarPermission()` | 권한 요청 (없으면 런타임 팝업, '다시 묻지 않음'이면 앱 설정 열기) |
| `requestCalendarSync()` | 권한 확인 → 팝업 요청 → 허용되면 `window.onCalendarSynced(json)` 콜백 |

네이티브 → JS 콜백: `window.onCalendarSynced(jsonString)`, `window.onNativeResume()`
