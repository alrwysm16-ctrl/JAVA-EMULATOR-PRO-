package com.example.j2me.engine

enum class CompatibilityProfile(
    val key: String,
    val labelAr: String,
    val labelEn: String,
    val platformProp: String,
    val profilesProp: String,
    val configProp: String,
    val supportsNokiaUi: Boolean
) {
    AUTO(
        key = "auto",
        labelAr = "تلقائي (موصى به)",
        labelEn = "Auto (Recommended)",
        platformProp = "NokiaN95/35.0.002",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = true
    ),
    STANDARD_JAVA_ME(
        key = "standard",
        labelAr = "Java ME قياسي",
        labelEn = "Standard Java ME",
        platformProp = "SunWTk-2.5.2",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = false
    ),
    NOKIA(
        key = "nokia",
        labelAr = "توافق نوكيا Nokia",
        labelEn = "Nokia Compatibility",
        platformProp = "NokiaN95/35.0.002",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = true
    ),
    NOKIA_S40(
        key = "nokia_s40",
        labelAr = "نوكيا Series 40",
        labelEn = "Nokia S40",
        platformProp = "Nokia6300/07.21",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = true
    ),
    NOKIA_S60(
        key = "nokia_s60",
        labelAr = "نوكيا Series 60",
        labelEn = "Nokia S60",
        platformProp = "NokiaN95_8GB/35.0.001",
        profilesProp = "MIDP-2.1",
        configProp = "CLDC-1.1",
        supportsNokiaUi = true
    ),
    SONY_ERICSSON(
        key = "sony_ericsson",
        labelAr = "توافق سوني إريكسون",
        labelEn = "Sony Ericsson",
        platformProp = "SonyEricssonK800i/R1KG",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = true
    ),
    SAMSUNG(
        key = "samsung",
        labelAr = "توافق سامسونج Samsung",
        labelEn = "Samsung Compatibility",
        platformProp = "Samsung-SGH-U900",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = false
    ),
    MOTOROLA(
        key = "motorola",
        labelAr = "توافق موتورولا Motorola",
        labelEn = "Motorola Compatibility",
        platformProp = "MOT-RAZRV3x",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = false
    ),
    GENERIC_MIDP_2_0(
        key = "generic_midp2",
        labelAr = "MIDP 2.0 عام",
        labelEn = "Generic MIDP 2.0",
        platformProp = "Generic/MIDP-2.0",
        profilesProp = "MIDP-2.0",
        configProp = "CLDC-1.1",
        supportsNokiaUi = true
    );

    companion object {
        fun fromKey(key: String?): CompatibilityProfile =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: AUTO
    }
}

enum class GraphicsQuality(
    val key: String,
    val labelAr: String,
    val labelEn: String
) {
    LOW("low", "منخفضة (أسرع)", "Low (Fastest)"),
    MEDIUM("medium", "متوسطة (متوازنة)", "Medium (Balanced)"),
    HIGH("high", "عالية (أفضل جودة)", "High (Best Quality)");

    companion object {
        fun fromKey(key: String?): GraphicsQuality =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: HIGH
    }
}

enum class GameSessionPhase(
    val labelAr: String,
    val labelEn: String,
    val progress: Float
) {
    IDLE("جاهز", "Idle", 0f),
    IMPORTING("استيراد الحزمة...", "Importing package...", 0.08f),
    VALIDATING("التحقق من ملفات JAR/JAD...", "Validating JAR/JAD package...", 0.18f),
    EXTRACTING("فهرسة الفئات والموارد...", "Extracting classes & resources...", 0.30f),
    INITIALIZING_RUNTIME("تهيئة بيئة Java ME...", "Initializing Java Runtime...", 0.45f),
    LOADING_RESOURCES("تحميل موارد اللعبة والصوت...", "Loading resources & audio...", 0.60f),
    CREATING_MIDLET("إنشاء مثيل MIDlet...", "Creating MIDlet instance...", 0.74f),
    INITIALIZING_DISPLAY("اختبار وتجهيز شاشة العرض...", "Probing & initializing display surface...", 0.88f),
    RUNNING("قيد التشغيل", "Running", 1.0f),
    PAUSED("متوقف مؤقتاً", "Paused", 1.0f),
    STOPPING("إيقاف وتنظيف الجلسة...", "Stopping & releasing session...", 0.0f),
    ERROR("خطأ في التشغيل", "Runtime Error", 0.0f)
}

enum class GameLibraryStatus(val labelAr: String, val labelEn: String) {
    READY("جاهزة للتشغيل", "Ready"),
    INSPECTING("جاري الفحص", "Inspecting"),
    PREPARING("جاري التجهيز", "Preparing"),
    RUNNING("قيد التشغيل", "Running"),
    INCOMPATIBLE("غير متوافقة", "Incompatible"),
    FAILED("فشل التشغيل", "Launch Failed")
}

enum class EmulatorLoadStage(
    val labelAr: String,
    val labelEn: String,
    val progress: Float,
    val phase: GameSessionPhase
) {
    INSPECTING_JAR("فحص ملف اللعبة...", "Inspecting game archive...", 0.18f, GameSessionPhase.VALIDATING),
    EXTRACTING_JAR("استخراج الفئات والموارد...", "Extracting archive entries...", 0.32f, GameSessionPhase.EXTRACTING),
    INIT_RUNTIME("تهيئة Java Runtime...", "Initializing Java Runtime...", 0.48f, GameSessionPhase.INITIALIZING_RUNTIME),
    LOADING_LIBRARIES("تحميل المكتبات والواجهات...", "Loading APIs & libraries...", 0.62f, GameSessionPhase.LOADING_RESOURCES),
    LOADING_RESOURCES("تحميل موارد اللعبة...", "Loading game resources...", 0.74f, GameSessionPhase.CREATING_MIDLET),
    PROBING_DISPLAY("اختبار وتجهيز شاشة العرض...", "Probing display & graphics surface...", 0.88f, GameSessionPhase.INITIALIZING_DISPLAY),
    STARTING_MIDLET("بدء تشغيل MIDlet...", "Starting MIDlet...", 0.95f, GameSessionPhase.CREATING_MIDLET)
}

data class EmulationConfig(
    val screenWidth: Int = 240,
    val screenHeight: Int = 320,
    val midpVersion: String = "MIDP-2.0",
    val cldcVersion: String = "CLDC-1.1",
    val virtualMemoryMb: Int = 64,
    val fpsLimit: Int = 60,
    val fastLaunch: Boolean = true,
    val textureCacheEnabled: Boolean = true,
    val graphicsQuality: GraphicsQuality = GraphicsQuality.HIGH,
    val compatibilityProfile: CompatibilityProfile = CompatibilityProfile.AUTO,
    val speedMultiplier: Float = 1.0f,
    val allowNetworking: Boolean = false,
    val enable3d: Boolean = true,
    val enableMascot3d: Boolean = true,
    val scalingMode: String = "fit"
) {
    fun resolvedPlatform(vendor: String?, classNames: Set<String> = emptySet()): String {
        if (compatibilityProfile != CompatibilityProfile.AUTO) {
            return compatibilityProfile.platformProp
        }
        val v = vendor?.lowercase().orEmpty()
        return when {
            "sony" in v || "ericsson" in v || classNames.any { it.startsWith("com/sonyericsson") } ->
                CompatibilityProfile.SONY_ERICSSON.platformProp
            "samsung" in v || classNames.any { it.startsWith("com/samsung") } -> CompatibilityProfile.SAMSUNG.platformProp
            "motorola" in v || classNames.any { it.startsWith("com/motorola") } -> CompatibilityProfile.MOTOROLA.platformProp
            "nokia" in v || classNames.any { it.startsWith("com/nokia") } ->
                CompatibilityProfile.NOKIA.platformProp
            else -> CompatibilityProfile.AUTO.platformProp
        }
    }
}

data class PerGameOverride(
    val gameId: String,
    val width: Int? = null,
    val height: Int? = null,
    val fpsLimit: Int? = null,
    val compatibilityProfileKey: String? = null,
    val graphicsQualityKey: String? = null,
    val virtualMemoryMb: Int? = null,
    val useKeypadMode: Boolean? = null,
    val speedMultiplier: Float? = null,
    val allowNetworking: Boolean? = null,
    val enable3d: Boolean? = null,
    val soundEnabled: Boolean? = null,
    val scalingMode: String? = null
) {
    companion object {
        fun parseMap(json: String): Map<String, PerGameOverride> {
            if (json.isBlank()) return emptyMap()
            return runCatching {
                val root = SimpleJson.parseObject(json) ?: return@runCatching emptyMap()
                val out = linkedMapOf<String, PerGameOverride>()
                for ((id, rawVal) in root) {
                    val o = rawVal as? Map<*, *> ?: continue
                    out[id] = PerGameOverride(
                        gameId = id,
                        width = (o["width"] as? Number)?.toInt()?.takeIf { it > 0 },
                        height = (o["height"] as? Number)?.toInt()?.takeIf { it > 0 },
                        fpsLimit = (o["fpsLimit"] as? Number)?.toInt()?.takeIf { it > 0 },
                        compatibilityProfileKey = o["compatibilityProfileKey"]?.toString()?.takeIf { it.isNotBlank() },
                        graphicsQualityKey = o["graphicsQualityKey"]?.toString()?.takeIf { it.isNotBlank() },
                        virtualMemoryMb = (o["virtualMemoryMb"] as? Number)?.toInt()?.takeIf { it > 0 },
                        useKeypadMode = o["useKeypadMode"] as? Boolean,
                        speedMultiplier = (o["speedMultiplier"] as? Number)?.toFloat()?.takeIf { it > 0f },
                        allowNetworking = o["allowNetworking"] as? Boolean,
                        enable3d = o["enable3d"] as? Boolean,
                        soundEnabled = o["soundEnabled"] as? Boolean,
                        scalingMode = o["scalingMode"]?.toString()?.takeIf { it.isNotBlank() }
                    )
                }
                out
            }.getOrDefault(emptyMap())
        }

        fun serializeMap(map: Map<String, PerGameOverride>): String {
            val root = linkedMapOf<String, Any?>()
            for ((id, item) in map) {
                val o = linkedMapOf<String, Any?>()
                item.width?.let { o["width"] = it }
                item.height?.let { o["height"] = it }
                item.fpsLimit?.let { o["fpsLimit"] = it }
                item.compatibilityProfileKey?.let { o["compatibilityProfileKey"] = it }
                item.graphicsQualityKey?.let { o["graphicsQualityKey"] = it }
                item.virtualMemoryMb?.let { o["virtualMemoryMb"] = it }
                item.useKeypadMode?.let { o["useKeypadMode"] = it }
                item.speedMultiplier?.let { o["speedMultiplier"] = it }
                item.allowNetworking?.let { o["allowNetworking"] = it }
                item.enable3d?.let { o["enable3d"] = it }
                item.soundEnabled?.let { o["soundEnabled"] = it }
                item.scalingMode?.let { o["scalingMode"] = it }
                root[id] = o
            }
            return SimpleJson.stringify(root)
        }
    }
}
