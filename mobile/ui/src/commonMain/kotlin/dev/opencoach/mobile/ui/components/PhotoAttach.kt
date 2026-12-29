package dev.opencoach.mobile.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opencoach.mobile.i18n.photo
import dev.opencoach.mobile.photo.PhotoAttachment
import dev.opencoach.mobile.photo.PhotoSource
import dev.opencoach.mobile.ui.LocalLang
import dev.opencoach.mobile.ui.theme.Gc
import org.jetbrains.compose.resources.decodeToImageBitmap
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * ADR 0029 section 6: the photo button (Secondary, D6/D71) and, once a photo is attached, its small removable thumbnail. With a camera
 * the button opens two choices ("Maak een foto", "Kies een foto"); without one (the simulator) it opens the library at once.
 * The thumbnail is only ever the picked photo, small; nothing here keeps it.
 */
@Composable
fun PhotoAttach(
    photo: PhotoAttachment?,
    canTake: Boolean,
    onPick: (PhotoSource) -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** A photo was asked for and is not in yet: the slot shows at once with a quiet spinner and the "Foto voorbereiden…" line. */
    preparing: Boolean = false,
    /** The line icon of the "Foto" button: a camera where it stands alone in a form; the chat's composer has none. */
    icon: ImageVector? = null,
) {
    val lang = LocalLang.current
    var choosing by remember { mutableStateOf(PhotoMenuDebug.startOpen) }
    if (preparing) {
        // Same 56 pt slot as the thumbnail (no jump when it arrives); the line is polite, the spinner is static under Reduce Motion.
        val slot: @Composable () -> Unit = {
            Box(Modifier.size(56.dp).clip(Gc.shapes.inner).background(Gc.colors.surface2), contentAlignment = Alignment.Center) { Spinner() }
        }
        val line: @Composable (Modifier) -> Unit = { m ->
            Text(
                lang.photo["photo.preparing"], style = if (Gc.a11y.accessibilitySize) Gc.type.footnote else Gc.type.subheadRegular, color = Gc.colors.ink2,
                modifier = m.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        // At an accessibility size the line goes under the slot: beside it "voorbereiden…" would break inside the word.
        if (Gc.a11y.accessibilitySize) Column(modifier.testTag(PhotoTags.PREPARING), verticalArrangement = Arrangement.spacedBy(8.dp)) { slot(); line(Modifier) }
        else Row(modifier.testTag(PhotoTags.PREPARING), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { slot(); line(Modifier.weight(1f)) }
        return
    }
    if (photo != null) {
        // At an accessibility size the remove verb goes under the thumbnail: beside it its words would break.
        val remove: @Composable () -> Unit = { GcButton(lang.photo["photo.remove"], { onRemove() }, enabled = enabled, destructive = true) }
        if (Gc.a11y.accessibilitySize) Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) { PhotoThumb(photo); remove() }
        else Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { PhotoThumb(photo); remove() }
        return
    }
    // The button opens a real menu anchored to it (two rows); without a camera it opens the library at once.
    Box(modifier) {
        GcButton(
            lang.photo["photo.add"],
            { if (canTake) choosing = !choosing else onPick(PhotoSource.LIBRARY) },
            kind = ActionKind.Secondary, enabled = enabled, icon = icon,
        )
        DropdownMenu(
            expanded = choosing && canTake, onDismissRequest = { choosing = false },
            modifier = Modifier.testTag(PhotoTags.MENU).background(Gc.colors.surface),
        ) {
            listOf(PhotoSource.CAMERA to "photo.take", PhotoSource.LIBRARY to "photo.pick").forEach { (source, key) ->
                DropdownMenuItem(
                    text = { Text(lang.photo[key], style = if (Gc.a11y.accessibilitySize) Gc.type.subheadRegular else Gc.type.body, color = Gc.colors.ink) },
                    onClick = { choosing = false; onPick(source) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag(if (source == PhotoSource.CAMERA) PhotoTags.TAKE else PhotoTags.PICK),
                    enabled = enabled,
                )
            }
        }
    }
}

/** Test tags of the photo slot's states and menu rows. */
object PhotoTags {
    const val PREPARING = "photo.preparing"
    const val MENU = "photo.menu"
    const val TAKE = "photo.menu.take"
    const val PICK = "photo.menu.pick"
}

/** Snapshot hook: the menu of the next [PhotoAttach] starts open (the harness has no touch). Always reset by the test that sets it. */
internal object PhotoMenuDebug { var startOpen: Boolean = false }

/** A 56 pt rounded thumbnail of [photo]; the `surface2` tone when it cannot be decoded. Described to VoiceOver as the photo word. */
@OptIn(ExperimentalEncodingApi::class)
@Composable
fun PhotoThumb(photo: PhotoAttachment, modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    val bitmap: ImageBitmap? = remember(photo.data) {
        try { Base64.decode(photo.data).decodeToImageBitmap() } catch (_: Exception) { null }
    }
    Box(modifier.size(56.dp).clip(Gc.shapes.inner).background(Gc.colors.surface2)) {
        bitmap?.let { Image(it, contentDescription = lang.photo["photo.add"], contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
    }
}

/** The small "foto" marker of a sent message: a word, never the image (ADR 0029 section 4). */
@Composable
fun PhotoMarker(modifier: Modifier = Modifier) {
    val lang = LocalLang.current
    Text(
        lang.photo["photo.marker"], style = Gc.type.caption.copy(fontWeight = FontWeight(600)), color = Gc.colors.ink2,
        modifier = modifier.clip(Gc.shapes.inner).background(Gc.colors.surface2).padding(horizontal = 8.dp, vertical = 2.dp)
            .clearAndSetSemantics { contentDescription = lang.photo["photo.marker"] },
    )
}
