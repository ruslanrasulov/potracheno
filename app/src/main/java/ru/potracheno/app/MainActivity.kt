package ru.potracheno.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import dagger.hilt.android.AndroidEntryPoint
import ru.potracheno.adapter.`in`.*

private val processScene = SceneTimer(android.os.SystemClock::elapsedRealtime)

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val transfer by viewModels<TransferModel>()
    private val analytics by viewModels<AnalyticsViewModel>()
    val journal by viewModels<JournalModel>()
    val categories by viewModels<CategoriesModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val enabled = resources.getBoolean(ru.potracheno.R.bool.has_scene)
        if (enabled) {
            val transparent = android.graphics.Color.TRANSPARENT
            enableEdgeToEdge(navigationBarStyle = SystemBarStyle.auto(transparent, transparent))
        } else enableEdgeToEdge()
        setContent {
            // При удалении заставки обновляем весь слой, даже если журнал уже отрисован.
            Box(Modifier.fillMaxSize().graphicsLayer()) {
                // После первого кадра сцены рисуем журнал в отдельный буфер.
                // Иначе GPU может отложить всю работу до снятия непрозрачного слоя.
                Box(Modifier.graphicsLayer {
                    compositingStrategy = if (enabled && processScene.showing) CompositingStrategy.Offscreen
                        else CompositingStrategy.Auto
                }) {
                    Notebook(journal, categories, transfer, analytics)
                }
                LaunchScene(processScene, enabled)
            }
        }
    }
}
