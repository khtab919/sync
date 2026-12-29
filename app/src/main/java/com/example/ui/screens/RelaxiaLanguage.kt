package com.example.ui.screens

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import com.example.R
import java.util.Locale

internal val RelaxiaUiLanguages = linkedMapOf(
    "ar" to "العربية", "en" to "English", "tr" to "Türkçe", "de" to "Deutsch",
    "fr" to "Français", "es" to "Español", "it" to "Italiano", "pt" to "Português",
    "ru" to "Русский", "fa" to "فارسی", "ur" to "اردو", "hi" to "हिन्दी"
)
internal fun supportedRelaxiaLanguage(value: String?): String {
    val normalized = value?.let { Locale.forLanguageTag(it.replace('_', '-')).language.lowercase(Locale.ROOT) }
    return normalized?.takeIf { it in RelaxiaUiLanguages } ?: "ar"
}

internal fun relaxiaLayoutDirection(language: String?): LayoutDirection =
    if (supportedRelaxiaLanguage(language) in setOf("ar", "fa", "ur")) LayoutDirection.Rtl else LayoutDirection.Ltr
internal fun deviceRelaxiaLanguage(context: Context): String =
    supportedRelaxiaLanguage(context.getSharedPreferences("layali_appearance", 0).getString("language", "ar"))

internal fun deviceUiText(context: Context, id: Int, vararg args: Any): String {
    val localized = relaxiaLocalizedContext(context, deviceRelaxiaLanguage(context))
    return if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
}

internal val LocalRelaxiaLanguage = compositionLocalOf { "ar" }

internal fun relaxiaLocalizedContext(context: Context, language: String): Context =
    context.createConfigurationContext(Configuration(context.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(supportedRelaxiaLanguage(language)))
    })

@Composable
internal fun uiText(id: Int, vararg args: Any): String {
    val language = LocalRelaxiaLanguage.current
    val context = LocalContext.current
    val localized = remember(context, language) { relaxiaLocalizedContext(context, language) }
    return if (args.isEmpty()) localized.getString(id) else localized.getString(id, *args)
}

// Translate display titles only. Routing keys and backend values remain identical.
@Composable
internal fun localizedRouteTitle(route: String): String = when (route) {
    "تصفح" -> uiText(R.string.ui_home)
    "ريلز" -> uiText(R.string.ui_reels)
    "العرض" -> uiText(R.string.ui_market)
    "دردشة" -> uiText(R.string.ui_messages)
    "حسابي" -> uiText(R.string.ui_my_account)
    "الإعدادات" -> uiText(R.string.ui_settings)
    "الدعم وخدمة العملاء" -> uiText(R.string.ui_support)
    "الحسابات المحظورة" -> uiText(R.string.ui_blocked)
    "من نحن" -> uiText(R.string.ui_about)
    "تعديل الملف الشخصي" -> uiText(R.string.ui_edit_profile)
    "سياسة الخصوصية" -> uiText(R.string.ui_privacy)
    "إرسال بلاغ" -> uiText(R.string.ui_report)
    "الإشعارات", "التنبيهات" -> uiText(R.string.ui_notifications)
    "المحفظة" -> uiText(R.string.ui_wallet)
    "الحجوزات" -> uiText(R.string.ui_my_bookings)
    "محادثة" -> uiText(R.string.ui_chat)
    "محادثة جديدة" -> uiText(R.string.ui_new_message)
    "المحفوظات" -> uiText(R.string.ui_saved)
    else -> route
}

@Composable
internal fun RelaxiaLanguageSelector(onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val current = LocalRelaxiaLanguage.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(uiText(R.string.ui_language) + ": " + RelaxiaUiLanguages.getValue(current))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                RelaxiaUiLanguages.forEach { (code, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; onSelect(code) })
                }
            }
        }
        Text(uiText(R.string.ui_language_preview), style = MaterialTheme.typography.bodySmall)
    }
}
