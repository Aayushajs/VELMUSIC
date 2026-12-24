package com.sanayu.music.ui.liquid.settings.audio

import androidx.lifecycle.ViewModel
import com.sanayu.music.eq.SanayuEqSettings
import com.sanayu.music.eq.SanayuEqStore
import com.sanayu.music.eq.data.ParametricEQBand
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class SanayuEqViewModel @Inject constructor(
    private val store: SanayuEqStore,
) : ViewModel() {
    val eq = store.eq
    val presets = store.presets

    fun setEnabled(enabled: Boolean) = store.setEnabled(enabled)
    fun applyPreset(id: String) = store.applyPreset(id)
    fun reset() = store.reset()
    fun updateNode(index: Int, transform: (ParametricEQBand) -> ParametricEQBand) = store.updateNode(index, transform)
    fun addNode(frequency: Double, gain: Double): Int = store.addNode(frequency, gain)
    fun removeNode(index: Int) = store.removeNode(index)
    fun setPreamp(db: Double) = store.setPreamp(db)
    fun setAutoPreamp(enabled: Boolean) = store.setAutoPreamp(enabled)
    fun savePreset(name: String) = store.savePreset(name)
    fun renamePreset(id: String, name: String) = store.renamePreset(id, name)
    fun deletePreset(id: String) = store.deletePreset(id)
    fun autoHeadroom(settings: SanayuEqSettings): Double = store.autoHeadroom(settings)
}
