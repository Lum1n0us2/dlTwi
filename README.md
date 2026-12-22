# dlTwi

Android 10 이상에서 공개 X(트위터) 게시물의 영상과 사진을 저장하는 한국어 앱입니다.

[최신 APK 받기](https://github.com/Lum1n0us2/dlTwi/releases/latest) · [구버전 분석과 설계](docs/analysis.md) · [화면과 검증 기록](docs/quality.md)

## 사용법

1. X의 게시물에서 공유를 누르고 **dlTwi**를 선택합니다. 앱에서 **붙여넣기**를 눌러도 됩니다.
2. **미디어 찾기**를 누릅니다. 저장할 파일을 체크하고, 영상에 화질이 여러 개면 해상도를 눌러 고릅니다.
3. **저장**을 누릅니다. 파일은 기기의 `Download/dlTwi`에 들어갑니다. 진행 중에 같은 버튼을 누르면 남은 전송이 취소됩니다.
4. **최근 저장**에서 파일을 누르면 기기의 뷰어로 열립니다. 기록을 지워도 파일은 남습니다.

<p>
  <img src="docs/light.png" width="216" height="468" alt="밝은 테마에서 링크를 붙여넣는 첫 화면">
  <img src="docs/dark.png" width="234" height="468" alt="어두운 테마에서 공유 링크를 받은 화면">
</p>

Android 15 테스트 화면입니다. 오른쪽 주소는 공유 동작 확인용 예시입니다.

## 지원 범위

- `x.com`과 `twitter.com`의 게시물 주소를 인식합니다. 단축 URL은 원래 게시물을 연 다음 공유해 주세요.
- 한 게시물에 있는 최대 4개의 MP4 영상, MP4로 제공되는 애니메이션, 원본 사진을 지원합니다. 제공되는 화질은 게시물과 조회 서비스에 따라 달라집니다.
- 비공개, 삭제, 로그인 제한 게시물과 라이브 스트리밍, 외부 플레이어, HLS 전용 영상은 지원하지 않습니다. 본인이 저장할 권한이 있는 미디어만 이용하세요.
- 이전 앱과 별도로 설치됩니다. 로그인 정보와 저장 기록은 가져오지 않습니다.

## 네트워크와 기기 정보

조회 요청에는 게시물 번호가 들어갑니다. [FxTwitter](https://github.com/FixTweet/FxTwitter)를 먼저 사용하고, 조회가 실패하거나 지원하는 파일이 없으면 [VxTwitter](https://github.com/dylanpdx/BetterTwitFix)를 사용합니다. 이들 서비스의 응답 형식이나 사용 제한이 바뀌면 조회가 중단될 수 있습니다.

공유 문구, URL의 추적 매개변수, X 계정 정보는 전송하지 않습니다. 미리보기와 파일은 `pbs.twimg.com`, `video.twimg.com`에서 HTTPS로 받습니다. 각 서버는 요청자의 IP 주소와 해당 요청 내용을 볼 수 있습니다. 앱에 로그인하거나 별도 API 키를 넣을 필요가 없습니다.

클립보드는 **붙여넣기**를 누를 때만 읽습니다. 최근 저장 목록은 파일 이름, 기기 내 주소, 형식, 크기, 저장 시각을 최대 20건까지 앱 전용 공간에 보관합니다. 전체 사진이나 파일을 읽는 권한은 요청하지 않습니다.

## 빌드

JDK 21, Android SDK Platform 35와 Build Tools 35.0.0을 설치하고 `ANDROID_HOME`을 설정합니다. Android Studio로 이 폴더를 열어도 됩니다.

```sh
./gradlew testDebugUnitTest assembleDebug
./gradlew assembleRelease
```

- 개발용 APK는 `app/build/outputs/apk/debug/`에 생성됩니다.
- 배포본은 `app/build/outputs/apk/release/app-release-unsigned.apk`를 개인 키로 서명해야 합니다. 업데이트에는 직전 릴리즈와 동일한 키와 더 큰 `versionCode`가 필요합니다.
- 테스트는 기본적으로 실제 게시물에 접속하지 않습니다. 공개 영상으로 확인할 때는 저장 경로를 지정합니다.

```sh
./gradlew testDebugUnitTest --tests '*.TransferTest.optionalPublicPostSmokeTest' -Ddltwi.smoke="$PWD/build/smoke.mp4"
```

## 출처

앱은 Kotlin과 Android SDK로 새로 구현했습니다. [Lucian UX/UI Prompt](https://lucianlabs.dev/uxui-prompt/)의 #004와 #433을 Android 뷰로 옮겼습니다. [라이선스 고지](NOTICE.md)
