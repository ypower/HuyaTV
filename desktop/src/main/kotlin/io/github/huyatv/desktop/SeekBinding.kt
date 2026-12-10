package io.github.huyatv.desktop

import javax.swing.JSlider

class SeekBinding(private val slider:JSlider,private val onUserChange:(Int,Boolean)->Unit) {
    private var updating=false
    init { slider.addChangeListener { if(!updating) onUserChange(slider.value,slider.valueIsAdjusting) } }
    fun update(value:Int) { updating=true; try { slider.value=value } finally { updating=false } }
}
