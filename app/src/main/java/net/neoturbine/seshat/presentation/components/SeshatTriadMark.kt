package net.neoturbine.seshat.presentation.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

/**
 * Stateless brand emblem rendering Seshat's three bullet-journal marks arranged
 * in a balanced triangle cluster:
 * - Top apex: solid dot (`•`) for captured open tasks
 * - Bottom-left vertex: geometric cross (`x`) for completed tasks
 * - Bottom-right vertex: forward chevron (`>`) in accent ink for carried-over tasks
 */
@Composable
fun SeshatTriadMark(
    modifier: Modifier = Modifier,
    primaryMarkColor: Color = MaterialTheme.colorScheme.onSurface,
    accentMarkColor: Color = MaterialTheme.colorScheme.tertiary,
    contentDescription: String? = null,
) {
    val semanticModifier =
        if (contentDescription != null) {
            Modifier.semantics {
                this.contentDescription = contentDescription
                this.role = Role.Image
            }
        } else {
            Modifier
        }

    Spacer(
        modifier =
            modifier
                .then(semanticModifier)
                .drawWithCache {
                    val side = size.minDimension
                    val ox = (size.width - side) / 2f
                    val oy = (size.height - side) / 2f
                    val strokeWidth = side * 0.088f

                    val dotRadius = side * 0.135f
                    val dotCenter = Offset(ox + side * 0.50f, oy + side * 0.24f)

                    val crossCx = ox + side * 0.24f
                    val crossCy = oy + side * 0.74f
                    val crossArm = side * 0.115f
                    val crossStart1 = Offset(crossCx - crossArm, crossCy - crossArm)
                    val crossEnd1 = Offset(crossCx + crossArm, crossCy + crossArm)
                    val crossStart2 = Offset(crossCx + crossArm, crossCy - crossArm)
                    val crossEnd2 = Offset(crossCx - crossArm, crossCy + crossArm)

                    val chevronPath =
                        Path().apply {
                            moveTo(ox + side * 0.71f, oy + side * 0.62f)
                            lineTo(ox + side * 0.875f, oy + side * 0.74f)
                            lineTo(ox + side * 0.71f, oy + side * 0.86f)
                        }
                    val chevronStroke =
                        Stroke(
                            width = strokeWidth,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                        )

                    onDrawBehind {
                        // Top apex: open task dot (•)
                        drawCircle(
                            color = primaryMarkColor,
                            radius = dotRadius,
                            center = dotCenter,
                        )

                        // Bottom-left vertex: completed task cross (x)
                        drawLine(
                            color = primaryMarkColor,
                            start = crossStart1,
                            end = crossEnd1,
                            strokeWidth = strokeWidth,
                            cap = StrokeCap.Round,
                        )
                        drawLine(
                            color = primaryMarkColor,
                            start = crossStart2,
                            end = crossEnd2,
                            strokeWidth = strokeWidth,
                            cap = StrokeCap.Round,
                        )

                        // Bottom-right vertex: carried-over chevron (>)
                        drawPath(
                            path = chevronPath,
                            color = accentMarkColor,
                            style = chevronStroke,
                        )
                    }
                },
    )
}
