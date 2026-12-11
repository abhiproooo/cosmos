package com.abhiproooo.cosmos.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun CosmosApp(state: EditorState) {
    val canvasView = remember { mutableStateOf<CanvasView?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101114))
    ) {
        AndroidView(
            factory = { ctx ->
                CanvasView(ctx, state).also { canvasView.value = it }
            },
            modifier = Modifier.fillMaxSize(),
        )

        Toolbar(
            state = state,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(12.dp),
        )
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> canvasView.value?.onResume()
                Lifecycle.Event.ON_PAUSE -> canvasView.value?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun Toolbar(state: EditorState, modifier: Modifier = Modifier) {
    // Reading revision makes Compose re-evaluate the undo/redo availability.
    val revision = state.revision
    val canUndo = remember(revision) { state.canUndo }
    val canRedo = remember(revision) { state.canRedo }

    Surface(
        modifier = modifier,
        color = Color(0xFF181A20),
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = state::undo, enabled = canUndo) { Text("Undo") }
            TextButton(onClick = state::redo, enabled = canRedo) { Text("Redo") }
            TextButton(onClick = state::clearLayer) { Text("Clear") }
            Slider(
                value = state.strokeWidth,
                onValueChange = { state.strokeWidth = it },
                valueRange = 1f..40f,
                modifier = Modifier.width(120.dp),
            )
            Text(
                text = "${state.strokeWidth.toInt()} px",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF9AA3B2),
            )
        }
    }
}
