package app.nudge.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.nudge.R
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

/* ------------------------------ Confirm pop-up ------------------------------ */

/** One look for every "are you sure?": icon, question, what will happen, clear buttons. [buttons] go under the text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConfirmBox(kind: AskKind, title: String, text: String, onDismiss: () -> Unit, buttons: @Composable ColumnScope.() -> Unit) {
    val tint = if (kind == AskKind.DONE) P.acc else P.miss
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(P.sf)
                .then(if (P.dark) Modifier.border(1.dp, P.ln, RoundedCornerShape(28.dp)) else Modifier)
                .verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                when (kind) {
                    AskKind.DELETE -> Icon(Icons.Default.Delete, null, tint = tint, modifier = Modifier.size(22.dp))
                    AskKind.DONE -> Icon(Icons.Default.Check, null, tint = tint, modifier = Modifier.size(22.dp))
                    AskKind.DISCARD -> Icon(Icons.Default.Edit, null, tint = tint, modifier = Modifier.size(22.dp))
                    AskKind.REPLACE -> Icon(painterResource(R.drawable.ic_backup), null, tint = tint, modifier = Modifier.size(22.dp))
                }
            }
            Text(title, color = P.tx, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 14.dp).semantics { heading() })
            Text(text, color = P.mu, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp),
                maxLines = 6, overflow = TextOverflow.Ellipsis)
            buttons()
        }
    }
}

/** Full-width pop-up button: red for losing something, gold for going ahead, outlined for the safe way out. */
@Composable
fun ConfirmButton(text: String, modifier: Modifier = Modifier, danger: Boolean = false, main: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier.heightIn(min = 48.dp).clip(shape)
            .then(if (danger) Modifier.background(P.miss) else if (main) Modifier.primaryFill() else Modifier.border(1.dp, P.mu.copy(alpha = .4f), shape))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (danger) (if (P.dark) Color(0xFF2A1614) else Color.White) else if (main) P.onPr else P.tx,
            fontSize = 15.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable
fun AskDialog(vm: AppViewModel, a: Ask) {
    fun close() { vm.ask.value = null }
    ConfirmBox(a.kind, a.title, a.text, ::close) {
        // Same height even if one label wraps with large text.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ConfirmButton(a.no, Modifier.weight(1f).fillMaxHeight(), onClick = ::close)
            ConfirmButton(a.yes, Modifier.weight(1f).fillMaxHeight(), danger = a.kind != AskKind.DONE, main = a.kind == AskKind.DONE) { close(); a.onYes() }
        }
    }
}

/* ------------------------------ Shared by home and history ------------------------------ */

/** Bell art fading into the background, behind the top of a screen. */
@Composable
fun BellBackdrop() = Box(Modifier.fillMaxSize()) {
    Image(painterResource(R.drawable.home_art), null, Modifier.fillMaxWidth().aspectRatio(1f).align(Alignment.TopCenter), contentScale = ContentScale.Crop)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(colorStops = arrayOf(
        0f to P.bg.copy(alpha = if (P.dark) .62f else .55f), .18f to P.bg.copy(alpha = if (P.dark) .74f else .68f),
        .32f to P.bg.copy(alpha = .95f), .4f to P.bg))))
}

@Composable
fun GroupHeader(label: String, trailing: String? = null, accent: Boolean = false, modifier: Modifier = Modifier) {
    val c = if (accent) P.acc else P.mu
    Row(modifier.fillMaxWidth().padding(start = 24.dp, end = 26.dp, top = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (P.dark) label.uppercase() else label, Modifier.weight(1f).semantics { heading() }, fontSize = if (P.dark) 11.sp else 13.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = if (P.dark) 1.3.sp else 0.sp, color = c)
        if (trailing != null) Text(trailing, color = c, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun TonalIcon(desc: String, icon: ImageVector? = null, @DrawableRes res: Int? = null, onClick: () -> Unit) {
    Box(Modifier.padding(horizontal = 2.dp).size(40.dp).clip(CircleShape)
        .then(if (P.dark) Modifier.background(Color(0x14FFFFFF)).border(1.dp, Color(0x12FFFFFF), CircleShape) else Modifier.background(P.s2))
        .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = desc },
        contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, null, tint = P.mu, modifier = Modifier.size(20.dp))
        if (res != null) Icon(painterResource(res), null, tint = P.mu, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun nudgeLogo() = buildAnnotatedString {
    append("nudge")
    pushStyle(SpanStyle(color = P.acc)); append("."); pop()
}

/** Green tick shown on done items instead of striking the text through. */
@Composable
fun DoneTick() = Box(Modifier.size(26.dp).clip(CircleShape).background(P.okBg), contentAlignment = Alignment.Center) {
    Icon(Icons.Default.Check, null, tint = P.okTx, modifier = Modifier.size(16.dp))
}

@Composable
fun WhatsAppTag(iconOnly: Boolean = false) = Row(
    Modifier.clip(RoundedCornerShape(10.dp)).background(P.okBg).padding(horizontal = if (iconOnly) 5.dp else 7.dp, vertical = if (iconOnly) 3.dp else 1.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(painterResource(R.drawable.ic_whatsapp), if (iconOnly) "WhatsApp" else null, tint = Color.Unspecified, modifier = Modifier.size(12.dp))
    if (!iconOnly) Text(" WhatsApp", color = P.okTx, fontSize = 11.sp, maxLines = 1, softWrap = false)
}
