package app.openparcels

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The web UI's map icons (Lucide 1.75, ISC licence): stroked outlines on a 24 grid, 2 wide, round
 * ends, so the app's markers look like the web's. Circles, rectangles and polylines of the SVGs
 * are written as paths.
 */
object Lucide {
    private fun outline(name: String, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        for (path in paths) {
            builder.addPath(
                addPathNodes(path),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }

    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

    val House by lazy {
        outline(
            "House",
            "M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8",
            "M3 10a2 2 0 0 1 .709-1.528l7-6a2 2 0 0 1 2.582 0l7 6A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z",
        )
    }
    val Package by lazy {
        outline(
            "Package",
            "M11 21.73a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73z",
            "M12 22V12",
            "M3.29 7L12 12L20.71 7",
            "m7.5 4.27 9 5.15",
        )
    }
    val Truck by lazy {
        outline(
            "Truck",
            "M14 18V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v11a1 1 0 0 0 1 1h2",
            "M15 18H9",
            "M19 18h2a1 1 0 0 0 1-1v-3.65a1 1 0 0 0-.22-.624l-3.48-4.35A1 1 0 0 0 17.52 8H14",
            circle(17f, 18f, 2f),
            circle(7f, 18f, 2f),
        )
    }
    val Van by lazy {
        outline(
            "Van",
            "M13 6v5a1 1 0 0 0 1 1h6.102a1 1 0 0 1 .712.298l.898.91a1 1 0 0 1 .288.702V17a1 1 0 0 1-1 1h-3",
            "M5 18H3a1 1 0 0 1-1-1V8a2 2 0 0 1 2-2h12c1.1 0 2.1.8 2.4 1.8l1.176 4.2",
            "M9 18h5",
            circle(16f, 18f, 2f),
            circle(7f, 18f, 2f),
        )
    }
    val Plane by lazy {
        outline(
            "Plane",
            "M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.1-1.1.5l-.3.5c-.2.5-.1 1 .3 1.3L9 12l-2 3H4l-1 1 3 2 2 3 1-1v-3l3-2 3.5 5.3c.3.4.8.5 1.3.3l.5-.2c.4-.3.6-.7.5-1.2z",
        )
    }
    val Ship by lazy {
        outline(
            "Ship",
            "M12 2v2",
            "M12 9.189V13",
            "M19 12V6a2 2 0 00-2-2H7a2 2 0 00-2 2v6",
            "M19.38 19A11.6 11.6 0 0021 13l-8.188-3.639a2 2 0 00-1.624 0L3 13.001a11.6 11.6 0 002.81 7.76",
            "M2 20c.6.5 1.2 1 2.5 1 2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1s1.2 1 2.5 1c2.5 0 2.5-2 5-2 1.3 0 1.9.5 2.5 1",
        )
    }
    val Train by lazy {
        outline(
            "Train",
            "M6 3h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
            "M4 11h16",
            "M12 3v8",
            "m8 19-2 3",
            "m18 22-2-3",
            "M8 15h.01",
            "M16 15h.01",
        )
    }
    val Helicopter by lazy {
        outline(
            "Helicopter",
            "M11 17v4",
            "M14 3v8a2 2 0 0 0 2 2h5.865",
            "M17 17v4",
            "M18 17a4 4 0 0 0 4-4 8 6 0 0 0-8-6 6 5 0 0 0-6 5v3a2 2 0 0 0 2 2z",
            "M2 10v5",
            "M6 3h16",
            "M7 21h14",
            "M8 13H2",
        )
    }
    val Bike by lazy {
        outline(
            "Bike",
            circle(18.5f, 17.5f, 3.5f),
            circle(5.5f, 17.5f, 3.5f),
            circle(15f, 5f, 1f),
            "M12 17.5V14l-3-3 4-3 2 3h2",
        )
    }
}

/** The map icon for how a parcel travels (`transport`, from the server), as on the web. */
fun transportIcon(transport: String?): ImageVector = when (transport) {
    "plane" -> Lucide.Plane
    "ship" -> Lucide.Ship
    "train" -> Lucide.Train
    "heli" -> Lucide.Helicopter
    "bike" -> Lucide.Bike
    "van" -> Lucide.Van
    "truck" -> Lucide.Truck
    else -> Lucide.Package
}
