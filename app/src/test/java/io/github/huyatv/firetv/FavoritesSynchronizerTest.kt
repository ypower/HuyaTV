package io.github.huyatv.firetv

import io.github.huyatv.firetv.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28])
class FavoritesSynchronizerTest {
    private class Fake:AccountService {
        var uid="100";var fail=false;var ignoreWrites=false;var canonical=""
        val follows=linkedMapOf<String,HuyaFollow>()
        val writes=mutableListOf<Pair<String,Boolean>>()
        override fun checkAccount()=HuyaAccount(uid,"昵称")
        override fun fetchFollowing()=follows.values.toList()
        override fun setFollowing(roomId:String,following:Boolean,expectedAccountUid:String):String {
            check(expectedAccountUid==uid)
            if(fail)throw IOException("offline")
            writes+=roomId to following
            val id=canonical.ifBlank {roomId}
            if(!ignoreWrites) {if(following)follows[id]=HuyaFollow(id,"主播","标题","",true,"500") else follows.remove(id)}
            return id
        }
        override fun createQrLogin()=error("unused")
        override fun pollQrLogin(qrId:String)=error("unused")
        override fun cancelRequests(){};override fun logout(){};override fun close(){}
    }
    private class Rig {
        val ctx=RuntimeEnvironment.getApplication()
        val local=RoomStore(ctx).apply {rooms().forEach {remove(it.id)}}
        val cloud=CloudFavorites(ctx).apply {clear()}
        val changes=FavoriteChanges(ctx)
        val api=Fake()
        val sync=FavoritesSynchronizer(api,local,cloud,changes)
        fun add(id:String) {local.add(id,"主播");changes.enqueue("100",SavedRoom(id,"主播"),true)}
        fun run(owner:String="100") {sync.commit(sync.load(owner))}
        fun visible()=changes.visible(cloud.owner(),cloud.rooms()+local.rooms()).map {it.id}
    }
    @Test fun localAdditionIsPushedAndLaterPhoneUnfollowRemovesLinkedLocalCopy() {
        val r=Rig();r.add("13579");r.run()
        assertEquals(listOf("13579" to true),r.api.writes);assertTrue(r.changes.pending("100").isEmpty())
        r.api.follows.clear();r.run()
        assertTrue(r.local.rooms().isEmpty());assertTrue(r.visible().isEmpty())
    }
    @Test fun localOnlyDeletionIsNotRestoredByTheNextCloudSnapshot() {
        val r=Rig();r.api.follows["13579"]=HuyaFollow("13579","主播","","",true,"500");r.run()
        r.local.remove("13579");r.changes.hide("100","13579")
        r.run();assertTrue(r.visible().isEmpty());assertTrue(r.api.writes.isEmpty())
        assertEquals(setOf("13579"),FavoriteChanges(r.ctx).hidden("100"))
    }
    @Test fun failedRemoteRemovalPersistsAndDoesNotReappearBeforeRetry() {
        val r=Rig();r.add("13579");r.run();r.local.remove("13579");r.changes.hide("100","13579")
        r.changes.enqueue("100",SavedRoom("13579","主播"),false);r.api.fail=true;r.run()
        assertTrue(r.visible().isEmpty());assertEquals(1,FavoriteChanges(r.ctx).pending("100").size)
        r.api.fail=false;r.run();assertTrue(r.changes.pending("100").isEmpty());assertTrue(r.api.follows.isEmpty())
    }
    @Test fun olderSuccessfulWriteCannotEraseNewerOppositeIntent() {
        val r=Rig();r.add("13579");val old=r.sync.load("100")
        r.changes.enqueue("100",SavedRoom("13579","主播"),false);r.changes.hide("100","13579");r.local.remove("13579")
        r.sync.commit(old)
        assertEquals(false,r.changes.pending("100").single().following);assertTrue(r.visible().isEmpty())
        r.run();assertTrue(r.api.follows.isEmpty())
    }
    @Test fun pendingChangesNeverReplayIntoAnotherAccount() {
        val r=Rig();r.add("13579");r.api.uid="200";r.run("200")
        assertTrue(r.api.writes.isEmpty());assertEquals(1,r.changes.pending("100").size)
    }
    @Test fun automaticPullDoesNotUploadLegacyLocalButExplicitMergeDoes() {
        val r=Rig();r.local.add("13579","旧本地");r.run();assertTrue(r.api.writes.isEmpty())
        r.changes.enqueueLocal("100",r.local.rooms());r.run();assertEquals(listOf("13579" to true),r.api.writes)
    }
    @Test fun explicitlyPrivateLocalFavoriteIsExcludedFromUpload() {
        val r=Rig();r.local.add("13579","仅本机");r.changes.setPrivate("100","13579",true)
        r.changes.enqueueLocal("100",r.local.rooms());r.run();assertTrue(r.api.writes.isEmpty());assertEquals(listOf("13579"),r.visible())
    }
    @Test fun manualMergeDoesNotResurrectAPhoneUnfollow() {
        val r=Rig();r.add("13579");r.run();r.api.follows.clear()
        r.changes.enqueueLocal("100",r.local.rooms());r.run()
        assertTrue(r.visible().isEmpty());assertEquals(listOf("13579" to true),r.api.writes)
    }
    @Test fun successfulRpcWithoutReadbackConfirmationKeepsTheChangePending() {
        val r=Rig();r.add("13579");r.api.ignoreWrites=true;r.run()
        assertEquals(1,r.changes.pending("100").size);assertTrue(r.changes.linked("100").isEmpty())
    }
    @Test fun localDeletionDuringAliasFollowAlsoHidesTheCanonicalRoom() {
        val r=Rig();r.api.canonical="13579";r.add("room_alias")
        val result=r.sync.load("100") // The request finished, but its UI result has not been applied.
        r.local.remove("room_alias");r.changes.hide("100","room_alias");r.changes.cancelAddition("100","room_alias")
        r.sync.commit(result);assertTrue(r.visible().isEmpty());assertEquals(1,r.api.follows.size)
        r.run();assertTrue(r.visible().isEmpty())
    }
    @Test fun remoteRemovalCanBeReversedFromThePhone() {
        val r=Rig();r.add("13579");r.run();r.local.remove("13579")
        r.changes.enqueue("100",SavedRoom("13579","主播"),false);r.run()
        assertTrue(r.visible().isEmpty())
        r.api.follows["13579"]=HuyaFollow("13579","主播","","",true,"500");r.run()
        assertEquals(listOf("13579"),r.visible())
    }
    @Test fun unresolvedAliasUnfollowMustResolveBeforeAcknowledgingANumericSnapshot() {
        val r=Rig();r.api.canonical="13579";r.api.follows["13579"]=HuyaFollow("13579","主播","","",true,"500")
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),false);r.run()
        assertTrue("An unresolved alias is not proof that its canonical room was unfollowed",r.api.follows.isEmpty())
        assertTrue(r.visible().isEmpty());assertTrue(r.changes.pending("100").isEmpty())
    }
    @Test fun failedAliasResolutionKeepsUnfollowPendingAndTheLocalAliasHidden() {
        val r=Rig();r.api.canonical="13579";r.api.fail=true;r.local.add("room_alias","主播")
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),false);r.run()
        assertEquals(1,FavoriteChanges(r.ctx).pending("100").size);assertTrue(r.visible().isEmpty())
        r.api.fail=false;r.run();assertTrue(r.changes.pending("100").isEmpty())
    }
    @Test fun resolvingAnOlderAliasFollowCannotReplayAfterTheNewerCanonicalUnfollow() {
        val r=Rig();r.api.canonical="13579";r.api.follows["13579"]=HuyaFollow("13579","主播","","",true,"500")
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),true)
        r.changes.enqueue("100",SavedRoom("13579","主播"),false)
        val other=r.changes.enqueue("200",SavedRoom("room_alias","主播"),true)
        r.run();r.run()
        assertTrue("Retry must preserve the newer explicit unfollow",r.api.follows.isEmpty())
        assertTrue(r.changes.pending("100").isEmpty())
        assertEquals(listOf(other),FavoriteChanges(r.ctx).pending("200"))
    }
    @Test fun resolvingAnOlderAliasUnfollowCannotReplayAfterTheNewerCanonicalFollow() {
        val r=Rig();r.api.canonical="13579"
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),false)
        r.changes.enqueue("100",SavedRoom("13579","主播"),true)
        r.run();r.run()
        assertEquals(setOf("13579"),r.api.follows.keys)
        assertTrue(r.changes.pending("100").isEmpty())
    }
    @Test fun knownAliasesShareOneLatestIntentAndAnOlderResponseCannotAcknowledgeIt() {
        val r=Rig();r.api.canonical="13579";r.changes.rememberCanonical("100","room_alias","13579")
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),true);val old=r.sync.load("100")
        val latest=r.changes.enqueue("100",SavedRoom("13579","主播"),false)
        r.sync.commit(old)
        assertEquals(listOf(latest),r.changes.pending("100"))
        r.run();assertTrue(r.api.follows.isEmpty());assertTrue(r.changes.pending("100").isEmpty())
    }
    @Test fun aliasChainsResolveToOneTargetAndCannotBeTurnedIntoCycles() {
        val r=Rig();r.changes.rememberCanonical("100","first_alias","second_alias")
        r.changes.rememberCanonical("100","second_alias","13579")
        r.changes.rememberCanonical("100","13579","first_alias")
        assertEquals("13579",FavoriteChanges(r.ctx).canonical("100","first_alias"))
        assertEquals("13579",r.changes.canonical("100","13579"))
    }
    @Test fun manualMergeOfAKnownAliasCannotReplaceAPendingCanonicalUnfollow() {
        val r=Rig();r.api.canonical="13579";r.local.add("room_alias","主播")
        r.changes.rememberCanonical("100","room_alias","13579")
        r.changes.enqueue("100",SavedRoom("13579","主播"),false)
        r.changes.enqueueLocal("100",r.local.rooms());r.run();r.run()
        assertTrue("Merging local aliases must preserve explicit pending removal",r.api.follows.isEmpty())
        assertTrue(r.changes.pending("100").isEmpty())
    }
    @Test fun repeatedExplicitAliasFollowRemainsNewerThanAnUnresolvedCanonicalUnfollow() {
        val r=Rig();r.api.canonical="13579"
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),true)
        r.changes.enqueue("100",SavedRoom("13579","主播"),false)
        r.changes.enqueue("100",SavedRoom("room_alias","主播"),true)
        r.run();r.run()
        assertEquals("The last explicit follow must win after resolving aliases",setOf("13579"),r.api.follows.keys)
        assertTrue(r.changes.pending("100").isEmpty())
    }
}
