package com.aiqcha.kid.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.sceneview.Scene
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Scale
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import io.github.sceneview.node.ModelNode
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberNodes

/** Живой 3D-мишка (bear.glb из assets); clip — имя анимации, как в iOS (BearView). */
@Composable
fun Bear3D(clip: String, modifier: Modifier = Modifier, facing: Float = 0f) {
    // эмулятор без видеокарты роняет 3D-движок (Filament) — там показываем Мишку картинкой
    if (isEmulator) {
        AssetImage(poseFor(clip), modifier, androidx.compose.ui.layout.ContentScale.Fit)
        return
    }
    Bear3DScene(clip, modifier, facing)
}

/** Рост Мишки в сцене (камера в 3.2 от него) и рост модели на костях в позе привязки (замерено по bear.glb). */
private const val BEAR_HEIGHT = 1.9f
private const val SKINNED_HEIGHT = 0.9f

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
private fun Bear3DScene(clip: String, modifier: Modifier, facing: Float) {
    val turn by animateFloatAsState(facing, tween(350), label = "turn")
    val engine = rememberEngine()
    val loader = rememberModelLoader(engine)
    val camera = rememberCameraNode(engine) { position = Position(z = 3.2f, y = 0.0f) }
    val bear = remember(loader) {
        // scaleToUnits меряет модель без скелета: у bear.glb сетка в 45 раз меньше, чем Мишка на костях
        // (Armature ×0.01, кости в сантиметрах), и Мишка выходил в 45 раз больше — камера оказывалась внутри него.
        // Поэтому размер и место задаём сами по замеру Мишки на костях: рост 0.9, ступни на 0.
        ModelNode(
            modelInstance = loader.createModelInstance("bear.glb"),
            autoAnimate = false,
            scaleToUnits = null,
            centerOrigin = null
        ).apply {
            scale = Scale(BEAR_HEIGHT / SKINNED_HEIGHT)
            position = Position(y = -BEAR_HEIGHT / 2)
        }
    }
    val nodes = rememberNodes { add(bear) }
    val face = remember { FaceFrame() }
    var px by remember { mutableStateOf(IntSize.Zero) }
    val head = remember(bear) {
        val inst = bear.modelInstance
        inst.entities.firstOrNull { inst.asset.getName(it) == "Head" }
    }
    LaunchedEffect(clip) { BearFace.react(clip) }
    LaunchedEffect(turn) { bear.rotation = Rotation(y = turn) }
    LaunchedEffect(clip) {
        val names = (0 until bear.animationCount).map { bear.animator.getAnimationName(it) }
        val index = names.indexOf(clip).takeIf { it >= 0 } ?: names.indexOf("Idle_9").coerceAtLeast(0)
        for (i in names.indices) if (i != index) bear.stopAnimation(i)
        bear.playAnimation(index, loop = true)
    }
    Box(modifier.onSizeChanged { px = it }) {
    Scene(
        modifier = Modifier.fillMaxSize(),
        engine = engine,
        modelLoader = loader,
        cameraNode = camera,
        childNodes = nodes,
        isOpaque = false,
        cameraManipulator = null,
        onFrame = {
            // мимика: точки лица из кости Head — на экран
            val h = head
            if (h != null && px.width > 0) runCatching {
                val tm = engine.transformManager
                val world = FloatArray(16)
                tm.getWorldTransform(tm.getInstance(h), world)
                val toWorld = mul4(world, BearFace.toHead)
                val view = FloatArray(16).also { camera.camera.getViewMatrix(it) }
                val projD = camera.camera.getProjectionMatrix(null)
                val proj = FloatArray(16) { projD[it].toFloat() }
                val all = mul4(proj, mul4(view, toWorld))
                fun screen(x: Float, y: Float, z: Float): Offset {
                    val c = apply4(all, x, y, z)
                    return Offset((c[0] / c[3] * 0.5f + 0.5f) * px.width, (0.5f - c[1] / c[3] * 0.5f) * px.height)
                }
                face.eyes = listOf(-1f, 1f).map { side ->
                    val ex = side * BearFace.EYE_X
                    val c = screen(ex, BearFace.EYE_Y, BearFace.EYE_Z)
                    val r = screen(ex + BearFace.EYE_W / 2 * kotlin.math.cos(0.31f), BearFace.EYE_Y, BearFace.EYE_Z - side * BearFace.EYE_W / 2 * kotlin.math.sin(0.31f))
                    c to (r - c)
                }
                val top = screen(0f, BearFace.MOUTH_Y, BearFace.MOUTH_Z)
                face.mouth = top to (screen(BearFace.MOUTH_W / 2, BearFace.MOUTH_Y, BearFace.MOUTH_Z) - top)
                face.state = BearFace.tick()
            }
        }
    )
    FaceOverlay(face)
    }
}
