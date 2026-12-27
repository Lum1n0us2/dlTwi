# LumiTwiTake

X(트위터)에서 공유한 사진과 동영상을 저장하고, 기기에 받은 파일을 다시 볼 수 있는 한국어 Android 앱입니다. Android 10 이상에서 사용할 수 있습니다.

[2.0.1 APK 다운로드](https://github.com/Lum1n0us2/dlTwi/releases/download/v2.0.1/LumiTwiTake-2.0.1.apk) · [릴리스와 체크섬](https://github.com/Lum1n0us2/dlTwi/releases/tag/v2.0.1) · [구버전과 기능 비교](docs/analysis.md) · [테스트 기록](docs/quality.md)

**dlTwi를 쓰던 경우** 새 패키지 `io.github.lum1n0us2.lumitwitake`가 별도로 설치됩니다. 이전 앱과 저장 파일은 그대로 남습니다. 로그인과 기록은 자동으로 옮겨지지 않습니다. 새 파일은 `Download/LumiTwiTake`에 저장됩니다.

<p>
  <img src="docs/v2/recent-grid.png" width="242" alt="최근 다운로드 8개와 계정별 기록을 볼 수 있는 홈">
  <img src="docs/v2/all-rows.png" width="242" alt="보관함의 파일 목록과 선택, 정렬, 필터">
  <img src="docs/v2/recent-dark.png" width="220" alt="작은 화면에 표시한 어두운 테마의 홈">
</p>

Android 15 테스트 화면입니다. 예시 기록과 [풍경 사진](https://unsplash.com/license)은 배포 앱에 포함되지 않습니다.

## 링크에서 저장하기

1. X에서 **공유 → LumiTwiTake**를 누르거나 앱의 **붙여넣기**를 누르면 바로 조회합니다. 직접 입력했거나 키보드로 붙였다면 **미디어 찾기**를 누르세요. 최근 파일이 보이면 오른쪽 아래 **＋**로 링크 입력란을 엽니다.
2. 필요한 파일만 고르거나 **전체 선택**을 누르세요. 영상의 해상도를 눌러 화질을 고를 수 있고, 표지를 제공하는 영상은 표지도 함께 저장할 수 있습니다.
3. **저장**을 누르세요. 이전 기록과 겹치면 다시 받을지 묻습니다. 저장 중 버튼을 다시 누르면 남은 전송을 취소합니다. 이미 완료한 파일은 남습니다.

**설정 → 빠른 저장**을 켜면 공유나 앱의 붙여넣기로 찾은 파일을 3초 후에 저장합니다. 자동 저장을 취소하거나 파일 선택과 화질을 바꿀 수 있습니다. 기본은 꺼짐입니다.

**설정 → 동시 다운로드**에서 한 번에 받을 파일을 1~3개로 정합니다. 기본은 1개이며, 메모리 사용량이 큰 HLS 영상 조립은 한 번에 하나씩 진행합니다. **저장 폴더**에서 한 폴더, 사진과 동영상별, 계정별, 계정과 날짜별로 정리할 수 있습니다.

## 로그인과 비공개 게시물

홈의 **X 계정**에서 x.com에 로그인한 뒤 **닫기**를 누르세요. 이후 모든 링크를 같은 입력란에서 처리합니다. X가 발급한 영구 쿠키와 서버 세션이 유효한 동안 같은 로그인 상태를 사용합니다. 세션이 만료되면 다시 로그인하세요.

- Android 시스템 WebView가 여러 프로필을 지원하면 **X 계정 → 계정 1 ▾**에서 3개까지 선택해 각각 로그인할 수 있습니다. 마지막으로 고른 프로필을 다음 조회에도 사용합니다. WebView의 로그인 정보는 프로필마다 분리되고 다운로드 기록과 저장 폴더는 공통입니다.
- **로그아웃 → 지우기**를 누르면 선택한 프로필의 웹 로그인 정보와 캐시를 지웁니다. 다운로드한 파일과 기록은 남습니다.
- X의 민감한 콘텐츠 안내가 남아 있으면 **원문에서 직접 확인**을 누르고 X에서 **보기**를 선택하세요. 같은 화면에서 미디어를 다시 찾습니다. 영상 주소가 없으면 영상을 한 번 재생한 뒤 **다시 찾기**를 누르세요. 이때 재로그인하거나 공개 링크로 보낼 필요가 없습니다.
- 조회 시간이 초과되면 먼저 인터넷 연결을 확인하고 **다시 찾기**를 누르세요.
- 본인 글이나 팔로우 승인을 받은 계정 등 X에서 현재 계정으로 볼 수 있는 글만 지원합니다. 로그인 화면은 직접 열 때 표시합니다.

저장할 권한이 있는 파일만 이용하세요. 비공개 글에서 저장한 파일도 기기의 일반 다운로드 폴더에 들어가며 갤러리와 백업 앱에 표시될 수 있습니다.

## 보관함

- 홈에 가장 최근 파일을 크게 표시합니다. **최근 다운로드** 옆의 격자 아이콘으로 4열 2줄 미리보기와 목록을 전환합니다. 마지막 선택을 기억합니다.
- **보관함**에서는 전체, 동영상, 사진으로 나누거나 시각과 파일 이름으로 정렬합니다. **자주 저장한 계정**은 최근 256건을 기준으로 상위 8개 계정을 보여 줍니다.
- 썸네일을 눌러 앱에서 영상을 재생하거나 사진을 확대하세요. 길게 누르면 공유, 원문 열기, 링크 복사, 다시 받기, 파일 삭제 등을 선택할 수 있습니다.
- **선택 → 선택 작업**에서 여러 파일을 공유하거나 지울 수 있습니다. **기록에서 빼기**와 설정의 **기록 지우기**는 파일을 남깁니다. **기기에서 파일 삭제**는 확인 후 파일까지 지웁니다.

## 지원 범위와 개인정보

- `x.com`, `twitter.com` 게시물 주소에서 최대 4개의 사진, MP4, MP4로 제공되는 애니메이션과 일부 비암호화 HLS 주문형 영상(fMP4)을 지원합니다. 단축 링크는 원문을 연 뒤 공유하세요. 삭제된 글, 접근할 수 없는 글, 실시간 방송, 암호화된 영상, 외부 플레이어는 지원하지 않습니다.
- 기본 설정에서는 게시물 번호를 X의 공개 임베드 서비스(`publish.x.com`)로 확인합니다. 응답의 원문 번호가 요청과 일치하는 공개 글에 한해 [FxTwitter](https://github.com/FixTweet/FxTwitter)와 필요시 [VxTwitter](https://github.com/dylanpdx/BetterTwitFix)에 해당 번호를 보냅니다. 공유한 본문, 추적 매개변수와 계정 쿠키는 보내지 않습니다.
- 공개 여부를 확인할 수 없거나 공개 조회에 실패하면 앱 안의 X 세션으로 지정한 게시물을 확인합니다. 링크를 넣어도 X 화면으로 자동 이동하지 않습니다. **설정 → 공개 글 외부 조회 → 끄기**를 선택하면 X 세션만 사용합니다. **공개 링크로 다시 조회**는 번호를 외부로 보내므로 공개 글임이 확실할 때만 사용하세요.
- 로그인 폼이나 쿠키 값을 별도로 읽어 저장하지 않습니다. X의 웹 로그인 정책, 페이지 구조와 미디어 주소의 유효 기간에 따라 조회에 실패할 수 있습니다. 미디어는 `pbs.twimg.com`과 `video.twimg.com`에서 HTTPS로 받습니다.
- 클립보드는 사용자가 **붙여넣기**를 누를 때만 읽습니다. 파일 이름, 기기 내 주소, 형식, 크기와 저장 시각은 앱 전용 SQLite에 보관합니다. 갤러리 전체에 대한 읽기 권한은 요청하지 않습니다.

## 빌드

JDK 21, Android SDK Platform 35와 Build Tools 35.0.0을 설치하고 `ANDROID_HOME`을 설정합니다. Android Studio로 이 폴더를 열어도 됩니다.

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew assembleRelease
```

- 개발용 APK는 `app/build/outputs/apk/debug/`에 생성됩니다.
- 로컬 배포본은 `app/build/outputs/apk/release/app-release-unsigned.apk`에 생성됩니다. 설치 전에 서명해야 합니다. GitHub Actions의 2.0.1 서명 단계에서는 저장소의 `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` 시크릿을 사용합니다. 업데이트에는 같은 서명 키와 더 큰 `versionCode`가 필요합니다.
- 테스트는 기본적으로 실제 게시물에 접속하지 않습니다. 공개 영상으로 확인할 때는 저장 경로를 지정합니다.
- 원문 선택 로직은 Node.js와 linkedom 0.18.12로 검증할 수 있습니다. 아래 명령은 테스트용 임시 디렉터리에만 의존성을 설치합니다.

```sh
./gradlew testDebugUnitTest --tests '*.TransferTest.optionalPublicPostSmokeTest' -Ddltwi.smoke="$PWD/build/smoke.mp4"
./gradlew testDebugUnitTest --tests '*.ScreenTest.optionalSharedMixedMediaThroughSaveService' -Ddltwi.mixed="$PWD/build/mixed"
deps="$(mktemp -d)"
npm install --ignore-scripts --prefix "$deps" linkedom@0.18.12
NODE_PATH="$deps/node_modules" node tests/visible-post.cjs
```

## 출처

앱은 Kotlin, Android SDK와 AndroidX WebKit으로 구현했습니다. [design3.md](design3.md)의 색상과 여백, 타이포그래피를 적용했습니다. [Lucian UX/UI Prompt](https://lucianlabs.dev/uxui-prompt/)의 #004, #292, #433을 Android 뷰로 옮겼습니다. [라이선스 고지](NOTICE.md)
