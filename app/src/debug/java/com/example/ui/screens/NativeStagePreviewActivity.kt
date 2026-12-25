package com.example.ui.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MyApplicationTheme

/** Local instrumentation entry only; no room credentials, network, permissions,
 * account login or payment. Debug manifest marks it non-exported. */
class NativeStagePreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme(darkTheme = true) {
                var choice by remember { mutableStateOf<Int?>(null) }
                BackHandler(choice != null) { choice = null }
                if (choice == null) {
                    Column(Modifier.fillMaxSize().background(Color(0xFF0B1424)).safeDrawingPadding().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Relaxia · Native QA", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                        Text("معاينة محلية فقط · لا اتصال ولا دفع", color = Color(0xFFC9D7F0))
                        listOf("معاينة البث المرئي","معاينة الغرفة الصوتية","معاينة التحدي","معاينة الهدايا").forEachIndexed { index, label ->
                            Button(onClick = { choice = index }, modifier = Modifier.fillMaxWidth()) { Text(label) }
                        }
                        TextButton(onClick = { finish() }) { Text("إغلاق المعاينة") }
                    }
                } else key(choice) {
                    DebugStageFixture(
                        mode = when(choice) { 1 -> NativeStageMode.Voice; 2 -> NativeStageMode.Battle; else -> NativeStageMode.Video },
                        gifts = choice == 3,
                        onExit = { choice = null }
                    )
                }
            }
        }
    }
}
