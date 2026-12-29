package com.example.ui.theme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.ui.screens.LocalRelaxiaLanguage
import com.example.ui.screens.relaxiaLayoutDirection

// Relaxia royal-blue identity, designed as one consistent day/night system.
val WisalInk = Color(0xFF142850)
val WisalPaper = Color(0xFFF2F5FC)
val WisalSage = Color(0xFFDCE8FD)
val WisalMuted = Color(0xFF506582)
val RelaxiaGold = Color(0xFFC5A76B)
private val ReferenceLight = lightColorScheme(
 primary=Color(0xFF244DB3),onPrimary=Color.White,
 primaryContainer=Color(0xFFDCE8FD),onPrimaryContainer=Color(0xFF0D326C),
 secondary=Color(0xFF356DB6),onSecondary=Color.White,
 secondaryContainer=Color(0xFFE5EFFF),onSecondaryContainer=Color(0xFF183E78),
 tertiary=RelaxiaGold,onTertiary=Color(0xFF182945),
 tertiaryContainer=Color(0xFFF5EAD1),onTertiaryContainer=Color(0xFF59461F),
 background=WisalPaper,onBackground=Color(0xFF142850),
 surface=Color.White,onSurface=Color(0xFF142850),
 surfaceVariant=Color(0xFFE9F0FC),onSurfaceVariant=WisalMuted,
 outline=Color(0xFF7587A2),outlineVariant=Color(0xFFDAE3F2),
 error=Color(0xFFAE3E50),onError=Color.White,
 errorContainer=Color(0xFFFDECEF),onErrorContainer=Color(0xFF792738),
 surfaceContainer=Color.White,surfaceContainerLow=Color(0xFFF9FBFF),surfaceContainerHigh=Color(0xFFE6EEFC),
 surfaceContainerLowest=Color.White,surfaceContainerHighest=Color(0xFFDCE8F8),
 inverseSurface=Color(0xFF172944),inverseOnSurface=Color(0xFFF1F6FF),
 inversePrimary=Color(0xFFADC1FF),surfaceTint=Color(0xFF244DB3)
)
private val ReferenceDark = darkColorScheme(
 primary=Color(0xFFADC1FF),onPrimary=Color(0xFF0A224B),
 primaryContainer=Color(0xFF1A488F),onPrimaryContainer=Color(0xFFE6EFFF),
 secondary=Color(0xFFB1C9ED),onSecondary=Color(0xFF0A214B),
 secondaryContainer=Color(0xFF233D64),onSecondaryContainer=Color(0xFFE8F0FF),
 tertiary=RelaxiaGold,onTertiary=Color(0xFF1B2740),
 tertiaryContainer=Color(0xFF51452D),onTertiaryContainer=Color(0xFFF6E5BD),
 background=Color(0xFF0B1528),onBackground=Color(0xFFF0F5FF),
 surface=Color(0xFF13223D),onSurface=Color(0xFFF0F5FF),
 surfaceVariant=Color(0xFF1D3457),onSurfaceVariant=Color(0xFFB4C6E5),
 outline=Color(0xFF8298BC),outlineVariant=Color(0xFF2D4269),
 error=Color(0xFFF2A0AA),onError=Color(0xFF521C27),
 errorContainer=Color(0xFF522431),onErrorContainer=Color(0xFFFFDDE2),
 surfaceContainer=Color(0xFF172947),surfaceContainerLow=Color(0xFF0F1C34),surfaceContainerHigh=Color(0xFF223761),
 surfaceContainerLowest=Color(0xFF0B1528),surfaceContainerHighest=Color(0xFF293F6A),
 inverseSurface=Color(0xFFE7EFFF),inverseOnSurface=Color(0xFF142850),
 inversePrimary=Color(0xFF244DB3),surfaceTint=Color(0xFFADC1FF)
)
// Shared rhythm: compact lists/fields, generous cards, sheets and modals; no new competing color palette.
object RelaxiaLayout {
    val pageInset=18.dp
    val rowInset=12.dp
    val gap=12.dp
    val tightGap=6.dp
    val controlMin=48.dp
    val cardElevation=2.dp
    val fieldRadius=16.dp
    val rowRadius=18.dp
}
val LayaliShapes=Shapes(extraSmall=RoundedCornerShape(10.dp),small=RoundedCornerShape(14.dp),medium=RoundedCornerShape(22.dp),large=RoundedCornerShape(28.dp),extraLarge=RoundedCornerShape(32.dp))
@Composable
fun MyApplicationTheme(isSoftRoseLightTheme:Boolean=true,darkTheme:Boolean=false,layoutDirection:LayoutDirection=relaxiaLayoutDirection(LocalRelaxiaLanguage.current),content: @Composable () -> Unit){
 CompositionLocalProvider(LocalLayoutDirection provides layoutDirection){MaterialTheme(colorScheme=if(darkTheme)ReferenceDark else ReferenceLight,typography=Typography,shapes=LayaliShapes,content=content)}
}
