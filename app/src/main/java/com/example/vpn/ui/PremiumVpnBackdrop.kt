package com.example.vpn.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.AeroColors
import com.example.ui.theme.SpaceGroteskFontFamily

/**
 * Shared luxury Obsidian backdrop with radial ambient glow, optional world mesh art,
 * subtle diagonal hairline grid, and light "ACTION COMMITTEE" watermark typography.
 */
@Composable
fun PremiumVpnBackdrop(
    accentColor: Color = AeroColors.Cyan,
    showWorldMesh: Boolean = true,
    meshAlpha: Float = 0.36f,
    isConnected: Boolean = false,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val previewPainter = if (LocalInspectionMode.current && showWorldMesh) {
        painterResource(R.drawable.img_world_mesh_1798122068066)
    } else null

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(AeroColors.Bg)
    ) {
        if (showWorldMesh) {
            AsyncImage(
                model = R.drawable.img_world_mesh_1798122068066,
                contentDescription = stringResource(R.string.cd_world_backdrop),
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(meshAlpha)
            )
        }

        // Layered ambient luxury lighting + ultra-fine architectural mesh dots
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Top-center primary atmospheric glow (shifts emerald when protected)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isConnected) 0.22f else 0.14f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.5f, h * 0.22f),
                    radius = w * 0.85f
                ),
                radius = w * 0.85f,
                center = Offset(w * 0.5f, h * 0.22f)
            )

            // Subtle warm saffron-gold corner accent echoing the Kashmir flag
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AeroColors.GoldAccent.copy(alpha = 0.08f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.1f, h * 0.05f),
                    radius = w * 0.65f
                ),
                radius = w * 0.65f,
                center = Offset(w * 0.1f, h * 0.05f)
            )

            // Deep Kashmir emerald wash at bottom-right
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        AeroColors.Emerald.copy(alpha = 0.09f),
                        Color.Transparent
                    ),
                    center = Offset(w * 0.92f, h * 0.88f),
                    radius = w * 0.7f
                ),
                radius = w * 0.7f,
                center = Offset(w * 0.92f, h * 0.88f)
            )

            // Delicate horizontal scanline grid for high-tech instrument feel
            val step = 56.dp.toPx()
            var y = step
            while (y < h) {
                drawLine(
                    color = Color.White.copy(alpha = 0.018f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 0.75.dp.toPx()
                )
                y += step
            }
        }

        // Light repeating diagonal "ACTION COMMITTEE" watermark pattern
        Column(
            modifier = Modifier
                .fillMaxSize()
                .rotate(-24f)
                .padding(vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            repeat(8) { index ->
                Text(
                    text = if (index % 2 == 0) {
                        "ACTION COMMITTEE   ·   ACTION COMMITTEE"
                    } else {
                        "·   ACTION COMMITTEE   ·   ACTION COMMITTEE"
                    },
                    fontFamily = SpaceGroteskFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    letterSpacing = 4.sp,
                    color = AeroColors.TextPrimary.copy(alpha = 0.036f),
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(78.dp))
            }
        }

        // Subtle focal "ACTION COMMITTEE" hero watermark (clean, centered, non-intrusive)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.watermark_action_committee),
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                letterSpacing = 5.5.sp,
                color = AeroColors.TextPrimary.copy(alpha = 0.06f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
        }

        // Smooth top-to-bottom vignette to ensure razor-sharp card & text contrast
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to AeroColors.Bg.copy(alpha = 0.58f),
                        0.40f to AeroColors.Bg.copy(alpha = 0.24f),
                        0.82f to AeroColors.Bg.copy(alpha = 0.72f),
                        1f to AeroColors.Bg.copy(alpha = 0.90f)
                    )
                )
        )

        content()
    }
}

/**
 * Reusable high-end glassmorphic card brush for subtle specular rim highlights.
 */
fun premiumGlassBorderBrush(accent: Color = AeroColors.RimBorder, emphasized: Boolean = false): Brush {
    return Brush.linearGradient(
        colors = if (emphasized) {
            listOf(
                accent.copy(alpha = 0.85f),
                accent.copy(alpha = 0.35f),
                AeroColors.GoldAccent.copy(alpha = 0.35f)
            )
        } else {
            listOf(
                Color.White.copy(alpha = 0.16f),
                AeroColors.RimBorder.copy(alpha = 0.7f),
                accent.copy(alpha = 0.22f)
            )
        }
    )
}
