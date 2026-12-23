package com.example.phototext

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.Locale

/** 한·영·중·일 4개 언어. ordinal 순서가 화면 선택 순서와 같다. */
private enum class Lang(val code: String, val label: String, val locale: Locale) {
    KOREAN("ko", "한국어", Locale.KOREAN),
    ENGLISH("en", "영어", Locale.ENGLISH),
    CHINESE("zh", "중국어", Locale.SIMPLIFIED_CHINESE),
    JAPANESE("ja", "일본어", Locale.JAPANESE);

    companion object {
        fun of(code: String?): Lang? = values().firstOrNull { it.code == code }
    }
}

/** 기기 내장 TTS 목소리의 톤·속도 프리셋 */
private data class TonePreset(val name: String, val label: String, val pitchMul: Float, val rate: Float)

private val TONES = listOf(
    TonePreset("차분하게", "차분하게 (낮고 천천히)", 0.94f, 0.90f),
    TonePreset("기본", "기본 (보통)", 1.00f, 1.00f),
    TonePreset("밝게", "밝게 (조금 높게)", 1.10f, 1.06f),
    TonePreset("또박또박", "또박또박 (천천히)", 1.00f, 0.82f),
    TonePreset("빠르게", "빠르게 (빨리)", 1.02f, 1.24f)
)

private const val MALE_PITCH = 0.72f
private const val FEMALE_PITCH = 1.12f

class MainActivity : ComponentActivity() {

    private lateinit var resultText: EditText
    private lateinit var translatedText: EditText
    private lateinit var status: TextView
    private lateinit var packStatus: TextView
    private lateinit var packDetail: TextView
    private lateinit var packProgress: ProgressBar
    private lateinit var voiceInfo: TextView
    private lateinit var sourceSpinner: Spinner
    private lateinit var targetSpinner: Spinner
    private lateinit var toneSpinner: Spinner
    private lateinit var translateButton: Button
    private lateinit var maleButton: Button
    private lateinit var femaleButton: Button

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var isMale = false
    private var cameraUri: Uri? = null
    private var recognizing = false

    /** 언어 코드("ko" 등) -> 번역팩 다운로드 여부 */
    private val downloaded = mutableMapOf<String, Boolean>()
    private var downloadingPacks = false
    private var checkingPacks = false

    private var translator: Translator? = null
    private var translatorKey: String? = null

    private val gallery = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { recognize(it) }
    }
    private val camera = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        if (ok) cameraUri?.let { recognize(it) }
        else status.text = "사진 촬영이 취소되었습니다."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        initTts()
        refreshPackStatus()
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildScreen() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFFF4F7FA.toInt())
            isFillViewport = true
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(26), dp(16), dp(30))
        }
        scroll.addView(root, android.widget.FrameLayout.LayoutParams(-1, -2))

        val title = TextView(this).apply {
            text = "📸 찰칵글자"
            textSize = 27f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF203448.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(title)
        val subtitle = TextView(this).apply {
            text = "사진 속 글자를 읽고, 번역하고, 소리로 들려드립니다."
            textSize = 14f
            setTextColor(0xFF5A6B7B.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(16))
        }
        root.addView(subtitle)

        buildPackCard(root)
        buildPhotoCard(root)
        buildTextCard(root)
        buildVoiceCard(root)

        setContentView(scroll)
    }

    private fun card(root: LinearLayout): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(12))
            background = rounded(Color.WHITE, 16)
        }
        root.addView(c, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        return c
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun sectionTitle(text: String): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 16.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFF203448.toInt())
            setPadding(0, 0, 0, dp(6))
        }

    private fun smallLabel(text: String): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 12.5f
            setTextColor(0xFF5A6B7B.toInt())
            setPadding(dp(2), dp(4), 0, dp(2))
        }

    private fun actionButton(label: String, primary: Boolean = false, action: () -> Unit): Button =
        Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            stateListAnimator = null
            backgroundTintList = null
            if (primary) {
                background = rounded(0xFF315D82.toInt(), 10)
                setTextColor(Color.WHITE)
            } else {
                background = rounded(0xFFE3EAF1.toInt(), 10)
                setTextColor(0xFF244C70.toInt())
            }
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { action() }
            val p = LinearLayout.LayoutParams(-1, dp(46))
            p.bottomMargin = dp(6)
            layoutParams = p
        }

    private fun buildPackCard(root: LinearLayout) {
        val c = card(root)
        c.addView(sectionTitle("① 번역팩 준비  (처음 한 번만)"))

        val notice = TextView(this).apply {
            text = "번역은 인터넷 없이 폰 안에서 이뤄지며, 번역팩은 구글 정책상 앱에 미리 담을 수 없습니다.\n" +
                "Wi-Fi에 연결한 상태에서 한·영·중·일 4개 번역팩을 한 번에 받아 두세요. (합계 약 100MB)"
            textSize = 13f
            setTextColor(0xFF4A5B6B.toInt())
            setLineSpacing(0f, 1.18f)
            setPadding(0, 0, 0, dp(10))
        }
        c.addView(notice)

        c.addView(actionButton("📥 번역팩 한 번에 받기", primary = true) { downloadAllPacks() })

        packProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        c.addView(packProgress, LinearLayout.LayoutParams(-1, dp(8)).apply { bottomMargin = dp(6) })

        packStatus = TextView(this).apply {
            text = "한국어 ⬜   영어 ⬜   중국어 ⬜   일본어 ⬜"
            textSize = 14f
            setTextColor(0xFF203448.toInt())
            setPadding(0, dp(2), 0, dp(4))
        }
        c.addView(packStatus)

        packDetail = TextView(this).apply {
            text = "번역팩 상태를 확인하고 있습니다…"
            textSize = 12.5f
            setTextColor(0xFF5A6B7B.toInt())
            setLineSpacing(0f, 1.15f)
        }
        c.addView(packDetail)
    }

    private fun buildPhotoCard(root: LinearLayout) {
        val c = card(root)
        c.addView(sectionTitle("② 사진 속 글자 읽기"))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cam = actionButton("📷 사진 촬영") { takePhoto() }
        val gal = actionButton("🖼 갤러리에서 선택") { gallery.launch("image/*") }
        row.addView(cam, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) })
        row.addView(gal, LinearLayout.LayoutParams(0, dp(46), 1f))
        c.addView(row)

        status = TextView(this).apply {
            text = "한국어 · 영어 · 중국어 · 일본어 글자를 자동으로 인식합니다."
            textSize = 13f
            setTextColor(0xFF4A5B6B.toInt())
            setPadding(dp(2), dp(8), dp(2), dp(2))
            setLineSpacing(0f, 1.15f)
        }
        c.addView(status)
    }

    private fun langSpinner(): Spinner =
        Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                Lang.values().map { it.label }
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }

    private fun buildTextCard(root: LinearLayout) {
        val c = card(root)
        c.addView(sectionTitle("③ 인식된 글자 · 번역"))

        resultText = EditText(this).apply {
            hint = "인식된 원문이 여기에 나옵니다. 직접 고쳐도 됩니다."
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            backgroundTintList = null
            setBackground(rounded(0xFFF1F5F9.toInt(), 10))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isVerticalScrollBarEnabled = true
        }
        c.addView(resultText, LinearLayout.LayoutParams(-1, dp(130)).apply { bottomMargin = dp(8) })

        val langRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val colSrc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        colSrc.addView(smallLabel("원문 언어"))
        sourceSpinner = langSpinner()
        colSrc.addView(sourceSpinner, LinearLayout.LayoutParams(-1, -2))
        val colDst = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        colDst.addView(smallLabel("번역 언어"))
        targetSpinner = langSpinner()
        targetSpinner.setSelection(Lang.ENGLISH.ordinal)
        colDst.addView(targetSpinner, LinearLayout.LayoutParams(-1, -2))
        langRow.addView(colSrc, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(8) })
        langRow.addView(colDst, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(langRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })

        translateButton = actionButton("🌐 번역하기", primary = true) { translateNow() }
        c.addView(translateButton)

        val speakRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val readSrc = actionButton("🔊 원문 읽기") { speakOriginal() }
        val readDst = actionButton("🔊 번역문 읽기") { speakTranslated() }
        speakRow.addView(readSrc, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) })
        speakRow.addView(readDst, LinearLayout.LayoutParams(0, dp(46), 1f))
        c.addView(speakRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        c.addView(smallLabel("번역 결과"))
        translatedText = EditText(this).apply {
            hint = "번역 결과가 여기에 표시됩니다."
            textSize = 16f
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            backgroundTintList = null
            setBackground(rounded(0xFFF1F5F9.toInt(), 10))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            isVerticalScrollBarEnabled = true
        }
        c.addView(translatedText, LinearLayout.LayoutParams(-1, dp(120)).apply { bottomMargin = dp(8) })

        val copyRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val copySrc = actionButton("📋 원문 복사") { copyText(resultText.text.toString(), "원문") }
        val copyDst = actionButton("📋 번역문 복사") { copyText(translatedText.text.toString(), "번역문") }
        copyRow.addView(copySrc, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) })
        copyRow.addView(copyDst, LinearLayout.LayoutParams(0, dp(44), 1f))
        c.addView(copyRow)

        c.addView(actionButton("🗑 내용 지우기") {
            resultText.setText("")
            translatedText.setText("")
            status.text = "내용을 지웠습니다."
        })
    }

    private fun buildVoiceCard(root: LinearLayout) {
        val c = card(root)
        c.addView(sectionTitle("④ 목소리 설정"))

        val genderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        maleButton = actionButton("👨 남성") { setGender(true) }
        femaleButton = actionButton("👩 여성") { setGender(false) }
        genderRow.addView(maleButton, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(6) })
        genderRow.addView(femaleButton, LinearLayout.LayoutParams(0, dp(46), 1f))
        c.addView(genderRow)
        styleGenderButtons()

        val toneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        toneRow.addView(smallLabel("톤 · 속도"))
        toneSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_item,
                TONES.map { it.label }
            ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        }
        toneRow.addView(toneSpinner, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(toneRow, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })

        c.addView(actionButton("⏹ 읽기 정지") { stopSpeaking() })

        voiceInfo = TextView(this).apply {
            textSize = 12.5f
            setTextColor(0xFF5A6B7B.toInt())
            setLineSpacing(0f, 1.15f)
            setPadding(dp(2), dp(4), dp(2), 0)
        }
        c.addView(voiceInfo)
        toneSpinner.setOnItemSelectedListener(
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    refreshVoiceInfo()
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }
        )
    }

    // ---------------------------------------------------------------- TTS

    private fun initTts() {
        if (tts != null) return
        tts = TextToSpeech(this) { statusCode ->
            runOnUiThread { onTtsInit(statusCode) }
        }
    }

    private fun onTtsInit(statusCode: Int) {
        ttsReady = statusCode == TextToSpeech.SUCCESS
        if (ttsReady) {
            refreshVoiceInfo("음성 엔진 준비 완료")
        } else {
            voiceInfo.text = "이 기기에서 음성 읽기(TTS)를 시작하지 못했습니다. 설정 > 텍스트 음성 변환을 확인해 주세요."
        }
    }

    private fun setGender(male: Boolean) {
        isMale = male
        styleGenderButtons()
        refreshVoiceInfo()
    }

    private fun styleGenderButtons() {
        styleToggle(maleButton, isMale)
        styleToggle(femaleButton, !isMale)
    }

    private fun styleToggle(b: Button, selected: Boolean) {
        b.backgroundTintList = null
        if (selected) {
            b.background = rounded(0xFF315D82.toInt(), 10)
            b.setTextColor(Color.WHITE)
        } else {
            b.background = rounded(0xFFE3EAF1.toInt(), 10)
            b.setTextColor(0xFF244C70.toInt())
        }
    }

    private fun currentTone(): TonePreset {
        val idx = if (::toneSpinner.isInitialized) toneSpinner.selectedItemPosition else 1
        return TONES[idx.coerceIn(TONES.indices)]
    }

    private fun refreshVoiceInfo(extra: String = "") {
        if (!::voiceInfo.isInitialized) return
        val g = if (isMale) "남성" else "여성"
        val base = "기기 내장 TTS를 쓰며, 남성/여성과 5가지 톤은 설치된 음성 선택과 피치·속도로 구분합니다. (성우 10명이 아니라 기기 음성의 변형입니다.)\n" +
            "현재 설정: $g · ${currentTone().name}"
        voiceInfo.text = if (extra.isBlank()) base else "$base\n$extra"
    }

    /** 음성 이름에 성별 힌트가 있으면 1(여성) / -1(남성) / 0(알 수 없음) */
    private fun genderHint(v: Voice): Int {
        val n = v.name.lowercase(Locale.ROOT)
        val femaleWords = listOf("female", "woman", "girl", "여성", "여자")
        if (femaleWords.any { n.contains(it) }) return 1
        val maleWords = listOf("male", "man", "boy", "남성", "남자")
        if (maleWords.any { n.contains(it) }) return -1
        return 0
    }

    /**
     * 선택한 언어와 성별에 맞는 설치 음성을 고른다.
     * 성별 힌트가 있는 음성이 없으면 알 수 없는(중립) 음성을 골라 피치로 성별을 흉내 낸다.
     */
    private fun pickVoice(lang: Lang, male: Boolean): Voice? {
        val engine = tts ?: return null
        val voices = try {
            engine.voices
        } catch (e: Exception) {
            null
        } ?: return null
        val langCode = lang.locale.language
        val candidates = voices.filter { it.locale.language.equals(langCode, ignoreCase = true) }
        if (candidates.isEmpty()) return null
        val wanted = if (male) -1 else 1
        val exact = candidates
            .filter { genderHint(it) == wanted }
            .sortedByDescending { !it.isNetworkConnectionRequired }
        if (exact.isNotEmpty()) return exact.first()
        val neutral = candidates
            .filter { genderHint(it) == 0 }
            .sortedByDescending { !it.isNetworkConnectionRequired }
        if (neutral.isNotEmpty()) return neutral.first()
        return candidates.sortedByDescending { !it.isNetworkConnectionRequired }.first()
    }

    private fun speakOriginal() {
        val lang = Lang.values()[sourceSpinner.selectedItemPosition.coerceIn(Lang.values().indices)]
        speakText(resultText.text.toString().trim(), lang, "원문")
    }

    private fun speakTranslated() {
        val lang = Lang.values()[targetSpinner.selectedItemPosition.coerceIn(Lang.values().indices)]
        speakText(translatedText.text.toString().trim(), lang, "번역문")
    }

    private fun speakText(text: String, lang: Lang, what: String) {
        if (text.isEmpty()) {
            refreshVoiceInfo("읽을 $what 글자가 없습니다.")
            return
        }
        val engine = tts
        if (!ttsReady || engine == null) {
            refreshVoiceInfo("음성 엔진을 준비하고 있습니다. 잠시 후 다시 눌러 주세요.")
            return
        }
        engine.stop()
        val langResult = engine.setLanguage(lang.locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            refreshVoiceInfo("이 기기에 ${lang.label} 음성 데이터가 없습니다. 설정 > 텍스트 음성 변환에서 음성 데이터를 설치해 주세요.")
            return
        }

        val preset = currentTone()
        val voice = pickVoice(lang, isMale)
        val wanted = if (isMale) -1 else 1
        val exactMatch = voice != null && genderHint(voice) == wanted
        if (voice != null) engine.voice = voice

        // 성별이 이름으로 확인되는 음성이면 피치를 더 흔들지 않고, 아니면 피치로 남/여를 구분한다.
        val genderPitch = if (exactMatch) 1.0f else if (isMale) MALE_PITCH else FEMALE_PITCH
        val pitch = (genderPitch * preset.pitchMul).coerceIn(0.3f, 2.0f)
        val rate = preset.rate.coerceIn(0.5f, 1.9f)
        engine.setPitch(pitch)
        engine.setSpeechRate(rate)

        val utteranceId = "chalkak_${System.currentTimeMillis()}"
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        val extra = if (result == TextToSpeech.SUCCESS) {
            "읽는 중: $what · ${lang.label} · ${if (isMale) "남성" else "여성"} · ${preset.name}" +
                (if (voice != null) "\n음성: ${voice.name}" else "")
        } else {
            "소리 재생을 시작하지 못했습니다. 잠시 후 다시 시도해 주세요."
        }
        refreshVoiceInfo(extra)
    }

    private fun stopSpeaking() {
        tts?.stop()
        refreshVoiceInfo("읽기를 멈췄습니다.")
    }

    // ---------------------------------------------------------------- 번역팩 (ML Kit, 무료 · 기기 내 번역)

    private fun modelFor(lang: Lang): TranslateRemoteModel =
        TranslateRemoteModel.Builder(lang.code).build()

    private fun refreshPackStatus() {
        if (checkingPacks) return
        checkingPacks = true
        val manager = RemoteModelManager.getInstance()
        val langs = Lang.values().toList()
        var remaining = langs.size
        langs.forEach { lang ->
            manager.isModelDownloaded(modelFor(lang))
                .addOnSuccessListener { ok -> downloaded[lang.code] = ok }
                .addOnFailureListener { downloaded[lang.code] = false }
                .addOnCompleteListener {
                    remaining--
                    if (remaining == 0) {
                        checkingPacks = false
                        updatePackStatus()
                    }
                }
        }
    }

    private fun updatePackStatus() {
        val langs = Lang.values().toList()
        val count = langs.count { downloaded[it.code] == true }
        packStatus.text = langs.joinToString("   ") {
            "${it.label} ${if (downloaded[it.code] == true) "✅" else "⬜"}"
        }
        if (!downloadingPacks) {
            packDetail.text = if (count == langs.size) {
                "4개 번역팩이 모두 준비되었습니다. 이제 인터넷 없이 번역할 수 있습니다."
            } else {
                "$count / ${langs.size} 준비됨 · 위 버튼으로 4개를 한 번에 받으세요."
            }
        }
    }

    private fun downloadAllPacks() {
        if (downloadingPacks) return
        downloadingPacks = true
        packProgress.visibility = View.VISIBLE
        val manager = RemoteModelManager.getInstance()
        val langs = Lang.values().toList()

        fun next(index: Int) {
            if (index >= langs.size) {
                downloadingPacks = false
                packProgress.visibility = View.GONE
                refreshPackStatus()
                packDetail.text = "번역팩 4개 준비 확인을 마쳤습니다. 이제 사진을 찍어 보세요."
                return
            }
            val lang = langs[index]
            packDetail.text = "${lang.label} 번역팩을 내려받는 중… (${index + 1}/${langs.size}) · Wi-Fi 권장"
            val model = modelFor(lang)
            manager.isModelDownloaded(model)
                .addOnSuccessListener { already ->
                    if (already) {
                        downloaded[lang.code] = true
                        updatePackStatus()
                        next(index + 1)
                    } else {
                        val conditions = DownloadConditions.Builder()
                            .requireWifi()
                            .build()
                        manager.download(model, conditions)
                            .addOnSuccessListener {
                                downloaded[lang.code] = true
                                updatePackStatus()
                                next(index + 1)
                            }
                            .addOnFailureListener { e ->
                                downloadingPacks = false
                                packProgress.visibility = View.GONE
                                updatePackStatus()
                                packDetail.text = "${lang.label} 번역팩을 받지 못했습니다: " +
                                    "${e.localizedMessage ?: "Wi-Fi 연결을 확인한 뒤 다시 시도해 주세요."}"
                            }
                    }
                }
                .addOnFailureListener { e ->
                    downloadingPacks = false
                    packProgress.visibility = View.GONE
                    packDetail.text = "번역팩 상태를 확인하지 못했습니다: ${e.localizedMessage ?: "다시 시도해 주세요."}"
                }
        }
        next(0)
    }

    // ---------------------------------------------------------------- 사진 인식

    private fun takePhoto() {
        try {
            val dir = File(cacheDir, "captures").apply { mkdirs() }
            val file = File(dir, "chalkak_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            cameraUri = uri
            camera.launch(uri)
        } catch (e: Exception) {
            status.text = "카메라를 실행하지 못했습니다: ${e.localizedMessage ?: "다른 방법으로 사진을 골라 주세요."}"
        }
    }

    private fun recognize(uri: Uri) {
        if (recognizing) return
        recognizing = true
        status.text = "사진의 글자를 인식하고 있습니다…"
        try {
            val image = InputImage.fromFilePath(this, uri)
            val recognizers = listOf(
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS),
                TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build()),
                TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build()),
                TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
            )
            val results = mutableListOf<String>()
            var remaining = recognizers.size
            recognizers.forEach { recognizer ->
                recognizer.process(image)
                    .addOnSuccessListener { text: Text ->
                        val found = text.text.trim()
                        if (found.isNotEmpty() && !results.contains(found)) results.add(found)
                    }
                    .addOnFailureListener { }
                    .addOnCompleteListener {
                        remaining--
                        if (remaining == 0) {
                            recognizers.forEach { runCatching { it.close() } }
                            runOnUiThread {
                                recognizing = false
                                val combined = results.joinToString("\n\n").trim()
                                if (combined.isEmpty()) {
                                    status.text = "글자를 찾지 못했습니다. 사진을 더 선명하게 찍어 주세요."
                                } else {
                                    resultText.setText(combined)
                                    translatedText.setText("")
                                    autoSetLanguages(combined)
                                    status.text = "인식 완료 · 결과를 확인하고 고친 뒤 번역해 보세요."
                                }
                            }
                        }
                    }
            }
        } catch (e: Exception) {
            recognizing = false
            status.text = "사진을 열 수 없습니다. 다른 사진을 선택해 주세요."
        }
    }

    /** 글자 종류로 원문 언어를 추측해 선택칸을 맞춰 준다. */
    private fun guessLang(text: String): Lang {
        val hangul = text.count { it in '\uAC00'..'\uD7A3' || it in '\u1100'..'\u11FF' || it in '\u3130'..'\u318F' }
        val kana = text.count { it in '\u3040'..'\u30FF' }
        val han = text.count { it in '\u4E00'..'\u9FFF' }
        val latin = text.count { it in 'A'..'Z' || it in 'a'..'z' }
        return when {
            hangul > 0 && hangul >= kana -> Lang.KOREAN
            kana > 0 -> Lang.JAPANESE
            han > latin -> Lang.CHINESE
            latin > 0 -> Lang.ENGLISH
            else -> Lang.KOREAN
        }
    }

    private fun defaultTargetFor(src: Lang): Lang = when (src) {
        Lang.KOREAN -> Lang.ENGLISH
        Lang.ENGLISH -> Lang.KOREAN
        Lang.CHINESE -> Lang.KOREAN
        Lang.JAPANESE -> Lang.KOREAN
    }

    private fun autoSetLanguages(text: String) {
        val guessed = guessLang(text)
        sourceSpinner.setSelection(guessed.ordinal)
        if (targetSpinner.selectedItemPosition == guessed.ordinal) {
            targetSpinner.setSelection(defaultTargetFor(guessed).ordinal)
        }
    }

    // ---------------------------------------------------------------- 번역

    private fun getTranslator(src: Lang, dst: Lang): Translator {
        val key = "${src.code}>${dst.code}"
        val existing = translator
        if (existing != null && translatorKey == key) return existing
        runCatching { existing?.close() }
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(src.code)
            .setTargetLanguage(dst.code)
            .build()
        val client = Translation.getClient(options)
        translator = client
        translatorKey = key
        return client
    }

    private fun translateNow() {
        val text = resultText.text.toString().trim()
        if (text.isEmpty()) {
            status.text = "먼저 사진을 찍거나 원문을 입력해 주세요."
            return
        }
        val langs = Lang.values()
        val src = langs[sourceSpinner.selectedItemPosition.coerceIn(langs.indices)]
        val dst = langs[targetSpinner.selectedItemPosition.coerceIn(langs.indices)]
        if (src == dst) {
            translatedText.setText(text)
            status.text = "원문과 번역 언어가 같아 그대로 옮겼습니다."
            return
        }
        translateButton.isEnabled = false
        status.text = "${src.label} → ${dst.label} 번역 준비 중…"
        val manager = RemoteModelManager.getInstance()
        manager.isModelDownloaded(modelFor(src))
            .addOnSuccessListener { okSrc ->
                manager.isModelDownloaded(modelFor(dst))
                    .addOnSuccessListener { okDst ->
                        if (!okSrc || !okDst) {
                            translateButton.isEnabled = true
                            status.text = "번역팩이 아직 없습니다. 위의 '📥 번역팩 한 번에 받기'를 먼저 눌러 주세요."
                            refreshPackStatus()
                            return@addOnSuccessListener
                        }
                        status.text = "번역하고 있습니다…"
                        try {
                            getTranslator(src, dst).translate(text)
                                .addOnSuccessListener { result ->
                                    translatedText.setText(result)
                                    status.text = "번역 완료 · ${src.label} → ${dst.label}"
                                    translateButton.isEnabled = true
                                }
                                .addOnFailureListener { e ->
                                    status.text = "번역하지 못했습니다: ${e.localizedMessage ?: "다시 시도해 주세요."}"
                                    translateButton.isEnabled = true
                                }
                        } catch (e: Exception) {
                            status.text = "번역을 시작하지 못했습니다: ${e.localizedMessage ?: "다시 시도해 주세요."}"
                            translateButton.isEnabled = true
                        }
                    }
                    .addOnFailureListener { e ->
                        status.text = "번역팩 상태를 확인하지 못했습니다: ${e.localizedMessage ?: "다시 시도해 주세요."}"
                        translateButton.isEnabled = true
                    }
            }
            .addOnFailureListener { e ->
                status.text = "번역팩 상태를 확인하지 못했습니다: ${e.localizedMessage ?: "다시 시도해 주세요."}"
                translateButton.isEnabled = true
            }
    }

    private fun copyText(text: String, what: String) {
        if (text.isBlank()) {
            status.text = "복사할 $what 없습니다."
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(what, text))
        Toast.makeText(this, "$what 복사 완료", Toast.LENGTH_SHORT).show()
        status.text = "$what 를 클립보드에 복사했습니다."
    }

    override fun onDestroy() {
        runCatching { translator?.close() }
        translator = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        super.onDestroy()
    }
}
