package com.pokechampions.tracker

import android.app.Application
import com.pokechampions.tracker.core.capture.CapturePipelineBridge
import com.pokechampions.tracker.core.common.AppDispatchers
import com.pokechampions.tracker.core.common.Dispatcher
import com.pokechampions.tracker.core.data.repository.SpeciesRepository
import com.pokechampions.tracker.core.recognition.RecognitionPipeline
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class PokeChampionsApp : Application() {

    @Inject lateinit var speciesRepository: SpeciesRepository

    @Inject lateinit var recognitionPipeline: RecognitionPipeline

    @Inject
    @Dispatcher(AppDispatchers.IO)
    lateinit var ioDispatcher: CoroutineDispatcher

    private val appScope by lazy { CoroutineScope(SupervisorJob() + ioDispatcher) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
        CapturePipelineBridge.processor = recognitionPipeline
        appScope.launch {
            runCatching { speciesRepository.syncSeedIfNeeded() }
                .onFailure { Timber.e(it, "Failed to sync species seed") }
        }
    }
}
