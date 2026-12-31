package io.github.surrejeje2020.iscrizioni.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Le icone della barra in basso, disegnate per l'app: tratto arrotondato da 2 px come Yaru. */
object TabIcons {
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun icon(name: String, strokes: List<String>, fills: List<String> = emptyList()) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            strokes.forEach {
                addPath(
                    addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
            fills.forEach { addPath(addPathNodes(it), fill = SolidColor(Color.Black)) }
        }.build()

    /** Una casa con un piccolo play nella porta. */
    val Home = icon(
        "home",
        listOf("M3.5 10.5 12 4l8.5 6.5V19a1.5 1.5 0 0 1-1.5 1.5H5A1.5 1.5 0 0 1 3.5 19z"),
        listOf("M10.5 12.2v4.6l4-2.3z"),
    )

    /** Una casella di posta con il pallino delle novità. */
    val New = icon(
        "new",
        listOf("M17 5H7a3.5 3.5 0 0 0-3.5 3.5v7.5A3.5 3.5 0 0 0 7 19.5h10a3.5 3.5 0 0 0 3.5-3.5v-5", "M3.5 13h4.2l1.6 2.5h5.4l1.6-2.5h4.2"),
        listOf(circle(19.5f, 5.5f, 2.6f)),
    )

    /** Due persone. */
    val Channels = icon(
        "channels",
        listOf(circle(8.5f, 9f, 3.2f), circle(16.5f, 8f, 2.6f), "M2.8 19.5c.6-3.2 3-5 5.7-5s5.1 1.8 5.7 5", "M15 13.3c2.9-.4 5.6 1.2 6.2 4.4"),
    )

    /** Una bussola. */
    val Discover = icon(
        "discover",
        listOf(circle(12f, 12f, 8.5f), "m15.6 8.4-2.1 5.1-5.1 2.1 2.1-5.1z"),
    )

    /** Tre cursori al posto dell'ingranaggio. */
    val Settings = icon(
        "settings",
        listOf("M4 7h9M17 7h3M4 12h3M11 12h9M4 17h11M19 17h1", circle(15f, 7f, 2f), circle(9f, 12f, 2f), circle(17f, 17f, 2f)),
    )

    // Icone dei pulsanti (build 36), dallo stesso mock-up.
    val Eye = icon("eye", listOf("M2.5 12s3.5-6.5 9.5-6.5 9.5 6.5 9.5 6.5-3.5 6.5-9.5 6.5S2.5 12 2.5 12z", circle(12f, 12f, 2.8f)))
    val EyeOff = icon("eye-off", listOf("M2.5 12s3.5-6.5 9.5-6.5 9.5 6.5 9.5 6.5-3.5 6.5-9.5 6.5S2.5 12 2.5 12z", circle(12f, 12f, 2.8f), "M4 4l16 16"))
    val Refresh = icon("refresh", listOf("M20 11a8 8 0 1 0-2.3 5.7", "M20 4.5V11h-6.5"))
    val AllSeen = icon("all-seen", listOf("m2.5 12.5 4.5 4.5L17 7", "m12 16.5 1 .5L22 7"))
    val Check = icon("check", listOf("m4 12.5 5 5L20 6.5"))
    val Headphones = icon(
        "headphones",
        listOf("M4 14v-2a8 8 0 0 1 16 0v2", "M4.5 14h3v6h-3a1.5 1.5 0 0 1-1.5-1.5v-3A1.5 1.5 0 0 1 4.5 14z", "M16.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3z"),
    )
    val Moon = icon("moon", listOf("M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5z"))
    val Back = icon("back", listOf("M15 5.5 8.5 12l6.5 6.5"))
    val Search = icon("search", listOf(circle(11f, 11f, 6.5f), "m16 16 4.5 4.5"))
    val Close = icon("close", listOf("M6 6l12 12M18 6 6 18"))
    val Stats = icon("stats", listOf("M4 20h16", "M7 16v-4", "M12 16V6", "M17 16v-7"))
    val Bell = icon("bell", listOf("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z", "M10 20.5a2 2 0 0 0 4 0"))
    val BellOn = icon("bell-on", listOf("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z", "M10 20.5a2 2 0 0 0 4 0"), listOf("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z"))
    val Member = icon("member", listOf("M12 3.5l2.6 5.3 5.8.8-4.2 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8-4.2-4.1 5.8-.8z"))
    val MemberOn = icon("member-on", listOf("M12 3.5l2.6 5.3 5.8.8-4.2 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8-4.2-4.1 5.8-.8z"), listOf("M12 3.5l2.6 5.3 5.8.8-4.2 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8-4.2-4.1 5.8-.8z"))
}
