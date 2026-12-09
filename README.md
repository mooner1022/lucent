<div align="center">

<img src="docs/screenshots/face.png" width="88" alt="루시아의 얼굴">

# Lucent

**Lucia의 안드로이드 앱.**<br>
홈서버에서 도는 1인용 비서 에이전트 루시아와 말하고, 맡긴 일을 지켜보고, 메모를 함께 붙여 둔다.

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-5B5BD6?logo=android&logoColor=white)
![Kotlin 2.4](https://img.shields.io/badge/Kotlin-2.4-5B5BD6?logo=kotlin&logoColor=white)
![프로토콜 판 2](https://img.shields.io/badge/%ED%94%84%EB%A1%9C%ED%86%A0%EC%BD%9C-%ED%8C%90%202-5B5BD6)

<br>

<picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/chat-dark.png"><img src="docs/screenshots/chat-light.png" width="23%" alt="대화: 루시아의 글과 표, 답을 기다리는 승인 카드"></picture>
&nbsp;
<picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/work-dark.png"><img src="docs/screenshots/work-light.png" width="23%" alt="맡은 일: 기다리는 중, 하는 중, 예정, 끝남"></picture>
&nbsp;
<picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/notes-dark.png"><img src="docs/screenshots/notes-light.png" width="23%" alt="메모: 색이 다른 스티커 메모들"></picture>
&nbsp;
<picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/settings-dark.png"><img src="docs/screenshots/settings-light.png" width="23%" alt="설정: 일하는 방식, 휴대폰 기능, 알림"></picture>

<sub>대화 · 맡은 일 · 메모 · 설정</sub>

</div>

<br>

## 무엇을 하나

| 자리 | 하는 일 |
|---|---|
| **대화** | Discord와 같은 루시아, 같은 기억. 글 속의 표와 파일을 앱 안에서 보고, 커스텀 이모지와 스티커를 함께 쓴다. |
| **승인** | 루시아가 내 답을 기다리는 일은 카드로 온다. 버튼을 누르거나 값을 넣어 답한다. |
| **맡은 일** | 루시아와 다른 에이전트가 맡은 일, 둘이 나눈 대화방을 본다. 끝나지 않은 일은 "지금"에 모인다. |
| **메모** | 루시아와 함께 붙이고 고치고 떼는 스티커 메모. |
| **휴대폰 기능** | 내가 켠 것만 루시아에게 내준다: 지금 위치, 받은 알림 읽기, 알림에 답장. |
| **이어짐** | 집 안과 밖의 주소 가운데 닿는 쪽으로 붙고, 끊긴 사이의 말은 이어 받는다. 다른 기기에서 한 말도 같은 대화에 보인다. |

<div align="center">
<br>
<picture><source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/wide-dark.png"><img src="docs/screenshots/wide-light.png" width="80%" alt="넓은 화면: 왼쪽의 세로 바, 대화, 오른쪽의 지금 판"></picture>

<sub>넓은 화면에서는 바가 옆에 서고 "지금"이 대화 곁에 놓인다</sub>
</div>

## 만들기

```sh
./gradlew :app:assembleDebug
```

만든 앱을 처음 열면 서버 주소와 토큰을 묻는다. 운영 서버 없이 써 보려면 저장소의 가짜 서버(`tools/fake-lucia`)에 붙인다. 자세한 것은 [개발 안내](docs/development.md)에 있다.

## 문서

| 문서 | 내용 |
|---|---|
| [개발 안내](docs/development.md) | 기능 자세히, 만들기와 시험, 가짜 서버, 코드의 구조, 아직 정해지지 않은 것 |
| [디자인 "맑음"](docs/design.md) | 색, 모양, 글자, 움직임과 화면의 짜임. 눌러 보는 견본은 [`docs/design-next`](docs/design-next/index.html) |
| [접속 API](docs/app-api.md) | 앱과 데몬이 주고받는 사양(프로토콜 판 2). 그 뒤에 바뀐 것은 [변경 기록](docs/app-api-changes.md) |
| [이모지와 스티커](docs/app-expressions.md) | 확장 사양. 앱 쪽 구현은 [`emotes.md`](docs/emotes.md) |
| [푸시](docs/push.md) | FCM 설정과 알림을 치우는 규칙 |
| [휴대폰 기능](docs/phone-tools.md) | 루시아에게 내주는 기능과 그 한계 |
| [PC 클라이언트 갱신 사항](docs/desktop-client-update.md) | 같은 사양을 쓰는 데스크톱 앱이 맞춰야 할 것 |
