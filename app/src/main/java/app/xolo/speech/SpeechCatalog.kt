package app.xolo.speech

/** What a speech model file is for. */
enum class SpeechRole(val label: String) {
    WAKE_WORD("Wake word"),
    VAD("Voice detection"),
    STT("Speech-to-text"),
    VOICE_KITTEN("Voice: Kitten"),
    VOICE_PIPER("Voice: Piper LibriTTS"),
    LEXICON("Pronunciation dictionary"),
}

/**
 * A downloadable speech file. [archive] files are .tar.bz2 and are unpacked on the phone;
 * only the files in [keep] are saved (flattened into one folder), the rest is skipped.
 * Sizes and SHA-256 come from the GitHub release API of k2-fsa/sherpa-onnx (2026-12-10).
 */
data class SpeechModelSpec(
    val id: String,
    val role: SpeechRole,
    val displayName: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val license: String,
    val url: String,
    val archive: Boolean,
    val keep: List<String>,
)

object SpeechCatalog {
    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

    val KWS = SpeechModelSpec(
        id = "kws-zh-en-3m",
        role = SpeechRole.WAKE_WORD,
        displayName = "Wake word (zipformer zh-en 3M)",
        fileName = "sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2",
        sizeBytes = 32_885_699,
        sha256 = "68447f4fbc67e70eee3a93961f36e81e98f47aef73ce7e7ca00885c6cd3616a6",
        license = "Apache 2.0 (sherpa-onnx / icefall; not stated in the archive)",
        url = "$BASE/kws-models/sherpa-onnx-kws-zipformer-zh-en-3M-2025-12-20.tar.bz2",
        archive = true,
        keep = listOf(
            "encoder-epoch-13-avg-2-chunk-16-left-64.int8.onnx",
            "decoder-epoch-13-avg-2-chunk-16-left-64.onnx",
            "joiner-epoch-13-avg-2-chunk-16-left-64.int8.onnx",
            "tokens.txt",
        ),
    )
    val VAD = SpeechModelSpec(
        id = "silero-vad",
        role = SpeechRole.VAD,
        displayName = "Silero VAD",
        fileName = "silero_vad.onnx",
        sizeBytes = 643_854,
        sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
        license = "MIT",
        url = "$BASE/asr-models/silero_vad.onnx",
        archive = false,
        keep = listOf("silero_vad.onnx"),
    )
    val STT = SpeechModelSpec(
        id = "moonshine-base-en",
        role = SpeechRole.STT,
        displayName = "Moonshine base (English)",
        fileName = "sherpa-onnx-moonshine-base-en-quantized-2026-02-27.tar.bz2",
        sizeBytes = 111_266_225,
        sha256 = "43232c1d13013d37317163baec3135bd771a186a4356f28c889bab453bb0e891",
        license = "MIT",
        url = "$BASE/asr-models/sherpa-onnx-moonshine-base-en-quantized-2026-02-27.tar.bz2",
        archive = true,
        keep = listOf("encoder_model.ort", "decoder_model_merged.ort", "tokens.txt"),
    )
    val KITTEN = SpeechModelSpec(
        id = "kitten-nano-en-v0_8",
        role = SpeechRole.VOICE_KITTEN,
        displayName = "Kitten nano v0.8 (voice)",
        fileName = "kitten-nano-en-v0_8-int8.tar.bz2",
        sizeBytes = 31_220_690,
        sha256 = "6fa5be852612ce761094ba74ee6123b4fc4acfefa79bf64dc63acae4a83af2fd",
        license = "Apache 2.0",
        url = "$BASE/tts-models/kitten-nano-en-v0_8-int8.tar.bz2",
        archive = true,
        keep = listOf("model.int8.onnx", "voices.bin", "tokens.txt"),
    )
    val PIPER = SpeechModelSpec(
        id = "piper-libritts-r",
        role = SpeechRole.VOICE_PIPER,
        displayName = "Piper LibriTTS-R medium (voice)",
        fileName = "vits-piper-en_US-libritts_r-medium-int8.tar.bz2",
        sizeBytes = 23_398_348,
        sha256 = "7e4552e239988f4896872822b56e99e0e9e00958164e3f6bdf5ee14391fbe829",
        license = "CC BY 4.0 (LibriTTS-R dataset; credit required)",
        url = "$BASE/tts-models/vits-piper-en_US-libritts_r-medium-int8.tar.bz2",
        archive = true,
        keep = listOf("en_US-libritts_r-medium.onnx", "tokens.txt"),
    )
    val LEXICON = SpeechModelSpec(
        id = "lexicon-en-us",
        role = SpeechRole.LEXICON,
        displayName = "English pronunciation dictionary",
        fileName = "lexicon-en-us.txt",
        sizeBytes = 6_305_773,
        sha256 = "8b67ae549a465eee78f92ecb74644ad90c3c58ce65f19c68baf85878a10ef73a",
        license = "Based on CMUdict (BSD-style); UNVERIFIED",
        url = "$BASE/tts-models/lexicon-en-us.txt",
        archive = false,
        keep = listOf("lexicon-en-us.txt"),
    )

    val all = listOf(KWS, VAD, STT, KITTEN, PIPER, LEXICON)

    /** Matches a picked file by name (browsers sometimes add " (1)" before the extension). */
    fun byFileName(name: String): SpeechModelSpec? {
        val clean = name.replace(Regex(""" ?\(\d+\)"""), "")
        return all.firstOrNull { it.fileName == name || it.fileName == clean }
    }

    /** Extra pronunciations the dictionary doesn't have (same IPA style as lexicon-en-us.txt). */
    const val EXTRA_LEXICON = "xolo || zˈ o ʊ l o ʊ\n"

    /**
     * Wake phrases the owner can choose in the debug panel. Written as sounds (CMU phones the
     * zh-en KWS model knows, checked against its tokens.txt; spellings from its en.phone).
     * Several lines = several accepted pronunciations.
     */
    /** How speech-to-text tends to write "Xolo" (seen in logs: "Zolo"). */
    private val XOLO_NAMES = listOf("xolo", "zolo", "zollo", "solo", "jolo", "zola", "xola", "zoro", "zoe low", "joe low")

    val WAKE_PHRASES = listOf(
        WakePhrase(
            "xolo", "Xolo",
            "Z OW1 L OW2 @XOLO\nZ OW1 L OW0 @XOLO\nZ OW1 L AH0 @XOLO\nS OW1 L OW2 @XOLO\nSH OW1 L OW2 @XOLO\n",
            XOLO_NAMES,
        ),
        WakePhrase(
            "hey_xolo", "Hey Xolo",
            "HH EY1 Z OW1 L OW2 @HEY_XOLO\nHH EY1 Z OW1 L OW0 @HEY_XOLO\nHH EY1 S OW1 L OW2 @HEY_XOLO\n",
            XOLO_NAMES,
        ),
        WakePhrase("hey_buddy", "Hey buddy", "HH EY1 B AH1 D IY0 @HEY_BUDDY\n", listOf("buddy")),
        WakePhrase(
            "hello_robot", "Hello robot",
            "HH AH0 L OW1 R OW1 B AA2 T @HELLO_ROBOT\nHH EH0 L OW1 R OW1 B AA2 T @HELLO_ROBOT\n",
            listOf("robot"),
        ),
        WakePhrase("hey_sparky", "Hey Sparky", "HH EY1 S P AA1 R K IY0 @HEY_SPARKY\n", listOf("sparky")),
        WakePhrase("hi_nova", "Hi Nova", "HH AY1 N OW1 V AH0 @HI_NOVA\n", listOf("nova")),
    )

    fun wakePhrase(id: String?) = WAKE_PHRASES.firstOrNull { it.id == id } ?: WAKE_PHRASES[0]
}

/**
 * A wake phrase: what the owner sees ([label]), how it sounds ([keywords], KWS file lines),
 * and the name words to look for in speech-to-text text ([names], for the second wake check).
 */
data class WakePhrase(val id: String, val label: String, val keywords: String, val names: List<String>) {
    /**
     * "Hi Nova, what time is it?" / "nova." → true; the name must be at the start (after an optional hi/hey).
     * Speech-to-text also writes "Hi" as "High", "Hai" or "Hay" (seen twice in one log as "High nova").
     */
    private val startRe = Regex(
        """^\s*(?:(?:hey|hi|hello|ok|okay|high|hai|hay)\b[\s,.!?]*)?(?:""" +
            names.joinToString("|") { it.replace(" ", """\s*""") } + """)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun startsText(text: String) = startRe.containsMatchIn(text)
}
