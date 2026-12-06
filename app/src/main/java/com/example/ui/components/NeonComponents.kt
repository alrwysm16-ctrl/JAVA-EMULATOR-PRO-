package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.R
import com.example.data.GameCategory
import com.example.data.GameEntity
import com.example.j2me.engine.GameLibraryStatus
import com.example.j2me.parser.CompatibilityStatus
import com.example.j2me.parser.JarCompatibilityReport
import com.example.ui.AppStrings
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CyberCyan
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.RetroGold
import java.io.File

@Composable
fun NeonBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val bg = MaterialTheme.colorScheme.background
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primary.copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(size.width * 0.15f, size.height * 0.12f),
                    radius = size.maxDimension * 0.55f
                ),
                radius = size.maxDimension * 0.55f,
                center = Offset(size.width * 0.15f, size.height * 0.12f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(tertiary.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.85f),
                    radius = size.maxDimension * 0.50f
                ),
                radius = size.maxDimension * 0.50f,
                center = Offset(size.width * 0.88f, size.height * 0.85f)
            )
        }
        content()
    }
}

@Composable
fun NeonCard(
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.outline,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val surface = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f)
    val borderBrush = Brush.linearGradient(
        listOf(accentColor.copy(alpha = 0.90f), MaterialTheme.colorScheme.outline.copy(alpha = 0.70f))
    )
    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
        Column(
            modifier = modifier
                .clip(shape)
                .background(surface)
                .border(1.2.dp, borderBrush, shape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(12.dp),
            content = content
        )
    }
}

@Composable
fun GameCoverArt(
    game: GameEntity,
    modifier: Modifier = Modifier
) {
    val accent = Color(game.accentColorHex)
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.35f), Color(0xFF100722), Color(0xFF1E0D3D))
                )
            )
            .border(1.5.dp, accent.copy(alpha = 0.8f), shape),
        contentAlignment = Alignment.Center
    ) {
        val coverFile = game.coverImagePath?.let { File(it) }?.takeIf { it.exists() }
        if (coverFile != null) {
            AsyncImage(
                model = coverFile,
                contentDescription = game.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Retro grid + genre icon artwork
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = size.width / 6f
                for (i in 1..5) {
                    drawLine(accent.copy(alpha = 0.16f), Offset(i * step, 0f), Offset(i * step, size.height), 1f)
                }
                for (j in 1..7) {
                    drawLine(accent.copy(alpha = 0.16f), Offset(0f, j * step), Offset(size.width, j * step), 1f)
                }
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.22f))
                        .border(1.dp, accent, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = categoryIcon(game.category),
                        contentDescription = game.title,
                        tint = accent,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = game.resolutionText,
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberCyan,
                    fontFamily = JetBrainsMonoFontFamily
                )
            }
        }
        // Bottom title gradient overlay
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDD05030B))))
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Text(
                text = game.title,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun FeaturedGamePosterCard(
    game: GameEntity,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = Color(game.accentColorHex)
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .width(142.dp)
            .height(210.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.8.dp, Brush.verticalGradient(listOf(accent, MaterialTheme.colorScheme.primary)), shape)
            .clickable(onClick = onPlay)
            .testTag("featured_card_${game.id}")
    ) {
        GameCoverArt(game = game, modifier = Modifier.fillMaxSize())
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onFavorite,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0x99060310))
            ) {
                Icon(
                    imageVector = if (game.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = "Favorite",
                    tint = if (game.isFavorite) RetroGold else Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onInfo,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(0x99060310))
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = "Info",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun DetailedGameCard(
    game: GameEntity,
    strings: AppStrings,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    onInfo: () -> Unit,
    modifier: Modifier = Modifier,
    status: GameLibraryStatus = GameLibraryStatus.READY
) {
    val catLabel = runCatching { GameCategory.valueOf(game.category).label(strings.isArabic) }.getOrDefault(game.category)
    val desc = if (strings.isArabic) game.descriptionAr else game.descriptionEn
    val sizeKb = (game.fileSizeBytes / 1024f).coerceAtLeast(1f)

    NeonCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("game_card_${game.id}"),
        accentColor = Color(game.accentColorHex),
        onClick = onPlay
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GameCoverArt(
                game = game,
                modifier = Modifier
                    .width(86.dp)
                    .height(114.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = game.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onFavorite,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (game.isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            contentDescription = strings.favorite,
                            tint = if (game.isFavorite) RetroGold else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val statusColor = when (status) {
                        GameLibraryStatus.READY -> NeonEmerald
                        GameLibraryStatus.RUNNING -> CyberCyan
                        GameLibraryStatus.INSPECTING, GameLibraryStatus.PREPARING -> RetroGold
                        GameLibraryStatus.INCOMPATIBLE, GameLibraryStatus.FAILED -> CoralAlert
                    }
                    AssistBadge(
                        text = if (strings.isArabic) status.labelAr else status.labelEn,
                        color = statusColor
                    )
                    AssistBadge(text = catLabel, color = Color(game.accentColorHex))
                    AssistBadge(text = game.resolutionText, color = CyberCyan)
                    AssistBadge(text = game.midpProfile, color = NeonEmerald)
                    AssistBadge(text = "${sizeKb.toInt()} KB", color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPlay,
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                            .testTag("play_btn_${game.id}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.playNow, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onInfo,
                        modifier = Modifier.height(40.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = strings.info, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun AssistBadge(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.16f))
            .border(0.8.dp, color.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1
        )
    }
}

@Composable
fun GameInfoDialog(
    game: GameEntity,
    strings: AppStrings,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onChangeCover: (() -> Unit)? = null,
    onInspectCompatibility: (suspend (GameEntity) -> JarCompatibilityReport?)? = null
) {
    val ar = strings.isArabic
    val catLabel = runCatching { GameCategory.valueOf(game.category).label(ar) }.getOrDefault(game.category)
    var compat by remember(game.id) { mutableStateOf<JarCompatibilityReport?>(null) }
    LaunchedEffect(game.id) {
        if (onInspectCompatibility != null) {
            compat = onInspectCompatibility(game)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        NeonCard(
            accentColor = Color(game.accentColorHex),
            modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GameCoverArt(game = game, modifier = Modifier.size(80.dp, 102.dp))
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(game.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(game.developer, style = MaterialTheme.typography.bodyMedium, color = CyberCyan)
                    Text("${game.midpProfile} • ${game.cldcConfig}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (ar) game.descriptionAr else game.descriptionEn,
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(10.dp))
            InfoRow(if (ar) "النوع" else "Category", catLabel)
            InfoRow(if (ar) "الإصدار" else "Version", game.version)
            InfoRow(if (ar) "دقة الشاشة" else "Resolution", game.resolutionText)
            InfoRow(if (ar) "الحجم" else "Size", "${(game.fileSizeBytes / 1024f).toInt()} KB")
            InfoRow(if (ar) "المصدر" else "Source", if (game.isBuiltIn) (if (ar) "مدمجة (Homebrew)" else "Built-in Homebrew") else (if (ar) "محلية (JAR)" else "Local JAR"))
            compat?.let { rep ->
                Spacer(Modifier.height(8.dp))
                val statusColor = when (rep.status) {
                    CompatibilityStatus.FULL -> NeonEmerald
                    CompatibilityStatus.PARTIAL -> RetroGold
                    CompatibilityStatus.UNSUPPORTED -> CoralAlert
                }
                InfoRow(if (ar) "حالة التوافق" else "Compatibility", if (ar) rep.status.ar else rep.status.en)
                if (rep.usesM3g) {
                    InfoRow("JSR-184 M3G 3D", if (ar) "مدعوم (OpenGL ES 2.0)" else "Supported (OpenGL ES 2.0)")
                }
                if (rep.detectedApis.isNotEmpty()) {
                    Text(
                        text = rep.detectedApis.joinToString(" • "),
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }
                if (rep.unsupportedApis.isNotEmpty()) {
                    Text(
                        text = (if (ar) "غير مدعوم: " else "Unsupported: ") + rep.unsupportedApis.joinToString(", "),
                        style = MaterialTheme.typography.labelSmall,
                        color = CoralAlert
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                if (onChangeCover != null) {
                    OutlinedButton(onClick = onChangeCover, modifier = Modifier.weight(1f)) {
                        Text(if (ar) "تغيير الغلاف" else "Cover", maxLines = 1)
                    }
                }
                Button(onClick = onPlay, modifier = Modifier.weight(1f)) {
                    Text(strings.playNow, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun TelegramWelcomeDialog(
    strings: AppStrings,
    onOpenChannel: (String) -> Unit,
    onSubscribeNow: () -> Unit,
    onLater: () -> Unit
) {
    val channels = listOf(
        Triple("APK PLUS Channel 1", "https://t.me/qweqwe2019bot2bot", "ألعاب وتطبيقات حصرية"),
        Triple("Abu2Saleh Official", "https://t.me/Abu2Saleh", "تحديثات المحاكي والأخبار"),
        Triple("Pixels X Mods APK", "https://t.me/pixels_x_mods_apk", "ألعاب كلاسيكية نادرة")
    )
    Dialog(onDismissRequest = onLater) {
        NeonCard(
            accentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.verticalScroll(rememberScrollState())
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(R.drawable.ic_app_emblem),
                    contentDescription = "JAVA EMULATOR PRO",
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = strings.welcomeTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = RetroGold
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = strings.welcomeBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(10.dp))
            channels.forEach { (title, url, sub) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                        .border(1.dp, CyberCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable { onOpenChannel(url) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Send, contentDescription = "Telegram", tint = CyberCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        Text(url, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Text(if (strings.isArabic) "اشتراك" else "Join", style = MaterialTheme.typography.labelLarge, color = CyberCyan)
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onLater,
                    modifier = Modifier.weight(1f).testTag("welcome_later_btn")
                ) {
                    Text(strings.later)
                }
                Button(
                    onClick = onSubscribeNow,
                    modifier = Modifier.weight(1f).testTag("welcome_subscribe_btn")
                ) {
                    Text(strings.subscribeNow)
                }
            }
        }
    }
}

fun categoryIcon(categoryName: String): ImageVector = when (categoryName) {
    GameCategory.ACTION.name -> Icons.Filled.FlashOn
    GameCategory.ADVENTURE.name -> Icons.Filled.Explore
    GameCategory.RACING.name -> Icons.Filled.DirectionsCar
    GameCategory.SPORTS.name -> Icons.Filled.EmojiEvents
    GameCategory.FOOTBALL.name -> Icons.Filled.SportsSoccer
    GameCategory.HORROR.name -> Icons.Filled.Visibility
    GameCategory.PUZZLE.name -> Icons.Filled.Extension
    GameCategory.STRATEGY.name -> Icons.Filled.GridOn
    GameCategory.RPG.name -> Icons.Filled.Shield
    GameCategory.ARCADE.name -> Icons.Filled.SportsEsports
    GameCategory.SHOOTER.name -> Icons.Filled.RocketLaunch
    else -> Icons.Filled.VideogameAsset
}
