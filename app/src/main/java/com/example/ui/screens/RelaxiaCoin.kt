package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R

/** Minted Royal Blue rim, with the existing launcher artwork as the enamel stamp. */
@Composable
internal fun RelaxiaCoin(modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val d = size.minDimension
            val face = center.copy(y = center.y - d * .048f)
            drawCircle(Color(0x29091431), d * .46f, center + Offset(0f, d * .032f))
            drawCircle(
                Brush.horizontalGradient(listOf(Color(0xFF51391C), Color(0xFFC89A41), Color(0xFF7C541C))),
                d * .45f, center + Offset(0f, d * .044f)
            )
            drawCircle(
                Brush.linearGradient(listOf(Color(0xFFFFEDBA), Color(0xFFD29B37), Color(0xFFFFDC82), Color(0xFF99601A))),
                d * .45f, face
            )
            drawCircle(Color(0xFF674816), d * .405f, face, style = Stroke(d * .014f))
            drawCircle(
                Brush.linearGradient(listOf(Color(0xFF467CD0), Color(0xFF203F85), Color(0xFF142A58))),
                d * .377f, face
            )
            drawCircle(Color(0xFFFDE4A3), d * .333f, face, style = Stroke(d * .009f))
        }
        val shape = RoundedCornerShape(23)
        Image(
            painterResource(R.drawable.relaxia_logo), contentDescription = null,
            modifier = Modifier.fillMaxWidth(.49f).aspectRatio(1f).clip(shape)
                .border(.5.dp, Color(0xFFEDC879), shape)
        )
    }
}
