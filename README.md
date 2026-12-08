# 🏆 Champions Tracker

[![Android CI](https://github.com/starskein/PokeChampionsTracker/actions/workflows/android-ci.yml/badge.svg)](https://github.com/starskein/PokeChampionsTracker/actions/workflows/android-ci.yml)
![Kotlin](https://img.shields.io/badge/Kotlin-2.1-7F52FF?logo=kotlin&logoColor=white)
![Jetpack Compose](https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)
![Android](https://img.shields.io/badge/Android-minSdk%2026%20%7C%20targetSdk%2035-3DDC84?logo=android&logoColor=white)
![On-Device](https://img.shields.io/badge/Privacy-100%25%20On--Device%20(No%20INTERNET)-0EA5E9)

> **포켓몬 챔피언스(Pokémon Champions)** 모바일 화면을 실시간으로 분석해 **승패 결과 · 상대 파티 6마리 · 내 선출(1~4번) · 싱글/더블 포맷**을 자동 기록하는 **100% 온디바이스 Android 전적 트래커**입니다.

---

## ✨ 핵심 성과 & 기술 하이라이트

| 항목 | 구현 및 실측 결과 |
|---|---|
| **프라이버시 / 보안** | `INTERNET` 권한 0개 · 외부 서버 전송 없음 · 게임 메모리/패킷 변조 없는 읽기 전용 화면 분석 |
| **경량 비전 엔진** | OpenCV 네이티브 의존성 없이 **순수 Kotlin 온디바이스 인식 파이프라인** 구현 (분류 `<5ms/frame`, 일반+이로치 740종 시그니처 DB 총 **47.4 KB**) |
| **전 화면 비율 대응** | 실기기 ADB 해상도 오버라이드 검증으로 Unity `CanvasScaler(Expand)` 규칙을 역산해 **`20:9` · `16:9` · `4:3`(태블릿·폴더블)** 단일 수식 대응 |
| **자동 검증 체계** | 단위·회귀 테스트 **40건** + 실전 매치 **1,827프레임 오프라인 E2E 리플레이**(16:9 싱글 1,181f + 20:9 더블 646f) + Detekt / Lint / R8 Release 빌드 검증 |

---

## 📱 주요 기능

- **자동 화면 상태 전이 (`IDLE → TEAM_PREVIEW → BATTLE → RESULT → IDLE`)**
  - `MediaProjection` + `ImageReader` 저주기 적응형 FPS 캡처 (`IDLE 1fps`, `TEAM_PREVIEW 4fps`, `BATTLE 2fps`, `RESULT 4fps`)
  - 연속 프레임 디바운싱 및 배틀 중 교체/정보 화면 오탐 차단(이중 방어)
- **상대 파티 6마리 자동 식별 (일반 + 이로치 대응)**
  - 닉네임·조기 항복의 영향을 받지 않는 **타입 배지(1~2개) + 아이콘 색상/형태 통합 매칭**
  - 370종 일반 + 370종 이로치(Shiny) 시그니처 DB에서 `max(일반, 이로치)` 평가 및 6슬롯 중복 배정 방지
- **내 파티 자동 전환 & 선출(1~4번) 자동 기록**
  - 팀 프리뷰 OCR + 준비완료 화면 아이콘 매칭으로 사용 중인 파티를 자동 전환·등록
  - 싱글(3마리) / 더블(4마리) 선출 순서(`1~4`)를 게임 이탤릭 폰트 14×14 템플릿 + ML Kit OCR 폴백으로 인식하고 `SINGLE`/`DOUBLE` 포맷 자동 기록
- **플로팅 오버레이 위젯 (`WindowManager` + `ComposeView`)**
  - 화면 상태별 링 컬러 표시, 드래그 이동, 오늘 승률 퀵패널 및 즉시 수동 승패 보정
- **전적 분석 · 파티 관리 · 로컬 백업**
  - 전체/파티별 승률, 상대 포켓몬별 상성·사용률 통계, 파티 생성·이름 수정·삭제, CSV/JSON 백업 및 중복 제외 복원

---

## 🏗️ 아키텍처

### 1. 멀티 모듈 구조 (16개 모듈 + Convention Plugins)

```text
PokeChampionsTracker/
├── app/                         # Application, MainActivity, Navigation, Release R8 설정
├── build-logic/convention/      # Android / Compose / Hilt / Detekt 공통 Gradle Convention Plugins
├── core/
│   ├── model/                   # 순수 Kotlin 도메인 모델 (Android 의존성 없음)
│   ├── common/                  # Coroutine Dispatcher 주입 및 공통 유틸
│   ├── database/                # Room DB, Entity, DAO, 370종 시드 로더
│   ├── datastore/               # DataStore Preferences (언어, ROI 프로필, 활성 파티)
│   ├── data/                    # Repository 구현, CSV/JSON 백업·복원
│   ├── designsystem/            # Material 3 테마, 컬러, 공통 Compose 컴포넌트
│   ├── capture/                 # MediaProjection Foreground Service, AdaptiveFpsPolicy
│   ├── recognition/             # 순수 Kotlin 비전 엔진, 상태 머신, ML Kit OCR, 40개 회귀 테스트
│   └── overlay/                 # WindowManager + ComposeView 플로팅 버블/퀵패널
└── feature/
    ├── onboarding/              # 권한(오버레이·알림·화면 캡처) 단계별 안내
    ├── tracker/                 # 캡처/오버레이 제어, 오늘 전적 요약
    ├── history/                 # 전적 리스트, 승패 보정, 삭제
    ├── stats/                   # 파티별·상대별 승률 및 사용률 대시보드
    ├── team/                    # 내 파티 프리셋 생성·이름 변경·삭제
    └── settings/                # 언어·비율·CSV/JSON 백업·면책 조항 (릴리즈 시 디버그 UI 자동 숨김)
```

```mermaid
graph TD
    app --> feature["feature:* (onboarding, tracker, history, stats, team, settings)"]
    app --> core_overlay["core:overlay"]
    app --> core_recognition["core:recognition"]

    feature --> core_data["core:data"]
    feature --> core_designsystem["core:designsystem"]
    feature --> core_capture["core:capture"]

    core_recognition --> core_capture
    core_recognition --> core_data
    core_recognition --> core_model["core:model"]

    core_overlay --> core_designsystem
    core_overlay --> core_data

    core_data --> core_database["core:database"]
    core_data --> core_datastore["core:datastore"]
    core_data --> core_model
```

### 2. 온디바이스 인식 파이프라인

```mermaid
flowchart LR
    MP["MediaProjection<br/>(Adaptive 1~4 FPS)"] --> LB["LetterboxDetector<br/>(게임 영역 추출)"]
    LB --> ROI["RoiProfiles<br/>(CanvasScaler Expand 변환)"]
    ROI --> SC["ScreenClassifier<br/>(IDLE/PREVIEW/BATTLE/RESULT)"]
    SC --> SM["BattleStateMachine<br/>(디바운싱 · 쿨다운 · 투표)"]
    SC -->|TEAM_PREVIEW| IPR["IconPartyRecognizer<br/>(타입배지 + 일반/이로치 시그니처)"]
    SC -->|READY| MPR["MyPickRecognizer<br/>(선출 슬롯 + 1~4 템플릿/OCR)"]
    SC -->|RESULT| RR["ResultRecognizer<br/>(대칭 황금배지 + ML Kit OCR)"]
    IPR --> SM
    MPR --> SM
    RR --> SM
    SM -->|MatchCompletedEvent| DB["Room DB (로컬 저장)"]
```

---

## 🛠️ 핵심 엔지니어링 & 트러블슈팅 사례

### 1. Unity `CanvasScaler(Expand)` 역산으로 전 화면 비율(`20:9` · `16:9` · `4:3`) 단일 수식 대응
- **문제**: `20:9` 실기기(`2400×1080`) 기준으로 고정된 정규화 ROI를 `16:9`(`1920×1080`)와 `4:3`(`1440×1080`)에서 ADB `wm size`로 실측한 결과, 게임이 레터박스를 쓰지 않고 UI 좌표를 동적으로 재배치함을 확인했습니다.
- **해결**:
  - `aspect >= 16:9`(스마트폰): 세로 높이 기준 스케일 + 영역별 가로 앵커(`SELECT = 0.50`, `READY 좌 = 0.25 / 우 = 0.75`)
  - `aspect < 16:9`(태블릿·폴더블): `16:9` 가로 고정(`1.25x`) + 세로 축소(`aspect / (16/9)`)
  - [RoiProfile.kt](core/recognition/src/main/kotlin/com/pokechampions/tracker/core/recognition/RoiProfile.kt)의 `NormalizedRoi.scaleFrom20x9()`로 일반화하여 `20:9`, `16:9`, `4:3` 전 실화면 샘플을 2~3px 오차 이내로 일치시켰습니다.

### 2. OpenCV 없이 순수 Kotlin 아이콘 인식기 + 370종 이로치(Shiny) 대응
- **문제**: 붉은 상대 카드의 배경색 번짐, 경기장 레이저 노이즈, 동타입 유사 색감 쌍(`고릴타 vs 야나키`, `레지에레키 vs 전룡`, `밀로틱 vs 거북왕`), 그리고 색상이 완전히 달라지는 **이로치(Shiny)** 포켓몬에서 오탐이 발생했습니다.
- **해결**:
  - **배경 번짐 필터 + 레이저 면역 종횡비(`computeRobustAspect100`)**: 행/열별 전경 픽셀 점유율 20% 임계치로 배경 레이저 선을 제거한 견고한 종횡비 계산
  - **일반화 페널티/가산점**: 가로형 형태 일치 가산(`WIDE_ASPECT_BONUS`), 무채색 지배·유채색 부재 불일치 페널티 등 특정 종 하드코딩 없는 일반 규칙 적용
  - **이로치 시그니처 확장**: 공식 챔피언스 이로치 370종의 수치 시그니처(`23.7 KB`)를 별도 생성해 `max(일반 점수, 이로치 점수)`로 평가, 전원 이로치 6마리 실전 샘플에서 노란 마릴리(87%)·입치트(88%)·은/보라 마폭시(78%) 등 5/6 즉시 인식

### 3. 배틀 중 상태창 오탐 초기화 방지 & 하단 3슬롯 선출 폴백
- **문제**: 실제 랭크배틀 도중 20초 이상 연출이 이어진 뒤 배틀 중 교체/정보 화면이 `TEAM_PREVIEW`로 오탐되어 기존 상대 파티와 선출 기록이 초기화되는 버그, 그리고 하단 3슬롯 선출 시 `준비완료` 화면의 파란 비율이 낮아져 선출 인식이 누락되는 버그가 발생했습니다.
- **해결**:
  - `ScreenClassifier`에 하단 `선택 완료 / 대기 중` 버튼 존재 여부(`L >= 20% || R >= 20%`)를 추가하고 `BattleStateMachine` 쿨다운을 60초로 연장해 이중 방어
  - `RecognitionPipeline`에서 `TEAM_PREVIEW` 상태 유지 중 `준비완료` 레이아웃이 감지되면 프레임 분류가 `IDLE`이더라도 선출 인식을 실행하도록 폴백 보강

### 4. 캐주얼 경기장 배경 번짐 해결 & 1,827프레임 오프라인 리플레이 테스트
- **문제**: 캐주얼 배틀의 밝은 체육관 파란 바닥이 결과 화면 우측 빨간 배너 모서리에 `8.3%` 비쳐 결과 판정이 누락되는 문제를 발견했습니다.
- **해결**: `RESULT_OPPOSITE_MAX`를 `0.05f → 0.15f`로 보정하고, 실제 플레이 스냅샷 시퀀스 전체(16:9 싱글 **1,181프레임** + 20:9 더블 **646프레임**)를 JVM에서 재현하는 [FullMatchReplayTest.kt](core/recognition/src/test/kotlin/com/pokechampions/tracker/core/recognition/FullMatchReplayTest.kt)를 구축해 E2E 회귀 검증을 자동화했습니다.

---

## 🧪 빌드 및 검증

```bash
# 정적 분석 (Detekt) + Android Lint + 단위·회귀 테스트 전체 실행
./gradlew detekt lintDebug testDebugUnitTest --no-daemon

# 디버그 / R8 릴리즈 빌드
./gradlew assembleDebug assembleRelease --no-daemon
```

- **CI**: [.github/workflows/android-ci.yml](.github/workflows/android-ci.yml)에서 `main` 푸시·PR마다 `detekt`, `lintDebug`, `testDebugUnitTest` 자동 실행
- **테스트 구성**:
  - `IconPartyRecognizerTest`: 실기기 20:9(1~8차) · 16:9 · 전원 이로치 팀 프리뷰 회귀 테스트
  - `MyPickRecognizerTest`: 싱글(상단·하단 선출) · 더블(1~4번) · 4:3 선출 인식 테스트
  - `SampleRegressionTest`: 팀 프리뷰 · 배틀 · VS 컷신 · 랭크/캐주얼 승패 결과(20:9 · 16:9 · 4:3) 테스트
  - `ResolutionAndLetterboxTest`: 720p~1440p 다해상도 + 필러박스/레터박스/세로 화면 차단 테스트
  - `BattleStateMachineTest` & `FullMatchReplayTest`: 상태 머신 단위 검증 및 풀매치 오프라인 리플레이

---

## 📄 문서 · 개인정보처리방침 & 면책 조항

- **상세 아키텍처 & DB 설계 스펙**: [docs/architecture-spec.md](docs/architecture-spec.md) (MediaProjection Android 14+ 구현 규칙, WindowManager 오버레이 설계, Room DB ERD, 권한·정책 분석)
- **개인정보처리방침**: [docs/privacy-policy.html](docs/privacy-policy.html) (100% 온디바이스 동작, 개인정보 수집·외부 전송 없음)
- **비공식 팬 앱 고지**: 본 프로젝트는 비공식 팬 제작 전적 기록 도구이며 Nintendo, Creatures Inc., GAME FREAK Inc., The Pokémon Company와 공식적인 제휴·후원·승인 관계가 없습니다.
