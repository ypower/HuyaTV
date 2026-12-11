package io.github.huyatv.firetv

import io.github.huyatv.firetv.updates.UpdateRelease
import org.junit.Assert.*
import org.junit.Test

class UpdateReleaseTest {
    private fun release(version:String="1.0.3",url:String="https://github.com/ypower/HuyaTV/releases/download/v$version/HuyaTV-$version.apk",digest:String="sha256:"+"a".repeat(64))="""{"tag_name":"v$version","draft":false,"prerelease":false,"assets":[{"name":"HuyaTV-$version.apk","browser_download_url":"$url","size":4554226,"digest":"$digest"}]}"""
    @Test fun selectsOnlyNewStableApkWithPublisherUrlAndChecksum() {
        val asset=UpdateRelease.parse(release(),"1.0.2")!!
        assertEquals("1.0.3",asset.version);assertEquals("a".repeat(64),asset.sha256)
        assertNull(UpdateRelease.parse(release("1.0.2"),"1.0.2"))
        assertNull(UpdateRelease.parse(release("1.0.1"),"1.0.2"))
        assertNotNull(UpdateRelease.parse(release("1.0.10"),"1.0.9"))
    }
    @Test fun rejectsUntrustedOrIncompleteDownloadsAndPreviewReleases() {
        assertNull(UpdateRelease.parse(release(url="https://example.org/evil.apk"),"1.0.2"))
        assertNull(UpdateRelease.parse(release(digest=""),"1.0.2"))
        assertNull(UpdateRelease.parse(release().replace("\"prerelease\":false","\"prerelease\":true"),"1.0.2"))
        assertNull(UpdateRelease.parse(release().replace("\"draft\":false","\"draft\":true"),"1.0.2"))
        assertNull(UpdateRelease.parse(release().replace("4554226","900000000"),"1.0.2"))
        assertNull(UpdateRelease.parse("not json","1.0.2"))
    }
}
