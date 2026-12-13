package chat.weights.mic.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import chat.weights.mic.R

object Cbs {
    val Primary100 = Color(0xFFFF6600)
    val Primary200 = Color(0xFFFF983F)
    val Accent100 = Color(0xFFF5F5F5)
    val Accent200 = Color(0xFF929292)
    val Text100 = Color(0xFFFFFFFF)
    val Text200 = Color(0xFFE0E0E0)
    val Text300 = Color(0xFFC2C2C2)
    val Text400 = Color(0xFFA3A3A3)
    val Text500 = Color(0xFF858585)
    val Bg100 = Color(0xFF1D1F21)
    val Bg200 = Color(0xFF2C2E30)
    val Bg300 = Color(0xFF444648)
    val Amber500 = Color(0xFFF59E0B)
    val Red300 = Color(0xFFFCA5A5)
    val Red900 = Color(0xFF7F1D1D)
    val Green500 = Color(0xFF22C55E)

    val Radius = 8.dp
    val GlassRadius = 24.dp
    val GlassTint = Bg100.copy(alpha = 0.4f)
    val BarFrost = 24.dp

    @OptIn(ExperimentalTextApi::class)
    private fun nunito(w: Int) = Font(R.font.nunito_sans, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

    val Ui = FontFamily(nunito(300), nunito(400), nunito(500), nunito(600), nunito(700))
    val Wordmark = FontFamily(Font(R.font.chakra_petch, FontWeight.Normal), Font(R.font.chakra_petch_bold, FontWeight.Bold))

    private val css = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    val xs = TextStyle(fontFamily = Ui, fontSize = 12.sp, lineHeight = 16.sp, lineHeightStyle = css)
    val sm = TextStyle(fontFamily = Ui, fontSize = 14.sp, lineHeight = 20.sp, lineHeightStyle = css)
    val base = TextStyle(fontFamily = Ui, fontSize = 16.sp, lineHeight = 24.sp, lineHeightStyle = css)
}
