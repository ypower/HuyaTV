package io.github.huyatv.firetv.core

/** Resolution/label form part of a quality. Equal bitrates do not make two qualities equal. */
object QualityOptions {
    fun key(stream:StreamVariant)="${stream.bitrate}|${stream.height}|${stream.label}"
    fun choices(streams:List<StreamVariant>)=streams.sortedWith(compareByDescending<StreamVariant> {it.height}.thenByDescending {it.bitrate}).distinctBy(::key)
    fun onLine(streams:List<StreamVariant>,quality:StreamVariant,cdn:String):StreamVariant =
        streams.filter {key(it)==key(quality)}.sortedWith(compareBy<StreamVariant> {if(it.cdn==cdn)0 else 1}.thenBy {if(it.protocol=="hls")0 else 1}).firstOrNull() ?: quality
    fun display(stream:StreamVariant):String {
        val resolution=when {stream.height>=4320->"8K";stream.height>=2160->"4K";stream.height>=1440->"2K";stream.height>0->"${stream.height}p";else->""}
        val name=if(resolution.isBlank() || stream.label.contains(resolution,true)) stream.label else "$resolution · ${stream.label}"
        val rate=if(stream.knownBitrate && stream.bitrate>0) String.format(java.util.Locale.ROOT," · %.1f Mbps",stream.bitrate/1_000_000.0) else ""
        return name+rate
    }
}
