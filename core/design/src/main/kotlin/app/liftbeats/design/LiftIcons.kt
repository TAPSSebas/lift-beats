package app.liftbeats.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One icon family: thin rounded lines, with solid shapes only for playback controls. */
object LiftIcons {
    val Music = line("M9,18V5l11,-2v13" + dot(6.5f, 18f, 2.5f) + dot(17.5f, 16f, 2.5f))
    val Connect = line(dot(12f, 12f, 1.6f) + "M7.8,16.2a6,6 0 0 1 0,-8.4M16.2,7.8a6,6 0 0 1 0,8.4M4.9,19.1a10,10 0 0 1 0,-14.2M19.1,4.9a10,10 0 0 1 0,14.2")
    val Settings = line("M4,7h10M18,7h2M4,17h2M10,17h10" + dot(16f, 7f, 2f) + dot(8f, 17f, 2f))
    val Back = line("M15,5l-7,7l7,7")
    val Forward = line("M9,5l7,7l-7,7")
    val Down = line("M5,9l7,7l7,-7")
    val Share = line("M12,15V3M7,8l5,-5l5,5M5,13v7h14v-7")
    val Scan = line("M4,8V4h4M16,4h4v4M20,16v4h-4M8,20H4v-4M4,12h16")
    val Queue = line("M4,6h16M4,12h16M4,18h9M17,18h3")
    val Folder = line("M3,6h6l2,2h10v11H3z")
    val More = solid(dot(12f, 5f, 1.7f) + dot(12f, 12f, 1.7f) + dot(12f, 19f, 1.7f))
    val Search = line(dot(10.5f, 10.5f, 6f) + "M15,15l5.5,5.5")
    val Plus = line("M12,5v14M5,12h14")
    val Minus = line("M5,12h14")
    val Check = line("M5,12.5l5,5L19.5,7")
    val Dumbbell = line("M7,6v12M17,6v12M4,9v6M20,9v6M7,12h10")
    val Trophy = line("M8,4h8v6a4,4 0 0 1 -8,0zM8,5.5H4.5v1.5a3.5,3.5 0 0 0 3.7,3.5M16,5.5h3.5v1.5a3.5,3.5 0 0 1 -3.7,3.5M12,14v4M8.5,20h7M10,18h4")
    val Close = line("M6,6l12,12M18,6l-12,12")
    val Playlist = line("M4,6h11M4,11h11M4,16h6M19,6v10" + dot(16.8f, 16.5f, 2.2f))
    val Volume = line("M4,10v4h3l5,4V6L7,10zM15.5,9a4,4 0 0 1 0,6M18,6.5a8,8 0 0 1 0,11")
    val Sort = line("M4,7h16M4,12h11M4,17h6")
    val MicOff = line("M12,3a3,3 0 0 1 3,3v5a3,3 0 0 1 -6,0V6a3,3 0 0 1 3,-3zM5,11a7,7 0 0 0 14,0M12,18v3M4,4l16,16")
    val Bluetooth = line("M7,8l10,8l-5,4V4l5,4l-10,8")
    val Album = line(dot(12f, 12f, 9f) + dot(12f, 12f, 2.5f))
    val Person = line(dot(12f, 8f, 4f) + "M4,21a8,8 0 0 1 16,0")
    val Mic = line("M12,3a3,3 0 0 1 3,3v5a3,3 0 0 1 -6,0V6a3,3 0 0 1 3,-3zM5,11a7,7 0 0 0 14,0M12,18v3")
    val Headphones = line("M4,17v-5a8,8 0 0 1 16,0v5M4,14h3v6H5a1,1 0 0 1 -1,-1zM20,14h-3v6h2a1,1 0 0 0 1,-1z")
    val Again = line("M5,12a7,7 0 1 0 2.6,-5.4M5,4v4h4")
    val Stats = line("M5,20v-6M12,20V5M19,20v-10")
    val Shuffle = line("M3,6h4l10,12h4M3,18h4l3,-3.6M14,9.6L17,6h4M18.5,3.5l2.5,2.5l-2.5,2.5M18.5,15.5l2.5,2.5l-2.5,2.5")
    val Repeat = line("M4,11V9a3,3 0 0 1 3,-3h12M16.5,3.5l2.5,2.5l-2.5,2.5M20,13v2a3,3 0 0 1 -3,3H5M7.5,20.5l-2.5,-2.5l2.5,-2.5")
    val RepeatOne = line("M4,11V9a3,3 0 0 1 3,-3h12M16.5,3.5l2.5,2.5l-2.5,2.5M20,13v2a3,3 0 0 1 -3,3H5M7.5,20.5l-2.5,-2.5l2.5,-2.5M11,10.5l1.4,-1v5")
    val Play = solid("M8,5v14l11,-7z")
    val Pause = solid("M6.5,5h4v14h-4zM13.5,5h4v14h-4z")
    val Next = solid("M6,6v12l9,-6zM16,6h2v12h-2z")
    val Previous = solid("M18,6v12l-9,-6zM6,6h2v12h-2z")

    private fun dot(x: Float, y: Float, r: Float) = "M${x - r},${y}a$r,$r 0 1 0 ${2 * r},0a$r,$r 0 1 0 ${-2 * r},0z"

    private fun line(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), stroke = SolidColor(Color.Black), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()

    private fun solid(path: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
}
