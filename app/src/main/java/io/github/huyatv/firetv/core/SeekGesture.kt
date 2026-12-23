package io.github.huyatv.firetv.core

class SeekGesture {
    companion object {
        const val STEP_MS=5000L
        const val HOLD_DELAY_MS=450L
        const val REPEAT_MS=250L
        fun target(position:Long,duration:Long,delta:Long):Long {
            val base=position.coerceAtLeast(0)
            val shifted=when {
                delta>0 && base>Long.MAX_VALUE-delta->Long.MAX_VALUE
                delta<0 && base<Long.MIN_VALUE-delta->0
                else->base+delta
            }.coerceAtLeast(0)
            return if(duration>0)shifted.coerceAtMost(duration) else shifted
        }
        fun feedback(position:Long,duration:Long,delta:Long):String {
            fun time(ms:Long):String {
                val s=(ms/1000).coerceAtLeast(0)
                return if(s>=3600) "%02d:%02d:%02d".format(java.util.Locale.ROOT,s/3600,s/60%60,s%60)
                    else "%02d:%02d".format(java.util.Locale.ROOT,s/60,s%60)
            }
            val amount=if(delta==Long.MIN_VALUE)Long.MAX_VALUE else kotlin.math.abs(delta)
            return "${time(position)} / ${if(duration>0)time(duration) else "未知"} · ${if(delta>=0)"+" else "−"}${amount/1000}秒"
        }
    }
    var activeDirection=0;private set
    var totalDeltaMs=0L;private set
    private var nextRepeat=0L
    private var heldSince=0L
    fun press(direction:Int,now:Long):Long {
        require(direction==1 || direction== -1)
        if(activeDirection==direction)return 0
        activeDirection=direction;heldSince=now;nextRepeat=now+HOLD_DELAY_MS
        val delta=direction*STEP_MS;totalDeltaMs=delta
        return delta
    }
    fun repeat(now:Long):Long {
        if(activeDirection==0 || now<nextRepeat)return 0
        nextRepeat=now+REPEAT_MS
        val elapsed=(now-heldSince).coerceAtLeast(0)
        val step=when { elapsed>=10000->30000L;elapsed>=5000->20000L;elapsed>=2000->10000L;else->STEP_MS }
        val delta=activeDirection*step;totalDeltaMs+=delta
        return delta
    }
    fun release(direction:Int) {if(activeDirection==direction)activeDirection=0}
    fun cancel() {activeDirection=0;totalDeltaMs=0;nextRepeat=0;heldSince=0}
}
