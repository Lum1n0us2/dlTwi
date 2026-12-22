# 이전 앱 분석과 구현 결정

사용자가 제공한 APK를 실행하지 않고 Android 빌드 도구로 매니페스트와 리소스를 확인하고, DEX 두 개에서 클래스 이름과 문자열을 확인했다. 원본 바이너리, 코드, 리소스와 인증 정보는 이 저장소에 포함하지 않았다.

| 확인 항목 | 정적 분석 결과 |
| --- | --- |
| 패키지 | `downloadtwittervideo.twitterdownloader.twittervideodownloader.twittersaver` |
| 버전 | 2.4.4R (214203154), 최소 SDK 25, 대상 SDK 36 |
| SHA-256 | `b4cb9457446d4c68a7f1645704f31a4267e5611f5b81f93d8fd6ff04af537cd1` |
| 공유와 저장 | `ShareActivity`가 `ACTION_SEND`와 `text/plain`을 받는다. `HistoryActivity`, 영상·사진 기록 프래그먼트, `FastSaverService`가 있다. |
| 조회 관련 단서 | 로그인 액티비티 3개, 게스트 활성화 경로, 여러 고정 GraphQL 경로와 `TweetResultByRestId`, `TweetDetail` 문자열이 있다. |
| 파일 판별 단서 | `video_info`, `variants`, `bitrate`, `media_url_https`, `extended_entities` 문자열이 있다. |

고정된 조회 경로나 로그인 절차가 바뀌면 구버전이 작동하지 않을 수 있다. 정적 분석만으로 장애의 정확한 원인을 확인할 수는 없다.

## 다운로드 기록 화면

첨부 APK의 레이아웃 XML에서 `item_recent_topmodel`의 상단 목록, `item_recent_model`의 제목과 이동 아이콘 및 `rv_history`, `item_recent_model_sub`의 썸네일과 표시용 이미지 두 개를 확인했다. `activity_history`에는 페이지 전환과 하단 탐색 영역이 있고 영상과 사진용 레이아웃이 별도로 있다. 첨부 화면에서 확인한 4열 2줄 구성을 홈에 적용했다.

dlTwi는 Android의 로컬 썸네일 API를 먼저 사용한다. 기기가 다운로드 URI의 썸네일을 제공하지 않으면 사진은 축소 디코딩하고 영상은 프레임을 추출한다. 전체 화면은 보이는 셀을 재사용하고 백그라운드에서 썸네일을 읽는다.

## dlTwi 구현

- **조회**. 공개 게시물 번호만 두 외부 조회 서비스의 지정된 HTTPS 주소에 순차적으로 전달한다. 첫 서비스에서 지원 파일을 받으면 두 번째 서비스는 호출하지 않는다. 응답 게시물 번호가 다르면 무시한다.
- **파일 선택**. MP4 직접 링크를 추려 중복을 없애고, 비트레이트가 있는 변형을 높은 순으로 보여 준다. 사진은 원본 크기를 요청한다. 외부 플레이어나 임의의 리디렉션은 따라가지 않는다.
- **저장**. 파일 전체를 메모리에 올리지 않고 64 KiB 단위로 복사한다. MediaStore의 대기 상태로 작성한 다음 파일 형식과 전송 길이를 확인하고 공개한다. 오류나 취소 시 해당 임시 항목을 삭제한다. 먼저 완료한 파일은 남는다.
- **플랫폼**. Kotlin에서 공유 인텐트, MediaStore, 포그라운드 서비스와 기본 위젯을 직접 사용한다. 네트워크와 디스크 I/O가 중심이라 네이티브 바인딩이나 별도 ABI별 라이브러리가 필요하지 않다. Android 10부터 지원해 공용 저장소 쓰기 권한을 피했다.
