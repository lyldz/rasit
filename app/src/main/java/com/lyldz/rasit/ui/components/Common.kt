package com.lyldz.rasit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.pressScale
import com.lyldz.rasit.ui.theme.tnum

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val palette = LocalRasitPalette.current
    Text(
        text = text,
        modifier = modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
        color = palette.text
    )
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    val palette = LocalRasitPalette.current
    Box(modifier = modifier.fillMaxWidth().height(1.dp).background(palette.border))
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = LocalRasitPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).pressScale(interactionSource),
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        elevation = ButtonDefaults.buttonElevation(
            defaultElevation = 0.dp,
            pressedElevation = 0.dp,
            focusedElevation = 0.dp,
            hoveredElevation = 0.dp,
            disabledElevation = 0.dp
        ),
        colors = ButtonDefaults.buttonColors(
            containerColor = palette.accent,
            contentColor = if (palette.isDark) Color(0xFF06131C) else Color.White,
            disabledContainerColor = palette.border,
            disabledContentColor = palette.muted
        )
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    val palette = LocalRasitPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp).pressScale(interactionSource),
        enabled = enabled,
        interactionSource = interactionSource,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, palette.border),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = palette.background,
            contentColor = palette.text,
            disabledContentColor = palette.muted
        )
    ) {
        if (leadingIcon != null) {
            leadingIcon()
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun IconActionButton(
    kind: LineIconKind,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null
) {
    val palette = LocalRasitPalette.current
    IconButton(
        onClick = onClick,
        modifier = modifier.size(48.dp),
        enabled = enabled
    ) {
        LineIcon(
            kind = kind,
            modifier = Modifier.size(22.dp),
            tint = when {
                !enabled -> palette.border
                tint != null -> tint
                else -> palette.text
            },
            contentDescription = contentDescription
        )
    }
}

@Composable
fun LoadingState(message: String, modifier: Modifier = Modifier) {
    val palette = LocalRasitPalette.current
    Column(
        modifier = modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(36.dp),
            color = palette.accent,
            strokeWidth = 3.dp
        )
        Spacer(Modifier.height(16.dp))
        Text(text = message, style = MaterialTheme.typography.bodyLarge, color = palette.muted, textAlign = TextAlign.Center)
    }
}

@Composable
fun ErrorState(
    error: WeatherError?,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    title: String = "Hava durumu şu an alınamıyor",
    message: String? = null
) {
    val palette = LocalRasitPalette.current
    val body = message ?: error?.message ?: "Veri gelmedi. Tekrar deneyin."
    // Kendi sunucu hataları (zaman aşımı / ulaşılamama) da Ayarlar eylemini hak eder.
    val showSettings = onOpenSettings != null && (
        error is WeatherError.Network || error is WeatherError.Server ||
            error is WeatherError.InvalidServer || error is WeatherError.Timeout ||
            error is WeatherError.CustomServerUnreachable
        )
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.text,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.muted,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        // %200 fontta iki buton yan yana sığmazsa alt satıra sarar; hedefler 48 dp kalır.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PrimaryButton(text = "Tekrar dene", onClick = onRetry)
            if (showSettings) {
                SecondaryButton(text = "Ayarlar", onClick = onOpenSettings)
            }
        }
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    secondaryActionText: String? = null,
    onSecondaryAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.text,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted,
            textAlign = TextAlign.Center
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            PrimaryButton(text = actionText, onClick = onAction)
        }
        if (secondaryActionText != null && onSecondaryAction != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onSecondaryAction,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(secondaryActionText, color = palette.accent, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
fun InlineErrorBanner(
    error: WeatherError,
    onRetry: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.warn, shape)
            .background(palette.surface)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = "Güncellenemedi",
            style = MaterialTheme.typography.labelLarge,
            color = palette.warn
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = error.message,
            style = MaterialTheme.typography.bodySmall,
            color = palette.text
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp)
            ) {
                Text("Tekrar dene", color = palette.warn, style = MaterialTheme.typography.labelLarge)
            }
            if (onOpenSettings != null && error !is WeatherError.Location) {
                TextButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)
                ) {
                    Text("Ayarlar", color = palette.accent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
