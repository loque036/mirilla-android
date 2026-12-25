package io.github.loque036.mirilla

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The same drawings as in Mirilla's web page. */
object Icons {
    private fun icon(name: String, path: String) = lazy {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 2.1f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            .build()
    }

    val Live by icon("Live", "M4.5 4h5a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z M14.5 4h5a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z M4.5 13h5a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z M14.5 13h5a1.5 1.5 0 0 1 1.5 1.5v4a1.5 1.5 0 0 1 -1.5 1.5h-5a1.5 1.5 0 0 1 -1.5 -1.5v-4a1.5 1.5 0 0 1 1.5 -1.5z")
    val One by icon("One", "M5 4h14a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z M5 13h14a2 2 0 0 1 2 2v3a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-3a2 2 0 0 1 2 -2z")
    val Settings by icon("Settings", "M4 7h9M19 7h1M4 17h1M11 17h9 M13.4 7a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0z M5.4 17a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0z")
    val Back by icon("Back", "M15 5l-7 7 7 7")
    val Next by icon("Next", "M9 5l7 7-7 7")
    val Sound by icon("Sound", "M4 9v6h4l5 4V5L8 9zM16.500 9a4 4 0 0 1 0 6M19 6.500a8 8 0 0 1 0 11")
    val Mute by icon("Mute", "M4 9v6h4l5 4V5L8 9zM17 9l5 6M22 9l-5 6")
    val Leave by icon("Leave", "M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5")
    val Full by icon("Full", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val Photo by icon("Photo", "M4 8h3l2-3h6l2 3h3v11H4z M8.5 13a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0z")
    val Recordings by icon("Recordings", "M6 5h12a3 3 0 0 1 3 3v8a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-8a3 3 0 0 1 3 -3z M10.500 9.500v5l4-2.500z")
    val Mic by icon("Mic", "M12 3h0a3 3 0 0 1 3 3v5a3 3 0 0 1 -3 3h0a3 3 0 0 1 -3 -3v-5a3 3 0 0 1 3 -3z M5.500 11.500a6.500 6.500 0 0 0 13 0M12 18v3")
    val Download by icon("Download", "M12 4v11M7 10.500l5 5 5-5M5 20h14")
    val Play by icon("Play", "M8 5.500v13l11-6.500z")
    val Pause by icon("Pause", "M8.500 6v12M15.500 6v12")
    val Earlier by icon("Earlier", "M18 6l-9 6 9 6zM6 6v12")
    val Later by icon("Later", "M6 6l9 6-9 6zM18 6v12")
    val Bell by icon("Bell", "M6 16.500V11a6 6 0 0 1 12 0v5.500l1.500 1.500h-15zM10 21h4")
}
