package com.streakguard.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.streakguard.app.R
import com.streakguard.app.ui.theme.JetBrainsMonoFontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.streakguard.app.ui.theme.Tertiary
import com.streakguard.app.ui.theme.CardInnerBackground
import com.streakguard.app.ui.theme.PillBackground
import com.streakguard.app.ui.theme.TextMuted
import com.streakguard.app.ui.theme.TextPrimary

/**
 * App header: flame mark, "StreakGuard" wordmark and the version badge.
 */
@Composable
fun AppHeader(modifier: Modifier = Modifier, showDate: Boolean = false, compact: Boolean = false) {
    val context = LocalContext.current
    val version = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }
    Row(
        modifier = if (showDate) modifier.fillMaxWidth() else modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 25.dp else 44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (compact) Color.Transparent else CardInnerBackground),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_flame),
                contentDescription = "StreakGuard",
                tint = Color.Unspecified,
                modifier = if (compact) Modifier.size(22.dp) else Modifier.size(26.dp, 29.dp),
            )
        }
        Column(modifier = if (showDate) Modifier.weight(1f) else Modifier,
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "StreakGuard",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = if (compact) 18.sp else 20.sp,
            )
            if (!compact) Surface(
                color = PillBackground,
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    "v$version",
                    color = Tertiary,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    letterSpacing = 0.8.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        if (showDate) {
            val date = if (compact) LocalDate.now(ZoneOffset.UTC) else LocalDate.now()
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(date.format(HeaderDateFormat), color = TextPrimary, fontSize = 10.sp,
                    fontFamily = JetBrainsMonoFontFamily)
                Text(if (compact) date.year.toString() + " · UTC" else "LOCAL TIME",
                    color = TextMuted, fontSize = 8.sp, fontFamily = JetBrainsMonoFontFamily)
            }
        }
    }
}

private val HeaderDateFormat = DateTimeFormatter.ofPattern("EEE, dd MMM", Locale.ENGLISH)

/** Small caption used across cards, e.g. "LOCAL STORAGE". */
@Composable
fun MonoCaption(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        color = TextMuted,
        fontFamily = JetBrainsMonoFontFamily,
        fontSize = 11.sp,
        letterSpacing = 0.8.sp,
    )
}
