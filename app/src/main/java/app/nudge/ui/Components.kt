package app.nudge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Pill(
    text: String, selected: Boolean = false, modifier: Modifier = Modifier, small: Boolean = false,
    leading: ImageVector? = null, @DrawableRes leadingRes: Int? = null, color: Color? = null, bg: Color? = null,
    outlined: Boolean = false, onClick: () -> Unit,
) {
    val h = if (small) 32.dp else 36.dp
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .height(h)
                .clip(RoundedCornerShape(50))
                .background(bg ?: if (selected) P.sel else if (outlined || P.dark) Color.Transparent else P.s2)
                .then(if (selected) Modifier.border(1.dp, P.selRing, RoundedCornerShape(50))
                else if ((outlined || P.dark) && bg == null) Modifier.border(1.dp, P.ln, RoundedCornerShape(50)) else Modifier)
                .padding(horizontal = if (small) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val c = color ?: if (selected) P.onSel else P.tx
            if (leading != null) Icon(leading, null, tint = c, modifier = Modifier.size(16.dp))
            if (leadingRes != null) Icon(painterResource(leadingRes), null, tint = c, modifier = Modifier.size(16.dp))
            Text(text, color = c, fontSize = if (small) 12.sp else 13.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal, maxLines = 1)
        }
    }
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = P.mu) =
    Text(text, modifier = modifier, color = color, fontSize = 12.sp)

@Composable
fun MainButton(text: String, enabled: Boolean = true, danger: Boolean = false, leading: ImageVector? = null, onClick: () -> Unit) {
    val fg = when { !enabled -> P.mu; danger -> if (P.dark) Color(0xFF2A1614) else Color.White; else -> P.onPr }
    Row(
        Modifier.height(44.dp).clip(RoundedCornerShape(50)).then(if (danger && enabled) Modifier.background(P.miss) else Modifier.primaryFill(enabled))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leading != null) Icon(leading, null, tint = fg, modifier = Modifier.size(18.dp))
        Text(text, color = fg, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

@Composable
fun RoundIcon(desc: String, icon: ImageVector? = null, @DrawableRes res: Int? = null, tint: Color = P.tx, size: Dp = 44.dp, border: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape)
            .then(if (border) Modifier.border(BorderStroke(1.dp, P.ln), CircleShape) else Modifier)
            .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        if (res != null) Icon(painterResource(res), null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun SheetHandle() = Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
    Box(Modifier.size(36.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(P.ln))
}

@Composable
fun WarnBox(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(P.warnBg).padding(horizontal = 12.dp, vertical = 10.dp),
    content = content,
)

@Composable
fun Stepper(value: String, minWidth: Dp = 36.dp, onMinus: () -> Unit, onPlus: () -> Unit, what: String) {
    // One joined control: [ − | value | + ], value centred, 44 dp tap targets
    Row(Modifier.clip(RoundedCornerShape(50)).background(P.s2).border(1.dp, P.mu.copy(alpha = .25f), RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically) {
        StepBtn("−", "Less $what", onMinus)
        Text(value, fontWeight = FontWeight.Medium, fontSize = 16.sp, color = P.tx, maxLines = 1,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.widthIn(min = minWidth))
        StepBtn("+", "More $what", onPlus)
    }
}

@Composable
private fun StepBtn(t: String, desc: String, onClick: () -> Unit) = Box(
    Modifier.size(44.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
    contentAlignment = Alignment.Center,
) { Text(t, fontSize = 20.sp, color = P.acc) }
