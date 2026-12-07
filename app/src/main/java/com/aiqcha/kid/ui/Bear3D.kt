package com.aiqcha.kid.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.sceneview.Scene
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberNodes

/** Живой 3D-мишка (bear.glb из assets); clip — имя анимации, как в iOS (BearView). */
@Composable
fun Bear3D(clip: String, modifier: Modifier = Modifier) {
    // эмулятор без видеокарты роняет 3D-движок (Filament) — там показываем Мишку картинкой
    if (isEmulator) {
        AssetImage(poseFor(clip), modifier, androidx.compose.ui.layout.ContentScale.Fit)
        return
    }
    Bear3DScene(clip, modifier)
}

private val isEmulator: Boolean = android.os.Build.FINGERPRINT.let { f ->
    f.startsWith("generic") || f.contains("emu64") || f.contains("sdk_gphone") ||
        android.os.Build.HARDWARE.contains("ranchu") || android.os.Build.HARDWARE.contains("goldfish")
}

private fun poseFor(clip: String): String = when {
    clip.startsWith("Cheer") -> "move_up.png"
    clip.startsWith("Happy") -> "move_spin.png"
    clip.startsWith("Talk") || clip.startsWith("Listening") -> "move_wave.png"
    clip.startsWith("Confused") -> "move_stretch.png"
    else -> "move_wave.png"
}

@Composable
private fun Bear3DScene(clip: String, modifier: Modifier) {
    val engine = rememberEngine()
    val loader = rememberModelLoader(engine)
    val camera = rememberCameraNode(engine) { position = Position(z = 3.2f, y = 0.0f) }
    val bear = remember(loader) {
        ModelNode(
            modelInstance = loader.createModelInstance("bear.glb"),
            autoAnimate = false,
            scaleToUnits = 1.9f,
            centerOrigin = Position(y = 0f)
        )
    }
    val nodes = rememberNodes { add(bear) }
    LaunchedEffect(clip) {
        val names = (0 until bear.animationCount).map { bear.animator.getAnimationName(it) }
        val index = names.indexOf(clip).takeIf { it >= 0 } ?: names.indexOf("Idle_9").coerceAtLeast(0)
        for (i in names.indices) if (i != index) bear.stopAnimation(i)
        bear.playAnimation(index, loop = true)
    }
    Scene(
        modifier = modifier,
        engine = engine,
        modelLoader = loader,
        cameraNode = camera,
        childNodes = nodes,
        isOpaque = false,
        cameraManipulator = null
    )
}
