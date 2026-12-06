package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class GameCategory(val ar: String, val en: String) {
    ACTION("أكشن", "Action"),
    ADVENTURE("مغامرات", "Adventure"),
    RACING("سباق", "Racing"),
    SPORTS("رياضة", "Sports"),
    FOOTBALL("كرة قدم", "Football"),
    HORROR("رعب", "Horror"),
    PUZZLE("ألغاز", "Puzzle"),
    STRATEGY("استراتيجية", "Strategy"),
    RPG("RPG", "RPG"),
    ARCADE("أركيد", "Arcade"),
    SHOOTER("إطلاق نار", "Shooter");

    fun label(isArabic: Boolean): String = if (isArabic) ar else en
}

@Entity(tableName = "games")
data class GameEntity(
    @PrimaryKey val id: String,
    val title: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val developer: String,
    val version: String,
    val fileSizeBytes: Long,
    val screenWidth: Int,
    val screenHeight: Int,
    val category: String,
    val isBuiltIn: Boolean,
    val assetPath: String?,
    val localJarPath: String?,
    val localJadPath: String?,
    val coverImagePath: String?,
    val accentColorHex: Long,
    val midpProfile: String,
    val cldcConfig: String,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis()
) {
    val resolutionText: String get() = "${screenWidth}×${screenHeight}"
}

@Entity(tableName = "external_sites")
data class ExternalSiteEntity(
    @PrimaryKey val id: String,
    val name: String,
    val url: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val gameTypes: String,
    val section: String, // "DOWNLOAD" or "ONLINE"
    val isBuiltIn: Boolean = true,
    val accentColorHex: Long = 0xFF9D4EDD
)

@Entity(tableName = "online_catalog_items")
data class OnlineCatalogItem(
    @PrimaryKey val id: String,
    val title: String,
    val category: String,
    val sourceSiteName: String,
    val launchUrl: String,
    val accentColorHex: Long,
    val isFavorite: Boolean = false
)

enum class ControllerMode(val ar: String, val en: String) {
    NOKIA_CLASSIC("نوكيا الكلاسيكي", "Nokia Classic"),
    NOKIA_GAMING("نوكيا للألعاب", "Nokia Gaming"),
    SONY_ERICSSON("سوني إريكسون", "Sony Ericsson"),
    GAMEPAD("يد التحكم", "Gamepad"),
    TOUCH_CONTROLLER("تحكم باللمس", "Touch Controller"),
    CUSTOM("تحكم مخصص", "Custom Controller");

    fun label(isArabic: Boolean): String = if (isArabic) ar else en
}

enum class VirtualButtonId(val defaultLabel: String, val j2meKeyCode: Int) {
    DPAD_UP("▲", -1),
    DPAD_DOWN("▼", -2),
    DPAD_LEFT("◀", -3),
    DPAD_RIGHT("▶", -4),
    OK("OK", -5),
    SELECT("SELECT", -6),
    START("START", -7),
    A("A", 53),      // KEY_NUM5 / FIRE
    B("B", 55),      // KEY_NUM7 / GAME_A
    X("X", 57),      // KEY_NUM9 / GAME_B
    Y("Y", 49),      // KEY_NUM1 / GAME_C
    L("L", 42),      // STAR
    R("R", 35),      // POUND
    NUM_1("1", 49),
    NUM_2("2", 50),
    NUM_3("3", 51),
    NUM_4("4", 52),
    NUM_5("5", 53),
    NUM_6("6", 54),
    NUM_7("7", 55),
    NUM_8("8", 56),
    NUM_9("9", 57),
    NUM_0("0", 48),
    STAR("*", 42),
    POUND("#", 35),
    MENU("MENU", -6),
    BACK("BACK", -7),
    CALL("CALL", -10),
    PAUSE("PAUSE", -99)
}

data class VirtualButtonLayout(
    val buttonId: VirtualButtonId,
    val xFraction: Float,
    val yFraction: Float,
    val scale: Float = 1.0f,
    val alpha: Float = 0.85f,
    val colorHex: Long = 0xFF9D4EDD,
    val visible: Boolean = true
)

data class ControllerProfile(
    val profileKey: String, // "global" or gameId
    val mode: ControllerMode,
    val isLandscape: Boolean,
    val globalAlpha: Float = 0.85f,
    val globalScale: Float = 1.0f,
    val accentColorHex: Long = 0xFF9D4EDD,
    val buttons: List<VirtualButtonLayout>
)

data class GamepadMapping(
    val deviceName: String,
    val buttonMappings: Map<Int, Int>, // Android KeyCode -> J2ME KeyCode
    val vibrationEnabled: Boolean = true,
    val analogDeadzone: Float = 0.25f
)

@Entity(tableName = "game_profiles")
data class GameProfileEntity(
    @PrimaryKey val gameId: String,
    val compatibilityProfileKey: String = "auto",
    val width: Int = 240,
    val height: Int = 320,
    val scalingMode: String = "keep_aspect",
    val fpsLimit: Int = 60,
    val speedMultiplier: Float = 1.0f,
    val graphicsQualityKey: String = "high",
    val enable3d: Boolean = true,
    val enableMascot3d: Boolean = true,
    val soundEnabled: Boolean = true,
    val virtualMemoryMb: Int = 64,
    val allowNetworking: Boolean = false,
    val useKeypadMode: Boolean? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toPerGameOverride(): com.example.j2me.engine.PerGameOverride =
        com.example.j2me.engine.PerGameOverride(
            gameId = gameId,
            width = width,
            height = height,
            fpsLimit = fpsLimit,
            compatibilityProfileKey = compatibilityProfileKey,
            graphicsQualityKey = graphicsQualityKey,
            virtualMemoryMb = virtualMemoryMb,
            useKeypadMode = useKeypadMode,
            speedMultiplier = speedMultiplier,
            allowNetworking = allowNetworking,
            enable3d = enable3d,
            soundEnabled = soundEnabled,
            scalingMode = scalingMode
        )

    companion object {
        fun fromOverride(
            o: com.example.j2me.engine.PerGameOverride,
            defaultWidth: Int = 240,
            defaultHeight: Int = 320
        ): GameProfileEntity = GameProfileEntity(
            gameId = o.gameId,
            compatibilityProfileKey = o.compatibilityProfileKey ?: "auto",
            width = o.width ?: defaultWidth,
            height = o.height ?: defaultHeight,
            scalingMode = o.scalingMode ?: "keep_aspect",
            fpsLimit = o.fpsLimit ?: 60,
            speedMultiplier = o.speedMultiplier ?: 1.0f,
            graphicsQualityKey = o.graphicsQualityKey ?: "high",
            enable3d = o.enable3d ?: true,
            enableMascot3d = o.enable3d ?: true,
            soundEnabled = o.soundEnabled ?: true,
            virtualMemoryMb = o.virtualMemoryMb ?: 64,
            allowNetworking = o.allowNetworking ?: false,
            useKeypadMode = o.useKeypadMode,
            updatedAt = System.currentTimeMillis()
        )
    }
}

