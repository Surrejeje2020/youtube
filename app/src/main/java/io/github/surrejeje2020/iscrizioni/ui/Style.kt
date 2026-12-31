package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Pezzi comuni del restyle (build 36), presi dal mock-up approvato. */

/** Testo piccolo in Ubuntu Sans Mono maiuscolo, sopra i titoli e nelle etichette. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.tertiary, size: Int = 11) {
    Text(
        text.uppercase(),
        modifier = modifier,
        color = color,
        maxLines = 1,
        style = TextStyle(fontFamily = UbuntuSansMono, fontWeight = FontWeight.Bold, fontSize = size.sp, letterSpacing = 1.3.sp),
    )
}

/** Intestazione delle schede: eyebrow arancione e titolo grande; a destra i pulsanti tondi. */
@Composable
fun ScreenHeader(title: String, eyebrow: String?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Eyebrow(eyebrow ?: "", size = 12)
            Text(
                title,
                style = TextStyle(fontFamily = UbuntuSans, fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
                maxLines = 1,
            )
        }
        actions()
    }
}

/** Pulsante tondo da 44 dp su fondo grigio. */
@Composable
fun RoundIconButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(44.dp).alpha(if (enabled) 1f else 0.4f),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp)) }
    }
}

/** Pulsante a pillola da 44 dp con icona e testo (per esempio "All seen"). */
@Composable
fun PillButton(text: String, icon: ImageVector?, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.height(44.dp).alpha(if (enabled) 1f else 0.4f),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

/** Filtro a pillola: pieno melanzana quando è scelto, solo bordo quando non lo è. */
@Composable
fun Pill(text: String, selected: Boolean, leading: ImageVector? = null, onClick: () -> Unit) {
    val shape = CircleShape
    Row(
        Modifier.height(34.dp)
            .background(if (selected) Yaru.Aubergine else Color.Transparent, shape)
            .then(if (selected) Modifier else Modifier.border(BorderStroke(1.dp, MaterialTheme.colorScheme.outline), shape))
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
        if (leading != null) {
            Icon(leading, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = color, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

/** Filtro piccolo e squadrato con il numero in mono (i canali in New). */
@Composable
fun CountChip(text: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.height(28.dp)
            .background(if (selected) Yaru.Aubergine else MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Spacer(Modifier.width(5.dp))
        Text(
            "$count",
            color = if (selected) Color.White else MaterialTheme.colorScheme.tertiary,
            style = TextStyle(fontFamily = UbuntuSansMono, fontWeight = FontWeight.Bold, fontSize = 13.sp),
        )
    }
}

/** Fila orizzontale di filtri con i margini del mock-up. */
val PillRowPadding = PaddingValues(horizontal = 20.dp)

/** Etichetta col bordo, come "WATCH LATER". */
@Composable
fun OutlineTag(text: String) {
    val color = MaterialTheme.colorScheme.tertiary
    Eyebrow(
        text,
        color = color,
        size = 10,
        modifier = Modifier.border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 3.dp),
    )
}

/** Riquadro scuro sopra le miniature (durata, WATCHED). */
@Composable
fun ThumbBadge(text: String, modifier: Modifier = Modifier, size: Int = 11, background: Color = Color(0xD9141414)) {
    Text(
        text,
        color = Color.White,
        style = TextStyle(fontFamily = UbuntuSansMono, fontWeight = FontWeight.Bold, fontSize = size.sp),
        modifier = modifier.background(background, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 3.dp),
    )
}

/** Pulsante grande a pillola del player (56 dp). */
@Composable
fun BigPillButton(text: String, icon: ImageVector, filled: Boolean, modifier: Modifier = Modifier, height: Dp = 56.dp, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (filled) Yaru.Orange else Color.Transparent,
        contentColor = if (filled) Color.White else MaterialTheme.colorScheme.onSurface,
        border = if (filled) null else BorderStroke(2.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth().height(height),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}
