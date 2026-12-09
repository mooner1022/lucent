# 개발 안내

Lucent를 만들고 시험하고 고칠 때 보는 문서다. 앱이 무엇인지와 화면은 [`README.md`](../README.md)에, 지켜야 할 규칙은 [`CLAUDE.md`](../CLAUDE.md)에, 디자인 언어는 [`design.md`](design.md)에 있다.

Lucia(홈서버에서 도는 1인용 비서 에이전트)의 안드로이드 클라이언트. 접속 API 사양은 [`app-api.md`](app-api.md)(프로토콜 판 2)이고, 그 뒤에 바뀐 것은 [`app-api-changes.md`](app-api-changes.md)에 있다(주 모델 고르기, 바꾸기 전에 대화 정리하기, 앱이 내준 기능을 루시아가 부르기, 루시아의 프로필 그림과 보이는 이름, 기기가 여럿이어도 한 대화, 다른 에이전트와 대화방).

## 기능

- 네 자리: 앱의 주 화면은 하나이고, 아래의 뜬 바(넓은 화면에서는 왼쪽의 세로 바)로 대화 · 맡은 일 · 메모 · 설정을 오간다. 데몬에 없는 기능의 자리(맡은 일, 메모)는 바에서 빠진다.
- 대화: Discord와 같은 루시아, 같은 기억. 진행 안내, 파일, 승인 카드(버튼·값 입력)를 받는다. 루시아의 글 속 표는 표로 그린다. 그림·마크다운·글 파일은 앱 안에서 미리 본다. 데몬이 관리하는 커스텀 이모지와 스티커를 함께 쓴다(규격 [`app-expressions.md`](app-expressions.md), 앱 쪽 구현 [`emotes.md`](emotes.md)).
- 사이트 로그인: 루시아가 사이트에 로그인해야 할 때 카드의 입력창에서 아이디와 비밀번호를 넣는다(값은 보내는 것 말고 어디에도 남기지 않는다). 사이트가 사람 확인(캡차)을 띄우면 데몬의 브라우저 화면을 넘겨받아 직접 누르고 적어 푼다(토큰에 `browser_handover` 범위가 있을 때).
- 루시아의 얼굴: 루시아가 스스로 정한 프로필 그림을 받아 머리말·대화 줄·메모·빈 화면·알림에 쓴다. 정한 그림이 없으면 앱의 기본 모습이다([`design.md`](design.md) 10장).
- 한 대화: 데스크톱 앱 등 다른 기기에서 한 말과 그 답도 같은 타임라인에 보인다(그 기기를 말풍선 위에 적는다). 대화 화면을 보면 봤다고 알리고(`seen`), 다른 기기에서 본 알림은 치운다([`push.md`](push.md)).
- 맡은 일과 에이전트: 루시아가 맡은 일, 일을 맡기거나 의견을 묻는 다른 에이전트, 둘이 나눈 대화방을 본다(맡은 일 자리, 멀티 에이전트를 아는 데몬일 때만). 지금 끝나지 않은 일은 머리말의 "지금" 단추(넓은 화면에서는 옆 판, 펼친 폴더블의 폭에서는 옆에서 들어오는 시트)로 바로 본다. 읽기만 하고, 만들기·멈추기·끼어들기는 데몬의 관리 화면에서 한다([`design.md`](design.md) 6·8장).
- 메모: 루시아와 함께 붙여 두는 스티커 메모(사양 6.8). 종이를 눌러 고치고, 색을 고르고, 떼어 낸다. 데몬과 맞추는 일은 `NotesStore`가 하고(메모는 40장까지), 기기에는 `files/notes.json` 하나만 둔다.
- 휴대폰 기능: 사용자가 켠 것만 루시아에게 내준다. 지금 위치, 휴대폰에 온 알림 읽기, 답장 단추가 있는 메신저 알림에 답장(보내기 전에 묻는다). [`phone-tools.md`](phone-tools.md)
- 연결: WebSocket(`/v1/ws`)과 HTTP(`/v1/...`). 집 안(LAN·VPN)과 밖(공개 주소)을 둘 다 저장해 두고 닿는 쪽으로 붙는다.
- 끊김: `seq`·`ack`·`hello.resume`으로 놓친 프레임을 이어 받고, 앱이 꺼져 있으면 FCM이 깨운다(설정 필요, [`push.md`](push.md)).
- 보안: 토큰은 Android Keystore 키로 감싸 저장, 밖에서는 https만, 값 입력창과 넘겨받은 브라우저 화면은 화면 캡처에서 가린다.

## 만들기

```sh
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk (applicationId dev.mooner.lucent.debug)
./gradlew :app:testDebugUnitTest    # 프로토콜·저장소·연결·화면 묶음·장면·움직임 길이·이모지·스티커·파일 미리보기·마크다운 표·그림 자리·명령(권한 모드, 주 모델)과 대화 정리·휴대폰 기능·프로필 그림과 이름·한 대화(sent, seen, 기록 맞추기)·Firebase 값·입력 칸이 있는 카드·브라우저 화면 넘겨받기·에이전트와 대화방·"지금"의 묶음·메모(맞추기 규칙, 저장소) 시험
./gradlew :app:lintDebug
```

`local.properties`에 `sdk.dir`이 필요하다(커밋하지 않는다). 툴체인은 StarLight와 같다(AGP 8.13.2, Kotlin 2.4.20, ViewBinding, Markwon, Coil).

## 가짜 서버로 시험하기

운영 데몬에 토큰을 발급하지 않고 앱을 시험하는 사양 구현체가 `tools/fake-lucia/`에 있다.

```sh
python3 -m venv .venv && .venv/bin/pip install -r tools/fake-lucia/requirements.txt
.venv/bin/python -u tools/fake-lucia/server.py --port 18790   # --scopes security_mode,app_tools: 권한 모드 바꾸기, 휴대폰 기능 부르기. --no-profile: 프로필 그림이 없는 예전 데몬. --no-shared: 한 대화·seen이 없는 예전 데몬. --no-agents: 멀티 에이전트가 없는 예전 데몬. --no-notes: 메모가 없는 예전 데몬
# 앱에서: 집 안 주소 <호스트 IP>:18790, 토큰은 서버가 출력하는 값
```

말에 `card`, `code`, `file`, `image`, `preview`, `long`, `note`, `emoji`, `dropme`, `revoke`, `where`, `notices`, `avatar`(루시아가 프로필 그림을 바꾼다), `noavatar`(없앤다)를 넣으면 시나리오가 돈다(한글 낱말도 된다).
`/_dev/send?kind=text&body=..`, `/_dev/drop`, `/_dev/reset`, `/_dev/state`, `/_dev/slow?ms=..`(느린 내려받기), `/_dev/fail?n=..`(내려받기 실패), `/_dev/invoke?method=..&params=..`(루시아가 휴대폰 기능을 부른 것처럼), `/_dev/profile?set=1|2|big|photo|wide|bad|huge|gone|none`(프로필 그림 바꾸기)·`?name=..`(보이는 이름), `/_dev/desk?body=..`(다른 기기에서 한 말과 그 답), `/_dev/alert?seq=..`, `/_dev/seen?seq=..`, `/_dev/rooms?body=..`(대화방에 말 더하기. `&new=제목`은 새 방, `&status=done|failed|cancelled`는 닫기), `/_dev/agents?remove=ID|add=ID|pic=ID:1|2|none|status=ID:on|off|attention`(에이전트 목록 바꾸기), `/_dev/notes`(메모 보기)·`?add=글`·`?edit=ID&text=글`·`?remove=ID`·`?fill=1`(루시아가 메모를 붙이고 고치고 떼고 40장까지 채우기)는 시험용 조작 입구다(사양에 없다). 글 속의 표는 `/_dev/send?kind=text&body=..`로 보내 본다.

## 구조

코드는 `app/src/main/java/dev/mooner/lucent/` 아래에 있다.

| 위치 | 하는 일 |
|---|---|
| `protocol/` | 프레임·데이터 형식(사양 5~9장), 파서·인코더. 모르는 필드·`type`은 무시 |
| `net/` | `GatewayClient`(WebSocket, 백오프·핑·길 두 개), `GatewayApi`(HTTP), `AddressPolicy`(평문 허용 범위) |
| `data/` | `ChatStore`(SQLite, `lastSeq`와 프레임을 한 트랜잭션에), `AppSettings`(Keystore), `ExpressionStore`(이모지·스티커 목록과 그림의 기기 사본), `ProfileStore`(프로필 그림과 보이는 이름의 기기 사본), `HistoryLines`(기록 본문의 설명 줄, 기록 항목을 화면의 줄로), `Expressions`(목록에서 찾기, 글 속 `:name:`과 기록의 스티커 줄 읽기), `FilePreviews`(앱 안에서 보일 파일 가리기, 넘길 때의 종류, 파일 줄의 아이콘 갈래, 글 파일 읽기와 줄 꺾기), `MarkdownBlocks`(마크다운에서 표 가르기), `NotesStore`(메모를 데몬과 맞추고 기기에 두는 한 곳)와 `NoteBook`(맞추는 규칙), `Commands`(명령의 지금 값·선택지 이름, 모델을 바꾸기 전에 대화 정리를 권할지, 정리의 답에 따라 할 일) |
| `LucentHub` | 연결·저장·알림·푸시를 묶는 중심(StarLight의 `AgentHub` 자리). 프레임을 순서대로 처리하고 ack. 대화 화면을 보면 `seen`을 보내고, 다른 기기에서 본 알림을 치운다(규칙은 `notify/Seen`). 루시아가 부른 휴대폰 기능을 넘기고 답장 물음을 쥔다 |
| `tools/` | 루시아에게 내주는 휴대폰 기능(사양 7.2): 목록(`ToolSpecs`), 처리(`PhoneTools`), 위치(`LocationReader`), 알림 리스너(`NotificationWatcher`)와 기록(`NotificationLog`), 알림 읽기와 답장 단추(`NoticeDigest`, `NoticeReplies`) |
| `ui/chat` | 앱의 주 화면 `ChatActivity`(대화 자리와 바·세로 바로 오가는 네 자리의 틀). `ChatScene`이 지금 상황에서 대화 화면이 무엇을 보일지 정하고, `ChatRows`가 저장된 줄을 화면의 줄로 바꾼다. `AddSheet`(+ 단추의 시트), `ExpressionPanel`(키보드 자리의 이모지·스티커 판), `ImageBox`(대화 속 그림의 자리) |
| `ui/main` | 자리를 오가는 길: `NavBar`(아래의 뜬 바, 넓은 화면의 세로 바, 맡은 일 안의 갈래 바 — 한 부품의 세 모양), 자리의 꼴 `TabPane`과 공통 틀 `TabPage`(큰 제목, 구르는 본문, 바 위 도구 하나) |
| `ui/header` | 대화 머리말의 얼굴과 상태의 점(`PresenceAvatarView`)과 기색(`Mood`) |
| `ui/agents` | 맡은 일 자리(`WorkTab`: 맡은 일 · 에이전트 · 대화방 세 갈래), 목록을 읽고 그리는 `WorkPane`(한 갈래씩. `Part`와 놓이는 면 `Surface`로 `WorkTab`과 "지금"이 같이 쓴다), "지금"(좁은 화면의 시트 `NowSheet`, 넓은 화면의 대화 옆 판)과 대화방 보기(`RoomActivity`, 읽기만). 얼굴은 `AgentFaces`, 줄의 글은 `WorkTexts`, 상태의 표시는 `WorkGlyph`, 상태별 묶음과 "지금"의 요약은 `NowGroups`. 쪽과 말을 합치는 규칙은 `data/Rooms.kt`, 에이전트 목록과 그림의 기기 사본은 `data/AgentStore` |
| `ui/notes` | 메모 자리(`NotesPane`: 종이를 쌓아 보이고 "새 메모"), 고치는 시트(`NoteSheet`), 종이의 색과 얼굴(`NoteLook`) |
| `ui/handover` | 브라우저 화면 넘겨받기(`HandoverActivity`, 그림을 보이고 누른 자리를 되돌리는 `FrameView`·`FrameMap`) |
| `ui/setup`, `ui/settings` | 처음 설정 화면(서버 주소, 토큰, 푸시의 Firebase 값), 설정 자리(`SettingsPane`) |
| `ui/common` | 마크다운(`Markdown`)과 그 속의 표(`MarkdownTable`), 이모지 제거(`Plain`), 커스텀 이모지 그리기(`EmojiSpans`), 바텀 시트(`SheetDialog`, `CommandSheet`), 묶음과 줄(`Sections`, `Rows`), 파일 받기(`FileActions`)와 미리보기 시트(`FilePreview`: 그림·마크다운·글·PDF), PDF 쪽 그리기(`PdfPages`), 그림을 크게 보는 화면(`ImageViewerActivity`), 루시아의 얼굴을 눌러 프로필 그림 크게 보기(`FaceViewer`), 글 고르기 시트(`TextSheet`), 위아래 끝이 스러지는 목록(`EdgeFadeRecyclerView`), 잠깐 뜨는 안내(`Peeks`, StarLight와 같은 PeekAlert 라이브러리: `app/libs/PeekAlert-release.aar`), 답장 물음 시트(`ReplyAskSheet`), 값 입력창, 시스템 막대·여백(`Insets.kt`), 일하는 중의 꽃(`BlossomView`), 움직임(`Motion`)과 햅틱(`Haptics`) |

## 디자인

디자인 언어는 [`design.md`](design.md)("맑음")에 있고, 눌러 볼 수 있는 견본은 [`design-next/index.html`](design-next/index.html)이다. 깔끔함이 먼저다: 흰 바탕에 잉크, 붓꽃색 하나, 면의 밝기로 가르고 테두리를 쓰지 않는다. 화면은 평평한 바탕 하나이고, 루시아의 말은 말풍선 없이 바탕에 바로 쓴다(말풍선은 내 말뿐). 호박색은 루시아가 나를 기다리는 것(승인 대기)에만 쓴다. 루시아의 상태는 머리말의 상태 점과 한 줄이, 뒤에서 하는 일은 "지금"이 말한다. 움직임과 햅틱은 한 벌이다(12장).
개발 빌드에서는 테마·화면 폭·열 자리를 인텐트로 정해 볼 수 있다(`--ez night true`, `--ez wide true`, `--ez fold true`, `--es tab chat|work|notes|settings`). 답장 물음 시트는 `--es dev_reply_ask "글"`로 띄워 본다. 알림 읽기와 답장의 왕복은 시험용 상대 앱 [`tools/reply-probe`](../tools/reply-probe/README.md)로 본다.

## 아직 정해지지 않은 것

- **로고·심볼(앱 아이콘)**: 자리표시다. `res/drawable/ic_logo_placeholder.xml`만 바꾸면 된다. 기본 아바타와 큰 초상은 캐릭터 그림에서 잘라 쓴다(`res/drawable-nodpi/lucia_avatar.webp`, `lucia_portrait.webp`). 루시아가 프로필 그림을 정하면 그 그림이 대신 보인다.
- Firebase 설정(`google-services.json`)은 저장소에 없다. 받은 그대로 빌드한 앱에서는 처음 설정 화면(나중에는 설정 → 알림 → 푸시)에서 그 파일을 불러오거나 값을 직접 넣는다. 빌드에 넣어 두려면 빌드 종류의 폴더에 둔다([`push.md`](push.md)).
- 휴대폰 기능을 앱이 닫혀 있을 때도 부르게 하기: 지금은 Lucent가 열려 있을 때(와 그 뒤 30초)만 연결돼 있다([`phone-tools.md`](phone-tools.md)).
- 글 속의 움직이는 이모지(지금은 첫 장면만 보인다)와 글·스티커를 한 메시지로 보내기([`emotes.md`](emotes.md)).
