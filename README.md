# 찰칵글자 (PhotoTextConverter)

사진 속 글자를 읽어 한·영·중·일로 번역하고 소리로 들려주는 안드로이드 앱입니다.
모든 인식·번역·읽기가 무료이며, 번역은 인터넷 없이 기기 안에서(Google ML Kit On-Device Translation) 이뤄집니다.

## 기능

1. **사진 속 글자 인식** — 카메라 촬영 또는 갤러리 선택. Google ML Kit 문자 인식(한국어·영어·일본어·중국어)을 자동 실행하고, 글자 종류로 원문 언어를 추측해 선택칸을 맞춰 줍니다.
2. **한·영·중·일 상호 번역** — 원문 언어와 번역 언어를 골라 번역합니다. 번역 결과도 직접 고칠 수 있습니다.
3. **번역팩 한 번에 받기** — 첫 화면에서 Wi-Fi로 한국어·영어·중국어·일본어 번역팩 4개를 한 번에 내려받습니다. (구글 정책상 번역팩은 앱에 미리 담을 수 없어 기기에서 직접 받습니다. 합계 약 100MB)
4. **음성 읽기(TTS)** — 원문과 번역문을 각각 읽어 줍니다.
   - **남성 / 여성** 선택
   - **톤·속도 5가지** 프리셋: 차분하게 · 기본 · 밝게 · 또박또박 · 빠르게
   - 안드로이드 내장 `TextToSpeech`만 사용(유료 API 없음). 기기에 설치된 음성 중 언어에 맞는 음성을 고르고, 성별 이름이 확인되는 음성은 그대로 쓰며 그렇지 않으면 `setPitch`·`setSpeechRate`로 남/여 및 톤을 구분합니다. 실제 성우 10명이 아니라 기기 음성의 변형입니다.

## 빌드

GitHub Actions(`Build Android APK`, `ubuntu-latest`, 비용 0원)가 `gradle assembleDebug`로 APK를 만들고 `PhotoTextConverter-debug` 아티팩트로 올립니다.

```bash
gradle assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

- compileSdk / targetSdk 35, minSdk 23, Java 17, AGP 8.7.3, Kotlin 2.0.21, Gradle 8.9
- 수동 실행: Actions 탭 → Build Android APK → Run workflow
