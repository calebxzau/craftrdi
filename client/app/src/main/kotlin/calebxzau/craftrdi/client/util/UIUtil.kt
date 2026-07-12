package calebxzau.craftrdi.client.util

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

val baseRoundCornerRadius = 24.dp
val baseRoundCornerShape = RoundedCornerShape(baseRoundCornerRadius)
@Composable
fun FlowRowV(
    modifier: Modifier = Modifier,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable (FlowRowScope.() -> Unit)
) {
    FlowRow(
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = verticalArrangement,
        content = content
    )
}