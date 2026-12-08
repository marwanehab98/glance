package com.liveglance.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.liveglance.app.engine.device.FlashlightController
import com.liveglance.app.engine.device.TorchState
import kotlinx.coroutines.flow.StateFlow

class FlashlightViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext

    val torchState: StateFlow<TorchState> = FlashlightController.torchState

    fun onSheetOpened() {
        FlashlightController.dispatchRefreshState(appContext)
    }

    fun togglePower() {
        val current = torchState.value
        if (current.isOn) {
            FlashlightController.dispatchTurnOff(appContext)
        } else {
            FlashlightController.dispatchTurnOn(appContext, current.currentLevel)
        }
    }

    fun setLevel(level: Int, immediate: Boolean) {
        FlashlightController.dispatchSetStrengthLevel(
            context = appContext,
            level = level,
            publishImmediately = immediate
        )
    }
}
