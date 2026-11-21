package dev.horizon.android.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.horizon.android.R
import dev.horizon.android.ui.theme.HzActiveTheme
import dev.horizon.android.ui.theme.HzColor
import dev.horizon.android.ui.theme.HzFont
import dev.horizon.android.ui.theme.HzShape
import dev.horizon.android.ui.theme.HzSpace
import dev.horizon.android.ui.theme.HzText
import dev.horizon.android.ui.theme.HzThemeColors
import dev.horizon.android.ui.theme.HzThemeState
import java.util.Locale

private data class ThemeCardModel(
    val id: String,
    val name: String,
    val tagline: String,
    val colors: HzThemeColors,
    val entry: HzCatalogEntry?,
    val builtIn: Boolean
)

/** Settings > Themes: Galaxy is built in; every other theme is downloaded by the user, on demand. */
@Composable
internal fun HzThemesPage() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        HzThemeStore.refreshInstalled(context)
        if (HzThemeStore.catalog == null) HzThemeStore.loadCatalog(context)
    }

    val catalog = HzThemeStore.catalog
    val installed = HzThemeStore.installed
    val active = HzThemeState.active

    val cards = remember(catalog, installed) {
        buildList {
            add(
                ThemeCardModel(
                    HzActiveTheme.BUILT_IN_ID, HzActiveTheme.Galaxy.name, "Built in", HzActiveTheme.Galaxy.colors, null, true
                )
            )
            catalog.orEmpty().forEach { e -> add(ThemeCardModel(e.id, e.name, e.tagline, e.colors, e, false)) }
            installed.filter { id -> catalog.orEmpty().none { it.id == id } }.forEach { id ->
                HzThemeStore.loadInstalled(context, id)?.let { t -> add(ThemeCardModel(id, t.name, "Downloaded", t.colors, null, false)) }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(HzSpace.M)) {
        Text(
            text = "Pick a look. Themes are not part of the app: each one is a small download (a few MB) that is stored " +
                "on this device, and you can remove it again at any time.",
            fontSize = HzText.Body.sp,
            lineHeight = 17.sp,
            color = HzColor.TextMuted
        )

        HzThemeStore.lastError?.let { err ->
            Text(
                text = err,
                fontSize = HzText.Body.sp,
                color = HzColor.Danger,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(HzShape.Control)
                    .background(HzColor.DangerFill.copy(alpha = 0.7f))
                    .padding(HzSpace.S)
            )
        }

        if (catalog == null) {
            Text("Loading themes\u2026", fontSize = HzText.Body.sp, color = HzColor.TextMuted)
        } else if (HzThemeStore.catalogFailed) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HzSpace.S)
            ) {
                Text(
                    "Couldn't reach the theme server. Check your connection.",
                    fontSize = HzText.Body.sp,
                    color = HzColor.Warning,
                    modifier = Modifier.weight(1f)
                )
                ThemeButton("Retry", filled = false, colors = active.colors) { HzThemeStore.loadCatalog(context) }
            }
        }

        cards.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(HzSpace.M), modifier = Modifier.fillMaxWidth()) {
                row.forEach { m ->
                    ThemeCard(
                        model = m,
                        isActive = active.id == m.id,
                        isInstalled = m.builtIn || m.id in installed,
                        progress = HzThemeStore.downloads[m.id],
                        modifier = Modifier.weight(1f)
                    )
                }
                if (row.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThemeCard(
    model: ThemeCardModel,
    isActive: Boolean,
    isInstalled: Boolean,
    progress: Float?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(
        modifier = modifier
            .hzEnter()
            .hzGlassInner(HzShape.Panel, accent = isActive, darkness = 0.30f)
            .padding(HzSpace.S),
        verticalArrangement = Arrangement.spacedBy(HzSpace.S)
    ) {
        ThemeThumb(model, isActive)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HzSpace.S)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = model.name,
                    fontSize = HzText.Section.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = HzColor.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = model.tagline,
                    fontFamily = HzFont.Mono,
                    fontSize = HzText.Micro.sp,
                    lineHeight = 12.sp,
                    color = HzColor.TextMuted,
                    maxLines = 1
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(model.colors.violet, model.colors.accent, model.colors.accent2, model.colors.background).forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(c)
                            .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    )
                }
            }
        }

        when {
            progress != null -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(HzSpace.S)) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Downloading ${(progress * 100).toInt()}%",
                            fontFamily = HzFont.Mono,
                            fontSize = HzText.Caption.sp,
                            color = HzColor.TextIcon
                        )
                        HzProgressBar(progress = progress, color = model.colors.accent)
                    }
                    ThemeButton("Cancel", filled = false, colors = model.colors) { HzThemeStore.cancelDownload(model.id) }
                }
            }
            isActive -> Text(
                text = "In use",
                fontSize = HzText.Body.sp,
                fontWeight = FontWeight.SemiBold,
                color = HzColor.Accent,
                textAlign = TextAlign.Start,
                modifier = Modifier.height(36.dp).padding(top = 9.dp)
            )
            isInstalled -> Row(horizontalArrangement = Arrangement.spacedBy(HzSpace.S), modifier = Modifier.fillMaxWidth()) {
                ThemeButton("Apply", filled = true, colors = model.colors, modifier = Modifier.weight(1f)) {
                    if (model.builtIn) HzThemeStore.apply(context, HzActiveTheme.Galaxy) else HzThemeStore.applyInstalled(context, model.id)
                }
                if (!model.builtIn) ThemeButton("Remove", filled = false, colors = model.colors) { HzThemeStore.remove(context, model.id) }
            }
            model.entry != null -> ThemeButton(
                text = "Download \u00B7 ${formatSize(model.entry.size)}",
                filled = true,
                colors = model.colors,
                modifier = Modifier.fillMaxWidth()
            ) { HzThemeStore.startDownload(context, model.entry) }
        }
    }
}

@Composable
private fun ThemeThumb(model: ThemeCardModel, isActive: Boolean) {
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(null, model.entry?.id) {
        value = model.entry?.let { HzThemeStore.loadThumb(context, it) }
    }
    val c = model.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 7.2f)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(c.background, c.violet.copy(alpha = 0.7f), c.accent2.copy(alpha = 0.55f))))
    ) {
        if (model.builtIn) {
            Image(
                painter = painterResource(R.drawable.hz_purple_wall),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
        } else thumb?.let {
            Image(bitmap = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        Box(
            modifier = Modifier.matchParentSize().background(
                Brush.verticalGradient(0.55f to Color.Transparent, 1f to c.background.copy(alpha = 0.75f))
            )
        )
        if (isActive) {
            Text(
                text = "IN USE",
                fontFamily = HzFont.Mono,
                fontSize = HzText.Micro.sp,
                fontWeight = FontWeight.Bold,
                color = onColor(c.accent),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(c.violet, c.accent, c.accent2)))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun ThemeButton(
    text: String,
    filled: Boolean,
    colors: HzThemeColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(36.dp)
            .animatedPressScale(pressedScale = 0.96f, onClick = onClick)
            .clip(HzShape.Control)
            .then(
                if (filled) Modifier.background(Brush.horizontalGradient(listOf(colors.violet, colors.accent, colors.accent2)))
                else Modifier.hzGlassInner(HzShape.Control, darkness = 0.2f)
            )
            .padding(horizontal = 14.dp)
    ) {
        Text(
            text = text,
            fontSize = HzText.Body.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (filled) onColor(colors.accent) else HzColor.TextPrimary,
            maxLines = 1
        )
    }
}

private fun onColor(c: Color): Color = if (c.luminance() > 0.5f) Color(0xFF10131A) else Color.White

private fun formatSize(bytes: Long): String =
    if (bytes >= 1_000_000) String.format(Locale.US, "%.1f MB", bytes / 1_000_000.0) else "${(bytes / 1000).coerceAtLeast(1)} KB"
