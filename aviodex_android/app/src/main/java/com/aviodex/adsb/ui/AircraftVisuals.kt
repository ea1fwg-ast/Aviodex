package com.aviodex.adsb.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aviodex.adsb.model.Rarity
import com.aviodex.adsb.model.SilhouetteType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun RarityBadge(rarity: Rarity, modifier: Modifier = Modifier) {
    val lang = LocalAppLang.current
    val color = Color(rarity.colorHex)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xCC0B1220))
            .border(1.dp, color.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = rarity.labelFor(lang),
            color = color,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun AircraftPhotoOrSilhouette(
    photoPath: String?,
    silhouette: SilhouetteType,
    accentColor: Color,
    modifier: Modifier = Modifier,
    locked: Boolean = false,
    photoVersion: Long = 0L
) {
    val fileStamp = if (!locked && !photoPath.isNullOrEmpty()) {
        val f = File(photoPath)
        if (f.exists()) "${f.lastModified()}_${f.length()}" else "missing"
    } else "none"
    val bitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = photoPath,
        key2 = "$locked|$photoVersion|$fileStamp"
    ) {
        value = if (!locked && !photoPath.isNullOrEmpty()) {
            withContext(Dispatchers.IO) {
                try {
                    val file = File(photoPath)
                    if (file.exists() && file.length() > 1024) {
                        BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                    } else null
                } catch (_: Exception) {
                    null
                }
            }
        } else null
    }

    Box(
        modifier = modifier
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0F1C2E), Color(0xFF172840))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        val img = bitmap
        if (img != null) {
            Image(
                bitmap = img,
                contentDescription = "Foto del avión",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AircraftSilhouetteCanvas(
                type = silhouette,
                tint = if (locked) Color(0xFF334155) else accentColor.copy(alpha = 0.85f),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(10.dp)
            )
        }
    }
}

@Composable
fun AircraftSilhouetteCanvas(
    type: SilhouetteType,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        val s = minOf(w, h) * 0.42f

        if (type == SilhouetteType.HELICOPTER) {
            // Helicopter top-down silhouette with rotor blades
            drawCircle(tint.copy(alpha = 0.28f), radius = s * 0.92f, center = Offset(cx, cy), style = Stroke(width = 2.5f))
            drawLine(tint, Offset(cx - s * 0.85f, cy - s * 0.35f), Offset(cx + s * 0.85f, cy + s * 0.35f), strokeWidth = 4f)
            drawLine(tint, Offset(cx - s * 0.35f, cy + s * 0.85f), Offset(cx + s * 0.35f, cy - s * 0.85f), strokeWidth = 4f)
            val body = Path().apply {
                moveTo(cx, cy - s * 0.45f)
                lineTo(cx + s * 0.22f, cy)
                lineTo(cx + s * 0.08f, cy + s * 0.85f)
                lineTo(cx - s * 0.08f, cy + s * 0.85f)
                lineTo(cx - s * 0.22f, cy)
                close()
            }
            drawPath(body, color = tint)
            return@Canvas
        }

        val wingSpan = when (type) {
            SilhouetteType.QUADJET -> 0.98f
            SilhouetteType.WIDEBODY -> 0.95f
            SilhouetteType.MILITARY -> 0.90f
            SilhouetteType.TURBOPROP -> 0.88f
            SilhouetteType.LIGHT_PROP -> 0.85f
            SilhouetteType.BIZJET -> 0.72f
            SilhouetteType.REGIONAL -> 0.76f
            SilhouetteType.NARROWBODY -> 0.82f
            SilhouetteType.HELICOPTER -> 0.8f
        }
        val sweep = when (type) {
            SilhouetteType.TURBOPROP, SilhouetteType.LIGHT_PROP -> 0.06f
            SilhouetteType.BIZJET -> 0.32f
            else -> 0.24f
        }

        rotate(degrees = 35f, pivot = Offset(cx, cy)) {
            val plane = Path().apply {
                // Nose
                moveTo(cx, cy - s * 0.92f)
                // Right fuselage -> wing
                lineTo(cx + s * 0.11f, cy - s * 0.35f)
                lineTo(cx + s * wingSpan, cy + s * sweep)
                lineTo(cx + s * wingSpan, cy + s * (sweep + 0.14f))
                lineTo(cx + s * 0.11f, cy + s * 0.12f)
                // Right tail
                lineTo(cx + s * 0.09f, cy + s * 0.60f)
                lineTo(cx + s * 0.34f, cy + s * 0.80f)
                lineTo(cx + s * 0.34f, cy + s * 0.90f)
                lineTo(cx, cy + s * 0.78f)
                // Left tail
                lineTo(cx - s * 0.34f, cy + s * 0.90f)
                lineTo(cx - s * 0.34f, cy + s * 0.80f)
                lineTo(cx - s * 0.09f, cy + s * 0.60f)
                // Left wing
                lineTo(cx - s * 0.11f, cy + s * 0.12f)
                lineTo(cx - s * wingSpan, cy + s * (sweep + 0.14f))
                lineTo(cx - s * wingSpan, cy + s * sweep)
                lineTo(cx - s * 0.11f, cy - s * 0.35f)
                close()
            }
            drawPath(plane, color = tint)

            if (type == SilhouetteType.QUADJET || type == SilhouetteType.MILITARY) {
                // 4 engine pods hint
                for (ex in listOf(-0.34f, -0.58f, 0.34f, 0.58f)) {
                    drawCircle(tint, radius = s * 0.07f, center = Offset(cx + s * ex, cy + s * 0.02f))
                }
            } else if (type == SilhouetteType.TURBOPROP) {
                for (ex in listOf(-0.34f, 0.34f)) {
                    drawCircle(tint, radius = s * 0.08f, center = Offset(cx + s * ex, cy - s * 0.04f))
                }
            }
        }
    }
}
