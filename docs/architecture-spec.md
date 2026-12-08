# 🏆 Champions Tracker — 상세 아키텍처 & 설계 스펙

> 본 문서는 프로젝트 초기 설계 및 **MediaProjection 포그라운드 서비스 규칙 · WindowManager 오버레이 · Room DB 스키마(ERD) · 권한/정책 분석**을 정리한 상세 레퍼런스입니다.
>
> **최종 구현 반영 사항 요약** (최신 개요는 [README.md](../README.md) 참고):
> - OpenCV 네이티브 의존성 대신 **순수 Kotlin 경량 비전 엔진**(`<5ms/frame`, 일반+이로치 740종 시그니처 `47.4 KB`)으로 구현
> - `20:9` · `16:9` · `4:3` 전 화면 비율, 싱글/더블 배틀, 랭크/캐주얼 경기장, 전원 이로치 팀까지 실기기 검증 완료

| 항목 | 내용 |
|---|---|
| 플랫폼 | Android (minSdk 26 / targetSdk 35) |
| 언어 | Kotlin 2.x |
| UI | Jetpack Compose + Material 3 |
| 핵심 기술 | MediaProjection, WindowManager Overlay, ML Kit Text Recognition v2, OpenCV 4.x, Room |
| 처리 방식 | **100% 온디바이스** (네트워크 전송 없음) |

> [!IMPORTANT]
> 본 문서는 **설계 스펙**입니다. **Phase 0 실기기 PoC(Galaxy S21+, Android 15, `2400×1080` 20:9)** 를 통해
> 게임 화면 정상 캡처(`FLAG_SECURE` 미적용)를 확인하고 1차 UI 구조·ROI 전략을 반영했습니다.
> 타 종횡비(`16:9` 등)·패배 화면·타 언어 샘플을 추가 수집해 최종 좌표를 확정할 예정입니다.

---

## 📑 목차

1. [기능 개요](#1-기능-개요)
2. [프로젝트 구조 설계](#2-프로젝트-구조-설계)
3. [화면 캡처 + 플로팅 오버레이 아키텍처](#3-화면-캡처--플로팅-오버레이-아키텍처)
4. [온디바이스 인식 파이프라인](#4-온디바이스-인식-파이프라인)
5. [Room DB 설계](#5-room-db-설계)
6. [권한 · 정책 · 리스크](#6-권한--정책--리스크)
7. [프로젝트 로드맵](#7-프로젝트-로드맵)
8. [개발 환경 & 빌드](#8-개발-환경--빌드)

---

## 1. 기능 개요

### 핵심 기능 (MVP)
- 🎥 **화면 감지**: 사용자가 동의한 세션 동안 게임 화면을 저주기(1~4 FPS)로 캡처
- 🔍 **상태 인식**: `팀 프리뷰 → 배틀 중 → 결과 화면` 전이를 자동 감지
- 🧩 **상대 파티 인식**: 팀 프리뷰 화면에서 상대 포켓몬 6마리 식별 (아이콘 매칭 + OCR)
- ✅ **승패 기록**: 결과 화면의 `WIN / LOSE` 텍스트 또는 배너 템플릿 매칭
- 🫧 **플로팅 오버레이**: 게임 위에 작은 버블로 현재 상태/최근 전적 표시, 수동 보정 가능
- 📊 **전적 분석**: 승률, 상대 포켓몬 사용률, 조합별 승률, 시즌별 통계

### 확장 기능
- 내 파티(프리셋) 관리 및 파티별 승률
- 선출(3마리 선택) 기록
- 상대 플레이어 닉네임/랭크 기록
- CSV/JSON 내보내기 · 백업

---

## 2. 프로젝트 구조 설계

### 2.1 기술 스택

| 영역 | 라이브러리 |
|---|---|
| DI | Hilt |
| 비동기 | Kotlin Coroutines + Flow |
| UI | Jetpack Compose, Navigation Compose, Material 3 |
| 로컬 DB | Room (KSP) |
| 설정 저장 | DataStore (Preferences) |
| OCR | ML Kit Text Recognition v2 (Latin / Korean / Japanese) |
| 이미지 처리 | OpenCV Android SDK (`org.opencv:opencv` Maven 아티팩트) |
| 로깅 | Timber |
| 테스트 | JUnit5, Turbine, Robolectric, Compose UI Test |
| 빌드 | Gradle Kotlin DSL + Version Catalog (`libs.versions.toml`) + Convention Plugins |

### 2.2 멀티 모듈 구조

```
PokeChampionsTracker/
├── app/                          # Application, MainActivity, Navigation 그래프
├── build-logic/                  # Gradle convention plugins
│   └── convention/
├── core/
│   ├── model/                    # 순수 Kotlin 도메인 모델 (Match, Pokemon, BattleResult ...)
│   ├── common/                   # 공통 유틸, Dispatcher 주입, Result 래퍼
│   ├── database/                 # Room DB, Entity, DAO, Migration
│   ├── data/                     # Repository 구현 (DB ↔ 도메인 매핑)
│   ├── datastore/                # 사용자 설정 (캡처 FPS, 언어, ROI 프로필)
│   ├── designsystem/             # Compose 테마, 컬러, 타이포, 공통 컴포넌트
│   ├── capture/                  # MediaProjection, VirtualDisplay, ImageReader, FrameSource
│   ├── recognition/              # ML Kit + OpenCV 파이프라인, 화면 상태 머신
│   ├── recognition-assets/       # 포켓몬 아이콘 템플릿, 해시 DB, 다국어 이름 사전
│   └── overlay/                  # 플로팅 버블/패널 (WindowManager + ComposeView)
├── feature/
│   ├── onboarding/               # 권한 안내 (오버레이, 알림, 캡처 동의)
│   ├── tracker/                  # 트래킹 시작/중지, 실시간 상태
│   ├── history/                  # 전적 목록, 상세, 수동 수정
│   ├── stats/                    # 통계 대시보드
│   ├── team/                     # 내 파티 프리셋 관리
│   └── settings/                 # 설정, 내보내기, 디버그 모드
├── gradle/libs.versions.toml
└── settings.gradle.kts
```

### 2.3 모듈 의존 관계

```mermaid
graph TD
    app --> feature_tracker["feature:tracker"]
    app --> feature_history["feature:history"]
    app --> feature_stats["feature:stats"]
    app --> feature_settings["feature:settings"]
    app --> core_overlay["core:overlay"]

    feature_tracker --> core_capture["core:capture"]
    feature_tracker --> core_recognition["core:recognition"]
    feature_tracker --> core_data["core:data"]

    core_overlay --> core_designsystem["core:designsystem"]
    core_overlay --> core_data

    feature_history --> core_data
    feature_stats --> core_data

    core_recognition --> core_assets["core:recognition-assets"]
    core_recognition --> core_model["core:model"]
    core_capture --> core_model

    core_data --> core_database["core:database"]
    core_data --> core_datastore["core:datastore"]
    core_data --> core_model
```

### 2.4 레이어 아키텍처 (Clean-ish MVVM)

```
UI (Compose Screen) ─▶ ViewModel (StateFlow<UiState>) ─▶ UseCase ─▶ Repository ─▶ DAO / DataStore
                                                                      ▲
TrackerService ─▶ FrameSource ─▶ RecognitionPipeline ─▶ BattleStateMachine ─┘ (이벤트 → 저장)
```

- **단방향 데이터 흐름(UDF)**: UI는 `UiState`만 구독, 사용자 액션은 `onEvent()`로 전달
- **도메인 모델은 Android 의존성 없음** → 인식 로직/상태 머신 단위 테스트 용이

---

## 3. 화면 캡처 + 플로팅 오버레이 아키텍처

### 3.1 전체 흐름

```mermaid
sequenceDiagram
    participant U as 사용자
    participant A as MainActivity
    participant S as TrackerService (Foreground)
    participant MP as MediaProjection
    participant IR as ImageReader
    participant RP as RecognitionPipeline
    participant OV as OverlayManager
    participant DB as Room

    U->>A: "트래킹 시작" 탭
    A->>A: 오버레이 권한 확인 (Settings.canDrawOverlays)
    A->>MP: createScreenCaptureIntent()
    U->>A: 캡처 동의
    A->>S: startForegroundService(resultCode, data)
    S->>S: startForeground(type = mediaProjection)
    S->>MP: getMediaProjection() + registerCallback()
    S->>IR: createVirtualDisplay(ImageReader.surface)
    S->>OV: 플로팅 버블 표시
    loop 1~4 FPS
        IR->>S: acquireLatestImage()
        S->>RP: Frame (Bitmap / Mat)
        RP->>S: ScreenState + 인식 결과
        S->>OV: 상태 업데이트
    end
    RP->>DB: 매치 종료 시 Match 저장
    U->>OV: 버블 → "중지"
    S->>MP: stop() / VirtualDisplay.release()
```

### 3.2 TrackerService (Foreground Service)

**Manifest**

```xml
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<service
    android:name=".capture.TrackerService"
    android:exported="false"
    android:foregroundServiceType="mediaProjection" />
```

**핵심 구현 규칙 (Android 14+ 대응)**

| 규칙 | 설명 |
|---|---|
| FGS 먼저 시작 | `getMediaProjection()` 호출 **전에** `startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)` 필수 |
| 콜백 선등록 | `createVirtualDisplay()` 전에 `MediaProjection.registerCallback()` 등록 필수 (미등록 시 예외) |
| 토큰 재사용 금지 | 동의 결과 Intent는 **1회성**. 세션마다 사용자 동의를 다시 받아야 함 |
| VirtualDisplay 1회 | 하나의 `MediaProjection`에서 `createVirtualDisplay()`는 한 번만 호출 → 회전/해상도 변경 시 `VirtualDisplay.resize()` 사용 |
| 앱 단위 공유 | Android 14 QPR2+ 에서는 사용자가 "단일 앱"만 공유 선택 가능 → 게임 앱 선택 안내 |
| 종료 처리 | `onStop()` 콜백에서 VirtualDisplay/ImageReader 해제, 오버레이 제거, 세션 상태 정리 |

**캡처 스켈레톤**

```kotlin
class ScreenCaptureSource(
    private val projection: MediaProjection,
    private val metrics: CaptureMetrics, // 다운스케일된 width/height/dpi
) : FrameSource {

    private val imageReader = ImageReader.newInstance(
        metrics.width, metrics.height, PixelFormat.RGBA_8888, /* maxImages = */ 2
    )

    override val frames: Flow<Frame> = callbackFlow {
        val callback = object : MediaProjection.Callback() {
            override fun onStop() { close() }
        }
        projection.registerCallback(callback, handler)

        val display = projection.createVirtualDisplay(
            "PokeTracker", metrics.width, metrics.height, metrics.dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface, null, handler
        )

        imageReader.setOnImageAvailableListener({ reader ->
            reader.acquireLatestImage()?.use { image -> trySend(image.toFrame()) }
        }, handler)

        awaitClose {
            display.release()
            imageReader.close()
            projection.unregisterCallback(callback)
        }
    }
        .conflate()                       // 처리 중 쌓인 프레임은 버림
        .sample(adaptiveIntervalMs)       // 상태별 적응형 FPS
}
```

> [!TIP]
> **성능 포인트**
> - 캡처 해상도는 원본의 **50% 이하**로 다운스케일 (예: 2400×1080 → 1200×540)
> - `Image` → `Bitmap` 변환 시 `rowStride`/`pixelStride` 패딩 처리 필수
> - Bitmap/Mat 객체는 **풀링**하여 GC 압박 최소화
> - 상태별 적응형 FPS: `IDLE 1fps → TEAM_PREVIEW 4fps → BATTLE 1fps → RESULT 4fps`

### 3.3 플로팅 오버레이 (WindowManager)

```kotlin
val params = WindowManager.LayoutParams(
    WRAP_CONTENT, WRAP_CONTENT,
    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
    PixelFormat.TRANSLUCENT
).apply { gravity = Gravity.TOP or Gravity.START }
```

**Service에서 ComposeView 사용 시** — Activity가 없으므로 Lifecycle 소유자를 직접 제공해야 합니다.

```kotlin
class OverlayLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner { ... }

composeView.setViewTreeLifecycleOwner(owner)
composeView.setViewTreeSavedStateRegistryOwner(owner)
composeView.setViewTreeViewModelStoreOwner(owner)
```

**오버레이 구성 요소**

| 컴포넌트 | 역할 |
|---|---|
| `BubbleView` | 드래그 가능한 원형 버블. 상태 색상 (회색: 대기 / 파랑: 프리뷰 / 주황: 배틀 / 초록·빨강: 결과) |
| `QuickPanel` | 버블 탭 시 확장. 인식된 상대 파티, 오늘 전적, 수동 승/패 버튼, 중지 |
| `CorrectionSheet` | 인식 실패/오인식 포켓몬 수동 교체 (검색 + 자동완성) |
| `Toast/Snackbar` | "전적 저장됨 (WIN)" 같은 짧은 피드백 |

> [!NOTE]
> - 오버레이 영역은 **캡처 프레임에도 찍힙니다.** 인식 ROI와 겹치지 않도록 버블을 화면 가장자리에 스냅하고,
>   인식 시 버블 영역을 마스킹하거나 ROI 계산에서 제외합니다.
> - 드래그 시 `FLAG_NOT_FOCUSABLE` 유지, 텍스트 입력이 필요한 `CorrectionSheet`에서만 일시적으로 해제합니다.

---

## 4. 온디바이스 인식 파이프라인

### 4.1 파이프라인 개요

```mermaid
flowchart LR
    F["Frame (RGBA)"] --> N["정규화<br/>해상도/종횡비 보정"]
    N --> C{"Screen Classifier<br/>(OpenCV 템플릿/색상 히스토그램)"}
    C -->|TEAM_PREVIEW| TP["상대 파티 슬롯 ROI 6개 추출<br/>(우측 패널)"]
    C -->|BATTLE| BT["경량 모니터링<br/>(우상단 출전 포켓몬 이름 OCR)"]
    C -->|RESULT| RS["결과 배너 ROI<br/>(좌측 내 영역만 판정)"]
    C -->|UNKNOWN| X["스킵"]

    TP --> TYPE["타입 아이콘 인식<br/>(후보군 필터링)"]
    TP --> ICON["아이콘 매칭<br/>pHash + matchTemplate"]
    TYPE --> FUSE["결과 융합 + 신뢰도"]
    ICON --> FUSE
    BT -->|"출전 시 교차 검증"| FUSE

    RS --> OCR2["ML Kit OCR<br/>영문 WIN / LOSE"]
    RS --> TM["배너 템플릿 매칭"]
    OCR2 --> VOTE["다중 프레임 투표"]
    TM --> VOTE

    FUSE --> SM["BattleStateMachine"]
    VOTE --> SM
    SM --> DB[("Room")]
```

### 4.2 해상도 정규화 & ROI 프로필

기기마다 해상도·종횡비·노치/펀치홀이 다르므로 **ROI는 정규화 좌표(0.0~1.0)** 로 정의합니다.

```kotlin
data class Roi(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun toRect(w: Int, h: Int) = Rect((left * w).toInt(), (top * h).toInt(),
                                      (right * w).toInt(), (bottom * h).toInt())
}

// Phase 0 실기기 샘플(Galaxy S21+, 2400×1080, 20:9 가로) 기준 1차 실측 근사치
object RoiProfile20x9 {
    /** 팀 프리뷰 상단 포맷 헤더 ("랭크배틀 싱글배틀") */
    val matchFormatHeader = Roi(0.40f, 0.01f, 0.60f, 0.07f)

    /** 팀 프리뷰 우측 상대 파티 6슬롯 (아이콘 + 타입 아이콘 영역) */
    val opponentSlots = List(6) { i ->
        Roi(0.745f, 0.14f + i * 0.116f, 0.875f, 0.24f + i * 0.116f)
    }

    /** 배틀 커맨드 화면 우상단 상대 출전 포켓몬 이름 */
    val battleOpponentName = Roi(0.81f, 0.03f, 0.94f, 0.09f)

    /**
     * 결과 화면 승패 배너 — 좌/우에 WIN과 LOSE가 동시에 표시되므로
     * 반드시 화면 좌측(내 트레이너 쪽, x < 0.5) 영역만 판정
     */
    val myResultBanner = Roi(0.14f, 0.48f, 0.38f, 0.82f)
}
```

- 게임 영역 검출: 레터박스(검은 띠) 자동 감지 → 실제 게임 렌더 영역을 기준 좌표계로 사용 (`20:9` 실기기에서는 레터박스 없이 풀스크린 렌더 확인)
- 종횡비별 프로필(`16:9`, `19.5:9`, `20:9`, 태블릿 `4:3`) + **설정 화면의 ROI 캘리브레이션 도구**(디버그 모드)

### 4.3 화면 분류기 (Screen Classifier)

비용이 큰 OCR을 매 프레임 돌리지 않도록 **저비용 분류를 먼저** 수행합니다.

| 단계 | 기법 | 비용 |
|---|---|---|
| 1 | 프레임 차분(이전 프레임 대비 변화량)으로 정지 화면 스킵 | 매우 낮음 |
| 2 | 특정 ROI의 **HSV 색상 히스토그램** 비교 (팀 프리뷰/결과 화면 고유 배경색) | 낮음 |
| 3 | 고정 UI 요소(로고, 버튼 아이콘) **`Imgproc.matchTemplate` (TM_CCOEFF_NORMED)** | 중간 |
| 4 | 필요 시에만 ML Kit OCR로 화면 키워드 확인 | 높음 |

### 4.4 포켓몬 식별 (상대 파티)

> Phase 0 실제 화면 확인 결과, 팀 프리뷰 우측 상대 파티 슬롯에는 **포켓몬 이름 텍스트가 없고 `아이콘 + 타입 아이콘(1~2개) + 성별`만 표시**됩니다. (좌측 내 파티에는 이름·지닌물건·선출 순서 `1~3`까지 표시)

**① 타입 아이콘 필터링 + 아이콘 매칭 (주력)**
1. 각 슬롯 우측의 **타입 아이콘(1~2개)** 을 인식해 `POKEMON_SPECIES`에서 후보군을 1차 필터링
2. 슬롯 아이콘 ROI 크롭 → 배경 제거(알파/색상 마스크) → 64×64 리사이즈
   - `준비완료` 화면에서는 슬롯 좌상단에 노란 `!`(불리한 상대) 배지가 겹칠 수 있으므로, **`준비단계` 프레임을 우선 활용**하고 배지 영역을 마스킹
3. **Perceptual Hash(pHash / dHash)** 로 필터링된 후보 중 Top-K 선별 (해시 DB: `recognition-assets`)
4. Top-K 후보에 대해 `matchTemplate` 또는 ORB 특징점 매칭으로 정밀 비교
5. 신뢰도 = 1위 점수 & (1위 − 2위) 마진

**② 배틀 중 OCR 교차 검증 (보조)**
- 배틀 커맨드 화면 우상단에 **상대 출전 포켓몬 이름 텍스트**가 표시됨
- ML Kit OCR + 다국어 이름 사전(ko/en/ja) **Levenshtein 거리 기반 퍼지 매칭**으로 저신뢰도 슬롯을 교차 검증하고, 상대 선출 포켓몬 기록으로 활용

**③ 융합**
```
finalScore = w1 * iconScore + w2 * ocrScore   (팀 프리뷰 단독 시 iconScore + 타입 일치 보너스, 출전 시 OCR 교차 검증 반영)
confidence < THRESHOLD → 오버레이에 "확인 필요" 표시 + 수동 보정 유도
```

> [!NOTE]
> 리전 폼(알로라/가라르 등), 성별 차이, 이로치(색이 다른 포켓몬), 메가진화 등 **외형 변형**은
> 별도 `formId`로 템플릿을 관리합니다. 이로치는 색상 기반 매칭을 오도할 수 있으므로
> 그레이스케일 + 엣지 기반 비교를 병행합니다.

### 4.5 ML Kit 설정

```kotlin
// 언어별 인식기 (모델 번들 방식 → 최초 다운로드 불필요)
implementation("com.google.mlkit:text-recognition:<ver>")          // Latin
implementation("com.google.mlkit:text-recognition-korean:<ver>")   // 한국어
implementation("com.google.mlkit:text-recognition-japanese:<ver>") // 일본어 (선택)
```

- 게임 언어 설정에 맞는 인식기만 로드하여 메모리/APK 크기 절감
- 입력은 **ROI 크롭 이미지만** 전달 (전체 프레임 OCR 금지)
- 전처리: 그레이스케일 → CLAHE 대비 향상 → 필요 시 2배 업스케일 (작은 글자)

### 4.6 BattleStateMachine

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> TEAM_PREVIEW: 팀 프리뷰 화면 N프레임 연속 감지
    TEAM_PREVIEW --> BATTLE: 배틀 화면 감지 (상대 파티 확정)
    TEAM_PREVIEW --> IDLE: 타임아웃 / 취소
    BATTLE --> RESULT: 결과 화면 감지
    BATTLE --> IDLE: 장시간 미감지 (중단/튕김)
    RESULT --> IDLE: 결과 확정 & 저장
```

- **디바운싱**: 상태 전이는 동일 분류가 **연속 N 프레임(기본 3)** 이상일 때만 확정
- **다중 프레임 투표**: 팀 프리뷰 동안 슬롯별 인식 결과를 누적 → 최빈값 채택
- **결과 화면 좌측 전용 판정**: 결과 화면에 좌(내 쪽)·우(상대 쪽) `WIN`/`LOSE`가 동시에 표시되므로 **좌측(`x < 0.5`) ROI만** 투표에 사용 (한국어 클라이언트에서도 영문 `WIN`/`LOSE` 표시 확인)
- **배틀 컷신 허용**: 공격 연출 중 HUD가 일시적으로 사라지므로 `BATTLE → IDLE` 타임아웃을 충분히 여유 있게 설정
- **중복 저장 방지**: 매치 세션 ID(UUID)로 1회만 커밋, RESULT 진입 후 쿨다운
- 미완료 매치(중단)는 `result = UNKNOWN`으로 저장하고 사용자가 사후 수정 가능

### 4.7 스레딩 모델

| 작업 | Dispatcher / 스레드 |
|---|---|
| ImageReader 콜백 | 전용 `HandlerThread("capture")` |
| 화면 분류 / OpenCV | `Dispatchers.Default` (단일 병렬도 `limitedParallelism(1)`) |
| ML Kit | 내부 executor (Task → `await()` 코루틴 변환) |
| DB 쓰기 | `Dispatchers.IO` (Room suspend DAO) |
| 오버레이 갱신 | `Dispatchers.Main` |

---

## 5. Room DB 설계

### 5.1 ER 다이어그램

```mermaid
erDiagram
    SEASON ||--o{ MATCH : contains
    MY_TEAM ||--o{ MATCH : "used in"
    MY_TEAM ||--|{ MY_TEAM_MEMBER : has
    MATCH ||--|{ OPPONENT_POKEMON : "opponent party"
    MATCH ||--o{ MATCH_PICK : "selected (3 of 6)"
    POKEMON_SPECIES ||--o{ OPPONENT_POKEMON : references
    POKEMON_SPECIES ||--o{ MY_TEAM_MEMBER : references

    SEASON {
        long id PK
        string name
        long startAt
        long endAt
    }
    MATCH {
        long id PK
        string sessionUuid UK
        long seasonId FK
        long myTeamId FK
        string result "WIN|LOSE|DRAW|UNKNOWN"
        string format "SINGLE|DOUBLE"
        string opponentName
        int opponentRank
        long startedAt
        long endedAt
        float recognitionConfidence
        boolean manuallyEdited
        string memo
    }
    OPPONENT_POKEMON {
        long id PK
        long matchId FK
        int slot "0..5"
        int speciesId FK
        int formId
        float confidence
        boolean manuallyCorrected
    }
    MATCH_PICK {
        long id PK
        long matchId FK
        string side "MINE|OPPONENT"
        int speciesId
        int order
    }
    MY_TEAM {
        long id PK
        string name
        long createdAt
        boolean archived
    }
    MY_TEAM_MEMBER {
        long id PK
        long teamId FK
        int slot
        int speciesId FK
        int formId
        string item
        string ability
    }
    POKEMON_SPECIES {
        int speciesId PK
        int formId PK
        string nameKo
        string nameEn
        string nameJa
        string type1
        string type2
        string iconAsset
    }
```

### 5.2 Entity 예시

```kotlin
@Entity(
    tableName = "match",
    indices = [Index("sessionUuid", unique = true), Index("seasonId"), Index("endedAt")],
    foreignKeys = [
        ForeignKey(SeasonEntity::class, ["id"], ["seasonId"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(MyTeamEntity::class, ["id"], ["myTeamId"], onDelete = ForeignKey.SET_NULL),
    ]
)
data class MatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionUuid: String,
    val seasonId: Long?,
    val myTeamId: Long?,
    val result: BattleResult,          // TypeConverter: enum ↔ String
    val format: BattleFormat,
    val opponentName: String?,
    val opponentRank: Int?,
    val startedAt: Long,
    val endedAt: Long?,
    val recognitionConfidence: Float,
    val manuallyEdited: Boolean = false,
    val memo: String? = null,
)

@Entity(
    tableName = "opponent_pokemon",
    indices = [Index("matchId"), Index(value = ["speciesId", "formId"])],
    foreignKeys = [ForeignKey(MatchEntity::class, ["id"], ["matchId"], onDelete = ForeignKey.CASCADE)]
)
data class OpponentPokemonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val matchId: Long,
    val slot: Int,
    val speciesId: Int,
    val formId: Int = 0,
    val confidence: Float,
    val manuallyCorrected: Boolean = false,
)

data class MatchWithOpponents(
    @Embedded val match: MatchEntity,
    @Relation(parentColumn = "id", entityColumn = "matchId")
    val opponents: List<OpponentPokemonEntity>,
)
```

### 5.3 DAO 예시

```kotlin
@Dao
interface MatchDao {

    @Transaction
    @Query("SELECT * FROM `match` ORDER BY endedAt DESC")
    fun observeMatches(): Flow<List<MatchWithOpponents>>

    @Transaction
    suspend fun insertMatchWithOpponents(match: MatchEntity, opponents: List<OpponentPokemonEntity>) {
        val id = insertMatch(match)
        insertOpponents(opponents.map { it.copy(matchId = id) })
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)   // sessionUuid 중복 저장 방지
    suspend fun insertMatch(match: MatchEntity): Long

    @Insert suspend fun insertOpponents(list: List<OpponentPokemonEntity>)

    /** 상대 포켓몬별 조우 횟수 & 해당 포켓몬 상대로의 내 승률 */
    @Query("""
        SELECT op.speciesId, op.formId,
               COUNT(*) AS encounters,
               SUM(CASE WHEN m.result = 'WIN' THEN 1 ELSE 0 END) * 1.0 / COUNT(*) AS winRate
        FROM opponent_pokemon op
        JOIN `match` m ON m.id = op.matchId
        WHERE m.result IN ('WIN','LOSE')
          AND (:seasonId IS NULL OR m.seasonId = :seasonId)
        GROUP BY op.speciesId, op.formId
        ORDER BY encounters DESC
    """)
    fun observeOpponentUsage(seasonId: Long?): Flow<List<OpponentUsageRow>>
}
```

### 5.4 운영 정책

- **Migration**: `exportSchema = true` + `AutoMigration` 우선, 복잡한 변경은 수동 `Migration` 작성 및 `MigrationTestHelper`로 검증
- **마스터 데이터**: `POKEMON_SPECIES`는 `createFromAsset("databases/species.db")`로 프리패키징, 게임 업데이트 시 앱 업데이트로 갱신
- **디버그 스냅샷(선택)**: 인식 신뢰도가 낮은 매치의 ROI 크롭 이미지를 앱 내부 저장소에 보관(개수 제한, 설정에서 끄기 가능) → 인식 개선용

---

## 6. 권한 · 정책 · 리스크

### 6.1 필요 권한

| 권한 | 용도 | 획득 방식 |
|---|---|---|
| `SYSTEM_ALERT_WINDOW` | 플로팅 오버레이 | `ACTION_MANAGE_OVERLAY_PERMISSION` 설정 화면 이동 |
| MediaProjection 동의 | 화면 캡처 | `createScreenCaptureIntent()` (세션마다) |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | 캡처용 FGS | Manifest 선언 |
| `POST_NOTIFICATIONS` (13+) | FGS 알림 표시 | 런타임 요청 |

### 6.2 리스크 & 대응

| 리스크 | 영향 | 대응 |
|---|---|---|
| 게임이 `FLAG_SECURE` 적용 | 캡처 화면이 검게 나와 **인식 불가** | ✅ **Phase 0 해소**: Galaxy S21+ (Android 15) 실기기에서 `FLAG_SECURE` 미적용·정상 캡처 확인 |
| 게임 이용약관(ToS) | 서드파티 도구 사용 제한 가능성 | **읽기 전용**(입력 자동화·메모리 접근·패킷 분석 없음) 원칙 유지, 약관 검토 후 배포 |
| Google Play 정책 | MediaProjection/오버레이 사용 심사 | 사용 목적 명시, 개인정보처리방침 제공, 데이터 외부 전송 없음 명시 |
| 게임 UI 업데이트 | ROI/템플릿 무효화 | ROI·템플릿을 버전별 에셋으로 분리, 캘리브레이션 도구 제공 |
| 배터리/발열 | 장시간 사용 시 불편 | 적응형 FPS, 다운스케일, 정지 화면 스킵, 화면 꺼짐 시 일시정지 |
| 저작권 에셋 | 포켓몬 아이콘 이미지 배포 문제 | 공개 배포 시 에셋 라이선스 검토, 필요 시 사용자 기기에서 템플릿을 생성하는 방식 고려 |
| 오인식 | 잘못된 전적 누적 | 신뢰도 표시, 수동 보정 UI, `manuallyEdited` 플래그 |

> [!CAUTION]
> 본 앱은 화면을 **관찰만** 하며, 게임 입력 자동화·클라이언트 변조·메모리 읽기·통신 가로채기를 **절대 하지 않습니다.**
> 이 원칙을 벗어나는 기능은 추가하지 않습니다.

---

## 7. 프로젝트 로드맵

```mermaid
gantt
    title PokeChampions Tracker 로드맵
    dateFormat  YYYY-MM-DD
    axisFormat  %m/%d

    section Phase 0 · PoC
    FLAG_SECURE / 캡처 가능 여부 검증     :p0a, 2026-10-26, 4d
    게임 화면 샘플 수집 (해상도별)        :p0b, after p0a, 5d

    section Phase 1 · 기반
    멀티모듈 / 빌드 로직 / CI            :p1a, after p0a, 5d
    Room DB + Repository                :p1b, after p1a, 5d
    Compose 디자인 시스템 + 기본 화면      :p1c, after p1a, 7d

    section Phase 2 · 캡처 & 오버레이
    TrackerService + MediaProjection    :p2a, after p1b, 6d
    플로팅 버블 / 퀵패널                  :p2b, after p2a, 6d

    section Phase 3 · 인식
    화면 분류기 + 상태 머신               :p3a, after p0b, 8d
    승패 인식 (OCR + 템플릿)              :p3b, after p3a, 5d
    상대 파티 아이콘 매칭                 :p3c, after p3b, 10d
    수동 보정 UI                         :p3d, after p3c, 4d

    section Phase 4 · 분석 & 출시
    통계 대시보드                         :p4a, after p3d, 7d
    최적화 / 실기기 테스트                :p4b, after p4a, 7d
    내부 테스트 배포                      :milestone, after p4b, 0d
```

### Phase 0 — PoC & 리스크 검증 (1~2주)
- [x] 최소 앱으로 MediaProjection 캡처 → 게임 화면 정상 캡처 확인 (`FLAG_SECURE` 미적용, Galaxy S21+ / Android 15 / `2400×1080`)
- [x] 게임 화면 1차 샘플 수집 — 한국어 `2400×1080 (20:9)` 팀 프리뷰·배틀·승리 결과 화면 (`samples/`, 패배 화면 및 타 종횡비·언어는 추가 수집 예정)
- [ ] 게임 이용약관 및 Play 정책 검토
- **Go/No-Go 판단**: **✅ Go** — 자동 인식 트래커로 진행 확정 (Phase 1 착수 가능)

### Phase 1 — 프로젝트 기반 (2주)
- [x] 멀티모듈 + Version Catalog + Convention Plugin 구성 (`build-logic`, `core:*`, `feature:*`)
- [x] Hilt, Compose, Navigation 세팅 (`@HiltAndroidApp`, `NavigationBar` + `NavHost`)
- [x] Room 스키마 v1 (`exportSchema = true`), DAO, Repository, 마스터 데이터(`species_seed.csv`) 시딩
- [x] GitHub Actions: lint, detekt, unit test, assembleDebug (`.github/workflows/android-ci.yml`)

### Phase 2 — 캡처 & 오버레이 (2주)
- [x] 온보딩: 오버레이/알림 권한 안내 플로우 (`feature:onboarding`)
- [x] `TrackerService` (Android 14+ 규칙 준수), 적응형 FPS `FrameSource` (`core:capture`)
- [x] 플로팅 버블 (드래그, 가장자리 스냅, 상태 색상), 퀵패널 (`core:overlay`, ComposeView)
- [x] 수동 승/패 기록 → **이 시점에서 이미 "반자동 트래커"로 사용 가능** (`OverlayService` 퀵패널 & `feature:tracker`)

### Phase 3 — 인식 파이프라인 (3~4주)
- [x] 해상도 정규화(`LetterboxDetector`) + ROI 프로필(`20:9` / `16:9` / 자동 감지) + 설정 프로필 선택
- [x] 화면 분류기(`ScreenClassifier`) & `BattleStateMachine` (연속 N프레임 디바운싱, 컷신 타임아웃, 쿨다운 중복 방지)
- [x] 승패 자동 인식 (ML Kit OCR v2 + 좌측 배너 시각 특징 융합, 다중 프레임 투표 → 자동 DB 저장)
- [x] 포켓몬 식별 기반 (`PerceptualHash` dHash + `FuzzyNameMatcher` 배틀 중 우상단 OCR 교차 검증) *(아이콘 템플릿 해시 에셋팩은 추가 보강 예정)*
- [x] 신뢰도 기반 "확인 필요" UX + 전적 승패 보정 액션 (`feature:history`)
- [x] 실제 `samples/` 11장 기반 **JVM 회귀 테스트 세트** (`SampleRegressionTest`, 100% 통과)

### Phase 4 — 분석 & 출시 준비 (2주)
- [x] 통계 대시보드: 전체 승률, 최근 10전 폼, 싱글/더블 포맷별 승률, 상대 포켓몬 조우 Top 10 & 조우 시 승률 (`feature:stats`)
- [x] 전적 상세/수정(승패·포맷·상대 닉네임·메모)/삭제, SAF 기반 CSV·JSON 내보내기 & JSON 가져오기 (`feature:history`, `feature:settings`, `MatchBackupSerializer`)
- [ ] 성능 프로파일링 (CPU/메모리/배터리), Baseline Profile
- [x] 개인정보처리방침(`docs/PRIVACY_POLICY.md`), 스토어 등록 자료 초안(`docs/PLAY_STORE_LISTING.md`) *(내부 테스트 트랙 배포는 릴리스 서명 키 구성 후 진행)*

### Phase 5 — 확장 (이후)
- [x] 내 선출(3/6, 더블 최대 4/6) 자동 인식 (`MyPickRecognizer` + 전적/통계 반영)
- [ ] 배틀 로그(턴 요약) *(추후 과제)*
- [ ] 위젯, 다크/라이트 테마 커스터마이징
- [ ] 클라우드 백업 (사용자 선택, 기본 OFF)
- [ ] 게임 UI 업데이트 대응용 ROI/템플릿 에셋 원격 갱신 (서명 검증)

---

## 8. 개발 환경 & 빌드

### 요구 사항
- Android Studio (최신 안정 버전)
- JDK 17
- Android 실기기 (에뮬레이터는 게임 실행/성능 측정에 부적합할 수 있음)

### 빌드 & 실행
```bash
./gradlew assembleDebug          # 디버그 빌드
./gradlew installDebug           # 기기 설치
./gradlew testDebugUnitTest      # 단위 테스트
./gradlew :core:recognition:test # 인식 파이프라인 회귀 테스트
```

### 품질 지표 (Definition of Done)
| 지표 | 목표 |
|---|---|
| 승패 인식 정확도 | ≥ 99% |
| 상대 포켓몬 Top-1 정확도 | ≥ 95% |
| 프레임 처리 시간 (분류 단계) | ≤ 30ms (중급 기기) |
| 트래킹 중 추가 배터리 소모 | 1시간당 ≤ 5%p (목표치) |
| 크래시 프리 세션 | ≥ 99.5% |

---

## 📄 라이선스 & 고지

- 본 프로젝트는 비공식 팬 메이드 도구이며, **(주)포켓몬, Nintendo, Creatures, GAME FREAK**과 무관합니다.
- Pokémon 및 관련 명칭은 각 권리자의 상표입니다.
- 라이선스: _TBD_
