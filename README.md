# 다온 현장 일정·지출 (daon-field-app)

현장에서 쓰는 지출 기록 · 일정 정리 안드로이드 앱입니다.
하나의 WebView 화면(`app/src/main/assets/index.html`)과 Android 브리지(`MainActivity.kt`)로 구성된 가벼운 네이티브 앱입니다.

- 패키지: `com.daonhaus.field`
- 최소 지원: Android 8.0 (API 26) / 대상: Android 14 (API 34)
- 권한: **`READ_CALENDAR` · `WRITE_CALENDAR`(폰 캘린더 읽기·수정·삭제, 선택)** · 인터넷 권한 미사용 · 데이터는 기기 안(`localStorage` · 폰 캘린더)에서만 다룸
- 버전: **1.3.1** (`versionCode 6`)

## 기능

### 캘린더 지출 수정·삭제 + 달력 탭 (v1.3.0 · v1.3.1 수정)
- **v1.3.1 버그 수정**: 안드로이드 WebView 브리지는 Java 메서드의 인자 개수와 정확히 같이 호출해야 하는데, 브리지 호출이 항상 인자 3개로 넘겨 `deleteCalendarExpenseLine(eventId, oldLine)`(2개)이 실패해 `삭제하지 못했어요`가 뜨던 문제를 고쳤습니다(`callBridgeJson`이 인자 개수별로 직접 호출). 실패 토스트에는 원인 코드가 괄호로 함께 표시됩니다(예: `삭제하지 못했어요 (event_not_found)`).
- **캘린더에 등록된 지출의 줄마다 `수정` · `삭제` 버튼**: 캘린더에 등록된 지출 목록과 달력 탭의 날짜 상세 양쪽에 있습니다.
  - **수정**: 인라인 편집 폼(구분 · 항목 · 업체/메모 · 금액(만 원) · 결제방법 8종) → 저장하면 `ContentResolver`로 폰 캘린더 이벤트의 `DESCRIPTION`에서 그 줄을 바꾸고, 남은 품목 줄 전체를 다시 합산해 `합계 N원` 줄도 자동 재계산해 바로 저장합니다. (구글 캘린더와 자동 동기화)
  - **삭제**: 인라인 2단계 확인(`정말 삭제할까요?` · `취소`/`삭제`) → 그 줄을 지우고 합계를 다시 계산합니다. **남은 품목 줄이 0개면 이벤트 자체를 삭제**합니다(`일정도 지워져요` 안내). 밤 9시 통합장부 자동 반영이 삭제된 이벤트의 행도 정리합니다.
  - **폴백**: `WRITE_CALENDAR`가 거부되어 있으면 해당 일정을 **기본 캘린더 앱에서 열어** 직접 고치거나 지우게 합니다(`Intent.ACTION_VIEW`).
  - 지출 메모 형식·결제방법 약어는 그대로 유지: `자재 조명 25 회농`, `인건비 ○○팀 210 현`, `식비 5 카뱅`, 회사카드 줄은 약어 없음.
- **달력 탭**: 상단 탭에 `지출 · 달력 · 일정` 3개. `‹ 2026년 12월 ›` + `오늘` 버튼으로 월 이동, 일~토 7열 달력 그리드. 각 날짜 칸에 **일정 점**(파란색)과 **지출 금액 요약**(만 원 단위, 예: `12만`), **오늘** 칸 테두리 강조, **선택한 날짜** 반전 강조. 날짜 칸을 누르면 아래에 그날의 **일정 + 지출 상세**가 나오고, 지출 줄의 `수정`·`삭제`가 바로 동작합니다. `+ 이 날짜에 지출 추가` / `+ 이 날짜에 일정 추가`는 그 날짜를 채워 해당 탭의 입력 폼으로 이동합니다. 앱에만 저장한 일정·지출은 `앱 입력` 태그로 함께 표시하며, 병합 합계에서 중복으로 세지 않습니다.

### 결제방법·월별 필터·키워드 검색·정렬 (v1.2.0)
- **결제방법 선택형(8종, 기본 `회사카드`)**: `회사카드` · `회사농협통장이체` · `카카오뱅크` · `김진우농협` · `제주은행` · `현금` · `카카오페이` · `네이버페이` — 통합장부 `지출내역` J열과 동일.
- 캘린더로 보낼 때(그리고 목록 태그) 메모 각 줄 끝에 약어를 자동으로 붙입니다: `회농`(회사농협통장이체) · `카뱅`(카카오뱅크) · `진우농`(김진우농협) · `제주`(제주은행) · `현`(현금) · `카페`(카카오페이) · `네페`(네이버페이) · `회사카드`는 약어 없음. 예: `자재 조명 20 회농`.
- 캘린더에서 읽어올 때도 줄 끝 약어를 파싱해 결제방법 배지로 보여 줍니다(약어가 없으면 `회사카드`).
- **현장명 월별 필터**: `‹ [전체] [2026-12 N] ›` 월별 칩(데이터가 있는 달 자동 생성 + 이전/다음 달). 달을 고르면 그 달에 지출이 있는 현장 칩·목록·합계만 표시합니다.
- **키워드 검색**: `🔍 현장·항목·결제방법 검색` 입력칸 + `×` 지우기 — 현장명, 구분, 항목, 업체/메모, 결제방법(약어 포함), 날짜, 원본 메모까지 부분 일치. `월별 필터 × 키워드 검색 × 현장 칩 × 정렬`이 함께 동작하고, 결과가 0건이면 `검색·필터 초기화` 버튼이 나옵니다.
- **정렬**: `최신순`(날짜 내림차순) · `현장명순`(한국어 가나다순, 같은 현장 안에서는 날짜 내림차순, 현장별 소계 머리말 `현장명 · N건 · 합계원`) · `금액순`(금액 내림차순).

### '현장 지출' 캘린더 자동 지정 (v1.1.1)
- 지출을 캘린더로 보낼 때(제목에 `지출` 포함 또는 JS `isExpense` 플래그) `READ_CALENDAR` 권한이 있으면 폰 캘린더에서 이름에 **`현장 지출`**이 들어간 캘린더를 찾아 캘린더 앱 추가 화면에 **그 캘린더(`CALENDAR_ID`)를 미리 지정**해 엽니다. 일반 일정/미팅은 기존처럼 기본 캘린더로 열립니다.
- 캘린더를 찾지 못하면 기본 캘린더로 열리고 안내 토스트가 뜹니다. (권한이 없을 때는 허용을 안내)
- `readCalendarData` 는 이제 **① 이름에 `현장 지출`이 든 캘린더의 모든 이벤트**와 **② 기본(primary)/다른 보이는 캘린더에 실수로 들어간 제목 `지출` 이벤트**를 **이벤트 ID 중복 없이 합쳐** 읽습니다. (`현장 지출` 캘린더가 아예 없을 때는 예전처럼 메모의 `지출`도 검색)
- 숨긴 캘린더에 있는 `현장 지출` 캘린더도 놓치지 않도록 전체 캘린더를 조회해 찾습니다.

### 캘린더 자동 동기화 (v1.1.0)
- 앱을 열거나 **새로고침**을 누르면 폰 캘린더를 읽어 **캘린더에 등록된 지출**과 **다가오는 일정**을 갱신합니다.
- `READ_CALENDAR` 권한이 없으면 상단에 **캘린더 동기화 허용하기** 배너가 뜨고, 처음 실행 때 한 번 런타임 권한을 요청합니다. (거절하면 설정 화면으로 안내)
- 지출 이벤트: 이름에 **`현장 지출`**이 들어간 캘린더의 모든 이벤트를 읽고, 기본/다른 보이는 캘린더에 들어간 제목 `지출` 이벤트도 이벤트 ID 중복 없이 함께 읽습니다. (`현장 지출` 캘린더가 없으면 보이는 캘린더 전체에서 제목·메모에 `지출`이 들어간 일정을 찾습니다.) 최근 90일 ~ 향후 60일, 삭제되지 않은 이벤트만.
- 지출 메모 파싱 규칙(`ExpenseMemoParser.kt`): `합계`로 시작하는 줄 무시, 단위가 없으면 만 원(× 10,000), `원`을 붙이면 원 단위, 구분은 자재/인건비/식비/운반/장비/기타. 줄 끝 결제방법 약어(`회농`·`카뱅`·`진우농`·`제주`·`현`·`카페`·`네페`)를 떼어 결제방법을 정하고, 없으면 `회사카드`. 해석하지 못한 줄은 금액 0 · `금액 확인 필요`로 남깁니다.
- 앱에 직접 입력한 지출·일정과 캘린더 항목이 같은 내용이면 한 번만 합산하고 `캘린더에 있음` / `앱 입력과 동일` 태그로 알려 줍니다.
- 다가오는 일정: 지출 이벤트와 생일(생일 캘린더 포함)은 제외하고 오늘부터 60일 이내 일정을 표시합니다.

### 지출 탭
- 날짜 · 현장명(이전 현장 자동완성) · 구분(자재/인건비/식비/운반/장비/기타) · **결제방법(8종 선택)** · 항목/업체 · 금액(만 원 단위 입력 → 원 자동 환산)
- 합계 및 구분별 통계(앱 입력 + 캘린더 지출 합산), 현장 필터 칩, **월별 필터**, **키워드 검색**, **정렬(최신순/현장명순/금액순)**, **+ 현장 추가**(새 현장 등록 → 현장명 자동 채움), 목록 추가/삭제
- **캘린더 지출 일정으로 보내기**: 날짜별로 묶어 `현장명 지출` 제목과 `자재 조명 20`, `인건비 ○○팀 200 회농` 같은 메모(결제방법 약어 포함)가 채워진 캘린더 앱 추가 화면을 엽니다. (캘린더 앱에서 저장을 눌러야 등록 · v1.1.1부터 '현장 지출' 캘린더로 자동 지정)
- **메모 복사**, **CSV 공유** (결제방법 열 포함 · 카톡 · 메일 · 원드라이브 등 안드로이드 공유 시트)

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
    java/com/daonhaus/field/MainActivity.kt   # WebView + AndroidBridge + 캘린더 읽기/수정/삭제
    java/com/daonhaus/field/ExpenseMemoParser.kt  # 지출 메모 파서 · 줄 수정/삭제 · 합계 재계산 (순수 Kotlin)
    assets/index.html                          # UI · 로컬 저장 · 로직
    res/                                       # 앱 이름 · 테마 · 벡터 아이콘
signing/daon.jks                               # 고정 사이드로드 서명 키
ci/build-apk.yml                               # GitHub Actions 워크플로 (→ .github/workflows/)
```

### AndroidBridge (JavaScript → Android)

| 메서드 | 동작 |
| --- | --- |
| `addCalendarEvent(title, startMillis, endMillis, location, description, reminderMinutes)` | `Intent.ACTION_INSERT` + `CalendarContract.Events.CONTENT_URI`로 캘린더 앱 추가 화면 열기 (알림 분 ≥ 1이면 60분 알림 설정). 제목에 `지출`이 들어가면 `현장 지출` 캘린더가 있을 때 `CALENDAR_ID`를 미리 지정 |
| `addCalendarEventWithFlag(title, startMillis, endMillis, location, description, reminderMinutes, isExpense)` | 위와 같고 지출 여부(`isExpense`)를 명시적으로 받음 (`isExpense` 또는 제목의 `지출`이면 '현장 지출' 캘린더 자동 지정) |
| `shareText(title, text)` | `Intent.ACTION_SEND` 공유 시트 |
| `copyToClipboard(text)` | 클립보드 복사 |
| `readCalendarData()` | 폰 캘린더를 읽어 JSON 문자열 반환 (`ok`, `hasPermission`, `hasWritePermission`, `expenseCalendarFound`, `expenses[]`, `schedules[]`, `sites[]`). 각 지출 항목에 `event_id` · `calendar_id` · `raw_line` · `line_index` 포함 |
| `updateCalendarExpenseLine(eventId, oldLine, newLine)` | 그 이벤트의 현재 메모에서 `oldLine`을 `newLine`으로 바꾸고, 남은 품목 줄 전체를 다시 합산해 `합계 N원` 줄을 자동 재계산해 저장. JSON `{ok, code?, event_id, remaining, total, deleted_event, new_description?}` 반환 |
| `deleteCalendarExpenseLine(eventId, oldLine)` | 그 줄을 메모에서 제거. 남은 품목 줄이 있으면 합계를 다시 계산해 저장, **0개면 이벤트 자체를 삭제**(`deleted_event:true`). 권한 거부 시 `code:"permission_denied"` |
| `openCalendarEvent(eventId)` | 기본 캘린더 앱에서 해당 일정을 엽니다(`ACTION_VIEW`) — 쓰기 권한 거부 시 폴백 |
| `hasCalendarPermission()` | `READ_CALENDAR` 권한 보유 여부 |
| `hasWriteCalendarPermission()` | `WRITE_CALENDAR` 권한 보유 여부 |
| `requestCalendarPermission()` | 권한 요청 (`READ_CALENDAR` + `WRITE_CALENDAR`, 없으면 런타임 팝업, '다시 묻지 않음'이면 앱 설정 열기) |
| `requestCalendarSync()` | 권한 확인(읽기+쓰기) → 팝업 요청 → 허용되면 `window.onCalendarSynced(json)` 콜백 |

네이티브 → JS 콜백: `window.onCalendarSynced(jsonString)`, `window.onNativeResume()`
