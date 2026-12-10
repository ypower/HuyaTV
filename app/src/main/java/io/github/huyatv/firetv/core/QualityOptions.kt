package io.github.huyatv.firetv.core

/** Resolution/label form part of a quality. Equal bitrates do not make two qualities equal. */
object QualityOptions {
    fun key(stream:StreamVariant)=stream.qualityId.ifBlank {"${stream.bitrate}|${stream.height}|${stream.label}"}
    fun choices(streams:List<StreamVariant>)=streams.distinctBy(::key)
    fun onLine(streams:List<StreamVariant>,quality:StreamVariant,cdn:String,preferredProtocol:String="hls"):StreamVariant =
        streams.filter {key(it)==key(quality)}.sortedWith(compareBy<StreamVariant> {if(it.cdn==cdn)0 else 1}.thenBy {if(it.protocol==preferredProtocol)0 else 1}).firstOrNull() ?: quality
    fun display(stream:StreamVariant)=stream.label.ifBlank {"默认"}
}
