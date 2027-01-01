package dev.forge.fitness.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** One icon family: 24 dp grid, 2 dp round strokes. */
object ForgeIcons {
    private fun icon(name: String, vararg paths: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEach { addPath(addPathNodes(it), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) }
        }.build()
    private fun circle(x: Number, y: Number, r: Number) = "M${x.toFloat() - r.toFloat()},${y}a$r,$r 0 1,0 ${r.toFloat() * 2},0a$r,$r 0 1,0 ${-r.toFloat() * 2},0"

    val Today = icon("today", "M5,5h14v15H5z", "M9,3v4M15,3v4", "M9,13l2,2l4,-4")
    val Train = icon("train", "M7,6v12M17,6v12M4,9v6M20,9v6M7,12h10")
    val History = icon("history", circle(12, 12, 9), "M12,7v5l3,2")
    val Progress = icon("progress", "M4,20h16", "M7,16v-4M12,16V8M17,16V4")
    val Settings = icon("settings", "M4,7h10M18,7h2M4,17h2M10,17h10", circle(16, 7, 2), circle(8, 17, 2))
    val Add = icon("add", "M12,5v14M5,12h14")
    val Remove = icon("remove", "M5,12h14")
    val More = icon("more", "M12,5v.01M12,12v.01M12,19v.01")
    val Back = icon("back", "M19,12H5M11,6l-6,6l6,6")
    val Left = icon("left", "M14,6l-6,6l6,6")
    val Right = icon("right", "M10,6l6,6l-6,6")
    val Up = icon("up", "M6,14l6,-6l6,6")
    val Down = icon("down", "M6,10l6,6l6,-6")
    val Check = icon("check", "M5,12.5l4.5,4.5L19,7.5")
    val Close = icon("close", "M6,6l12,12M18,6L6,18")
    val Play = icon("play", "M8,5l11,7l-11,7z")
    val Pause = icon("pause", "M9,5v14M15,5v14")
    val Trash = icon("trash", "M4,7h16M9,7V4h6v3M6,7l1,13h10l1,-13")
    val Edit = icon("edit", "M5,19l1,-4L16,5l3,3L9,18z")
    val Swap = icon("swap", "M4,8h14l-4,-4M20,16H6l4,4")
    val Search = icon("search", circle(11, 11, 6), "M16,16l4,4")
    val Timer = icon("timer", circle(12, 14, 7), "M12,10v4M10,3h4")
    val Copy = icon("copy", "M9,9h11v11H9z", "M5,15H4V4h11v1")
    val Freeze = icon("freeze", "M12,3v18M4.2,7.5l15.6,9M4.2,16.5l15.6,-9")
    private const val STAR = "M12,4l2.500,5.200l5.700,.700l-4.200,3.900l1.100,5.600l-5.100,-2.800l-5.100,2.800l1.100,-5.600l-4.200,-3.900l5.700,-.700z"
    val Star = icon("star", STAR)
    val StarOn: ImageVector = ImageVector.Builder("star_on", 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(STAR), fill = SolidColor(Color.Black), stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineJoin = StrokeJoin.Round).build()
    private const val EYE = "M3,12c3,-4 6,-6 9,-6s6,2 9,6c-3,4 -6,6 -9,6s-6,-2 -9,-6z"
    val Show = icon("show", EYE, circle(12, 12, 2))
    val Hide = icon("hide", EYE, "M5,19L19,5")
    val Link = icon("link", "M14,4h6v6M20,4l-9,9", "M18,14v6H4V6h6")
    val File = icon("file", "M6,3h8l4,4v14H6z", "M9,12h6M9,16h6")

    /** Icons a user can pick for an activity. Keys are saved in the database. */
    val activity: Map<String, ImageVector> = linkedMapOf(
        "check" to Check, "strength" to Train,
        "stretch" to icon("stretch", circle(12, 5, 2), "M12,8v6M4,9l8,1l8,-1M12,14l-5,6M12,14l5,6"),
        "walk" to icon("walk", circle(13, 4, 2), "M12,8l-1,6l4,3l1,4M11,14l-3,6M8,11l4,-3l3,3l3,1"),
        "run" to icon("run", "M13,3L5,14h6l-1,7l8,-11h-6z"),
        "heart" to icon("heart", "M12,20C4,14 3,10 4.500,7.500C6.500,4.500 10.500,5 12,8.500C13.500,5 17.500,4.500 19.500,7.500C21,10 20,14 12,20z"),
        "water" to icon("water", "M12,3c4,5 6,8 6,11a6,6 0 0,1 -12,0c0,-3 2,-6 6,-11z"),
        "food" to icon("food", "M7,3v7M4,3v5a3,3 0 0,0 6,0V3M7,11v10M17,3c-3,2 -3,8 0,9V21M17,3v18"),
        "pill" to icon("pill", "M8.500,20a4.500,4.500 0 0,1 -4.500,-7.500l8,-8a4.500,4.500 0 0,1 7,7l-8,8a4.500,4.500 0 0,1 -2.500,.5z", "M8,8.500l7,7"),
        "sleep" to icon("sleep", "M19,14.500A8,8 0 1,1 10,5a6.500,6.500 0 0,0 9,9.500z"),
        "sun" to icon("sun", circle(12, 12, 4), "M12,3v1M12,20v1M3,12h1M20,12h1M5.600,5.600l.7,.7M17.700,17.700l.7,.7M5.600,18.400l.7,-.7M17.700,6.300l.7,-.7"),
        "book" to icon("book", "M4,5h6a2,2 0 0,1 2,2v13a2,2 0 0,0 -2,-2H4zM20,5h-6a2,2 0 0,0 -2,2v13a2,2 0 0,1 2,-2h6z"),
        "timer" to Timer,
        "block" to icon("block", circle(12, 12, 9), "M6,6l12,12"),
    )
}
