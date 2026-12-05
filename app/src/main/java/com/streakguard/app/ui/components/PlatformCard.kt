package com.streakguard.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.streakguard.app.R
import com.streakguard.app.ui.home.PlatformUiState
import com.streakguard.app.ui.theme.GeistFontFamily
import com.streakguard.app.ui.theme.JetBrainsMonoFontFamily
import com.streakguard.app.util.TimeUtils
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// Exact colors sampled from the Figma design (StreakGuard-LeetcodeCard).
// ---------------------------------------------------------------------------
private val FigmaCardBg = Color(0xFF1A1F2D)
private val FigmaSubpanelBg = Color(0xFF161B29)
private val FigmaTileBg = Color(0xFF2F3543)
private val FigmaTrackBg = Color(0xFF2F3543)
private val FigmaRefreshBg = Color(0xFF242A38)
private val FigmaOrange = Color(0xFFFF5722)
private val FigmaAmber = Color(0xFFFFB95F)
private val FigmaMint = Color(0xFF4EDEA3)
private val FigmaDarkText = Color(0xFF3B0900)
private val FigmaTitleWhite = Color(0xFFE8ECF8)
private val FigmaWarmWhite = Color(0xFFFFEDE6)
private val FigmaWarmGray = Color(0xFFA89B93)
private val FigmaRefreshText = Color(0xFFDDE2F5)
private val FigmaPillStart = Color(0xFF2A2530)
private val FigmaPillEnd = Color(0xFF5A3A22)
private val FigmaPillSolvedStart = Color(0xFF22302A)
private val FigmaPillSolvedEnd = Color(0xFF2C4A3C)
private val FigmaBtnEnd = Color(0xFFFEAB94)
private val FigmaProgEnd = Color(0xFFFEB25A)

/** Ticking countdown to the next UTC midnight, e.g. "03h 41m 18s". */
@Composable
private fun rememberUtcCountdown(): String {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val diff = (TimeUtils.nextUtcMidnightMillis() - now).coerceAtLeast(0)
    val h = diff / 3_600_000
    val m = (diff % 3_600_000) / 60_000
    val s = (diff % 60_000) / 1_000
    return "%02dh %02dm %02ds".format(h, m, s)
}

/**
 * Platform status card, reproduced exactly from the Figma design:
 * header with platform badge + status pill, streak hero with glowing flame,
 * reset countdown strip with UTC-day progress bar, Direct Solve Daily and
 * Refresh Now actions. Used identically on the Today and LeetCode tabs.
 */
@Composable
fun PlatformCard(
    platform: PlatformUiState,
    isChecking: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val countdown = rememberUtcCountdown()
    val dayProgress = remember(countdown) { TimeUtils.utcDayProgress() }
    val solveInteractions = remember { MutableInteractionSource() }
    val refreshInteractions = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(FigmaCardBg),
    ) {
        // --- Ambient overlays (behind content, clipped to the card) ---
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 40.dp, y = (-40).dp)
                .size(176.dp)
                .background(
                    Brush.radialGradient(
                        0f to Color(0xFFFF4A1F).copy(alpha = 0.30f),
                        1f to Color.Transparent,
                    ),
                    CircleShape,
                ),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-48).dp, y = 48.dp)
                .size(144.dp)
                .background(
                    Brush.radialGradient(
                        0f to Color(0xFF4A3A30).copy(alpha = 0.45f),
                        1f to Color.Transparent,
                    ),
                    CircleShape,
                ),
        )

        Column(modifier = Modifier.padding(16.dp)) {
            // --- Header: platform badge, name, status pill ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(FigmaTileBg),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_logo_code),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(15.dp, 12.dp),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${platform.displayName} Daily",
                        color = FigmaTitleWhite,
                        fontFamily = GeistFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        lineHeight = 18.sp,
                    )
                    Text(
                        if (platform.username.isBlank()) "No username set"
                        else "@${platform.username}",
                        color = FigmaWarmGray,
                        fontFamily = GeistFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
                AnimatedContent(platform.completed, transitionSpec = { statusContentMotion() }, label = "Daily status") { completed ->
                    val (pillText, pillDot, pillStart, pillEnd) = when (completed) {
                        true -> Quad("SOLVED", FigmaMint, FigmaPillSolvedStart, FigmaPillSolvedEnd)
                        false -> Quad("PENDING TODAY", FigmaAmber, FigmaPillStart, FigmaPillEnd)
                        null -> Quad("UNKNOWN", FigmaWarmGray, FigmaPillStart, FigmaPillEnd)
                    }
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(7.dp))
                            .background(Brush.horizontalGradient(listOf(pillStart, pillEnd)))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(6.dp).background(pillDot, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            pillText,
                            color = pillDot,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 11.sp,
                            letterSpacing = 1.sp,
                            lineHeight = 14.sp,
                        )
                    }
                }
            }

            // --- Streak hero + glowing flame ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(75.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        AnimatedContent(platform.streak, transitionSpec = { statusContentMotion() }, label = "Current streak") { streak ->
                            Text(streak?.toString() ?: "-", color = FigmaWarmWhite, fontFamily = GeistFontFamily,
                                fontWeight = FontWeight.ExtraBold, fontSize = 40.sp, lineHeight = 44.sp)
                        }
                        Spacer(Modifier.width(4.dp))
                        Column {
                            Text(
                                "DAYS",
                                color = FigmaWarmWhite,
                                fontFamily = GeistFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 20.sp,
                                lineHeight = 26.sp,
                            )
                            Text(
                                "CURRENT STREAK",
                                color = FigmaWarmGray,
                                fontFamily = GeistFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 10.sp,
                                letterSpacing = 2.sp,
                                lineHeight = 14.sp,
                            )
                        }
                    }
                }
                Box(
                    modifier = Modifier.size(56.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    0f to FigmaOrange.copy(alpha = 0.45f),
                                    0.7f to FigmaOrange.copy(alpha = 0.12f),
                                    1f to Color.Transparent,
                                ),
                                CircleShape,
                            ),
                    )
                    Icon(
                        painter = painterResource(R.drawable.ic_flame),
                        contentDescription = "Streak flame",
                        tint = Color.Unspecified,
                        modifier = Modifier.size(24.dp, 27.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // --- Reset countdown strip + UTC-day progress ---
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FigmaSubpanelBg)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_hourglass),
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(11.dp, 13.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Reset in $countdown",
                        color = FigmaAmber,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "00:00 UTC",
                        color = FigmaWarmGray,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(FigmaTrackBg),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(dayProgress)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                Brush.horizontalGradient(listOf(FigmaOrange, FigmaProgEnd)),
                            ),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // --- Today's question ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(FigmaSubpanelBg)
                    .animateContentSize(tween(ControlMotionMillis))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (platform.questionMissing) {
                    Text(
                        "Unable to refresh",
                        color = FigmaWarmGray,
                        fontFamily = GeistFontFamily,
                        fontSize = 14.sp,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_logo_code),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(15.dp, 12.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = listOfNotNull(
                                platform.questionNumber?.let { "$it." },
                                platform.challengeTitle,
                            ).joinToString(" "),
                            color = FigmaTitleWhite,
                            fontFamily = GeistFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f),
                        )
                        platform.difficulty?.let { DifficultyPill(it) }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // --- Direct Solve Daily (with soft orange glow) ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .background(
                            Brush.radialGradient(
                                0f to FigmaOrange.copy(alpha = 0.35f),
                                0.65f to FigmaOrange.copy(alpha = 0.10f),
                                1f to Color.Transparent,
                            ),
                            RoundedCornerShape(14.dp),
                        ),
                )
                Button(
                    onClick = {
                        openDailyChallenge(context, platform.challengeUrl)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .pressScale(solveInteractions),
                    interactionSource = solveInteractions,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = FigmaDarkText,
                    ),
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(listOf(FigmaOrange, FigmaBtnEnd)),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "Direct Solve Daily",
                                fontFamily = GeistFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                lineHeight = 24.sp,
                            )
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                painter = painterResource(R.drawable.ic_external),
                                contentDescription = null,
                                tint = Color.Unspecified,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // --- Refresh Now ---
            Button(
                onClick = onRefresh,
                enabled = !isChecking,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .pressScale(refreshInteractions),
                interactionSource = refreshInteractions,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FigmaRefreshBg,
                    contentColor = FigmaRefreshText,
                    disabledContainerColor = FigmaRefreshBg,
                    disabledContentColor = FigmaWarmGray,
                ),
                contentPadding = PaddingValues(0.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    AnimatedContent(isChecking, transitionSpec = { statusContentMotion() }, label = "Refresh indicator") { checking ->
                        if (checking) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = FigmaMint)
                        } else {
                            Icon(painterResource(R.drawable.ic_refresh), null, tint = Color.Unspecified,
                                modifier = Modifier.size(12.dp))
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            isChecking -> "Checking…"
                            !platform.questionMissing && platform.statusUnknown -> "Unable to refresh"
                            else -> "Refresh Now"
                        },
                        fontFamily = GeistFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}

private fun openDailyChallenge(context: Context, challengeUrl: String?) {
    val url = challengeUrl ?: "https://leetcode.com/problemset/"
    val leetCodePackage = "com.leetcode.android"
    val appLink = Intent(Intent.ACTION_VIEW, url.toUri()).setPackage(leetCodePackage)

    fun launch(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    if (appLink.resolveActivity(context.packageManager) != null && launch(appLink)) return

    // Some app versions cannot handle challenge links; still open the installed app.
    val app = context.packageManager.getLaunchIntentForPackage(leetCodePackage)
    if (app != null && launch(app)) return

    if (!launch(Intent(Intent.ACTION_VIEW, url.toUri()))) {
        Toast.makeText(context, "No browser available to open LeetCode.", Toast.LENGTH_LONG).show()
    }
}

/** Tiny holder to keep the pill styling readable. */
private data class Quad(
    val text: String,
    val dot: Color,
    val start: Color,
    val end: Color,
)

/** Difficulty pill: Easy = mint, Medium = amber, Hard = red. */
@Composable
private fun DifficultyPill(difficulty: String) {
    val (textColor, start, end) = when (difficulty.lowercase()) {
        "easy" -> Triple(FigmaMint, FigmaPillSolvedStart, FigmaPillSolvedEnd)
        "hard" -> Triple(Color(0xFFFF7B7B), Color(0xFF33252A), Color(0xFF5A2E2E))
        else -> Triple(FigmaAmber, FigmaPillStart, FigmaPillEnd)
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(Brush.horizontalGradient(listOf(start, end)))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            difficulty.replaceFirstChar { it.uppercase() },
            color = textColor,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 11.sp,
            letterSpacing = 0.5.sp,
        )
    }
}
