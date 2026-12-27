package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = EmeraldPrimaryDark,
    onPrimary = OnEmeraldPrimaryDark,
    primaryContainer = EmeraldContainerDark,
    onPrimaryContainer = OnEmeraldContainerDark,
    secondary = SlateSecondaryDark,
    onSecondary = OnSlateSecondaryDark,
    secondaryContainer = SlateContainerDark,
    onSecondaryContainer = OnSlateContainerDark,
    tertiary = AmberTertiaryDark,
    onTertiary = OnAmberTertiaryDark,
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = OnAmberContainerDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark
)

private val LightColorScheme = lightColorScheme(
    primary = EmeraldPrimary,
    onPrimary = OnEmeraldPrimary,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = OnEmeraldContainer,
    secondary = SlateSecondary,
    onSecondary = OnSlateSecondary,
    secondaryContainer = SlateContainer,
    onSecondaryContainer = OnSlateContainer,
    tertiary = AmberTertiary,
    onTertiary = OnAmberTertiary,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = OnAmberContainer,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight
)

val BalasAiShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Immutable
data class ChatColors(
    val accent: Color,
    val unreadBadge: Color,
    val onUnreadBadge: Color,
    val listBackground: Color,
    val headerBackground: Color,
    val searchBackground: Color,
    val divider: Color,
    val wallpaper: Color,
    val incomingBubble: Color,
    val outgoingBubble: Color,
    val botBubble: Color,
    val bubbleText: Color,
    val metaText: Color,
    val datePillBg: Color,
    val datePillText: Color,
    val composerBg: Color,
    val composerInputBg: Color,
    val memberNamePalette: List<Color>
) {
    fun memberColorFor(name: String): Color {
        val idx = (name.trim().lowercase().hashCode() and Int.MAX_VALUE) % memberNamePalette.size
        return memberNamePalette[idx]
    }
}

@Composable
fun rememberChatColors(darkTheme: Boolean = isSystemInDarkTheme()): ChatColors =
    if (darkTheme) {
        ChatColors(
            accent = ChatAccentDark,
            unreadBadge = ChatUnreadBadgeDark,
            onUnreadBadge = ChatOnUnreadBadgeDark,
            listBackground = ChatListBgDark,
            headerBackground = ChatHeaderBgDark,
            searchBackground = ChatSearchBgDark,
            divider = ChatDividerDark,
            wallpaper = ChatWallpaperDark,
            incomingBubble = ChatIncomingBubbleDark,
            outgoingBubble = ChatOutgoingBubbleDark,
            botBubble = ChatBotBubbleDark,
            bubbleText = ChatBubbleTextDark,
            metaText = ChatMetaTextDark,
            datePillBg = ChatDatePillBgDark,
            datePillText = ChatDatePillTextDark,
            composerBg = ChatComposerBgDark,
            composerInputBg = ChatComposerInputBgDark,
            memberNamePalette = ChatMemberColorsDark
        )
    } else {
        ChatColors(
            accent = ChatAccentLight,
            unreadBadge = ChatUnreadBadgeLight,
            onUnreadBadge = ChatOnUnreadBadgeLight,
            listBackground = ChatListBgLight,
            headerBackground = ChatHeaderBgLight,
            searchBackground = ChatSearchBgLight,
            divider = ChatDividerLight,
            wallpaper = ChatWallpaperLight,
            incomingBubble = ChatIncomingBubbleLight,
            outgoingBubble = ChatOutgoingBubbleLight,
            botBubble = ChatBotBubbleLight,
            bubbleText = ChatBubbleTextLight,
            metaText = ChatMetaTextLight,
            datePillBg = ChatDatePillBgLight,
            datePillText = ChatDatePillTextLight,
            composerBg = ChatComposerBgLight,
            composerInputBg = ChatComposerInputBgLight,
            memberNamePalette = ChatMemberColorsLight
        )
    }

@Composable
fun BalasAiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = BalasAiTypography,
        shapes = BalasAiShapes,
        content = content
    )
}

