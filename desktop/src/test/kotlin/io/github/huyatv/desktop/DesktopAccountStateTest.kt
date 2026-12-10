package io.github.huyatv.desktop

import io.github.huyatv.firetv.data.*
import java.io.IOException
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class DesktopAccountStateTest {
    private class Rig {
        val dir=Files.createTempDirectory("huya-account-test")
        val local=FavoritesStore(dir.resolve("rooms.json"),false)
        val state=DesktopAccountState(dir.resolve("following.json"))
        val api=FakeDesktopAccountService()
        val sync=DesktopFavoritesSynchronizer(api,local,state)
        fun add(id:String) {local.upsert(RoomBookmark(id,"主播"));state.enqueue("100",RoomBookmark(id,"主播"),true)}
        fun pull(owner:String="100") {sync.commit(sync.load(owner))}
        fun visible()=state.visible("100",local.rooms()).map {it.id}
    }
    @Test fun confirmedFollowLinksLocalCopyAndPhoneUnfollowCannotBeResurrectedByMerge() {
        val r=Rig();r.add("13579");r.pull()
        assertTrue(r.state.pending("100").isEmpty())
        r.api.follows.clear();r.state.enqueueLocal("100",r.local.rooms());r.pull()
        assertTrue(r.local.rooms().isEmpty());assertTrue(r.visible().isEmpty())
        assertEquals(listOf("13579" to true),r.api.writes)
    }
    @Test fun localAliasDeletionDuringNetworkWriteHidesCanonicalRoomAfterRestart() {
        val r=Rig();r.api.canonical="13579";r.add("room_alias")
        val response=r.sync.load("100")
        r.local.remove("room_alias");r.state.hide("100","room_alias");r.state.cancelAddition("100","room_alias")
        r.sync.commit(response)
        assertTrue(r.visible().isEmpty())
        assertTrue(DesktopAccountState(r.dir.resolve("following.json")).visible("100",r.local.rooms()).isEmpty())
        r.state.clearHidden("100");assertEquals(listOf("13579"),r.visible())
    }
    @Test fun successfulRpcNeedsReadbackAndOppositeNewerRevisionSurvivesAnOldResponse() {
        val r=Rig();r.add("13579");r.api.ignoreWrites=true;r.pull()
        assertEquals(1,r.state.pending("100").size)
        r.api.ignoreWrites=false;val old=r.sync.load("100")
        r.state.enqueue("100",RoomBookmark("13579"),false);r.local.remove("13579")
        r.sync.commit(old)
        assertFalse(r.state.pending("100").single().following);assertTrue(r.visible().isEmpty())
        r.pull();assertTrue(r.state.pending("100").isEmpty());assertTrue(r.api.follows.isEmpty())
    }
    @Test fun failedIntentIsDurableAndNeverReplaysIntoAnotherAccount() {
        val r=Rig();r.add("13579");r.api.failWrites=true;r.pull()
        assertEquals(1,DesktopAccountState(r.dir.resolve("following.json")).pending("100").size)
        r.api.uid="200";r.pull("200")
        assertTrue(r.api.writes.isEmpty());assertTrue(r.state.visible("200",emptyList()).isEmpty())
        assertEquals(1,r.state.pending("100").size)
    }
    @Test fun automaticPullKeepsLegacyLocalPrivateAndManualMergeUploadsOnlyEligibleRooms() {
        val r=Rig();r.local.upsert(RoomBookmark("13579","旧收藏"));r.local.upsert(RoomBookmark("24680","仅本机"))
        r.state.setPrivate("local","24680",true);r.pull();assertTrue(r.api.writes.isEmpty())
        r.state.enqueueLocal("100",r.local.rooms());r.pull()
        assertEquals(listOf("13579" to true),r.api.writes)
        assertEquals(listOf("13579","24680"),r.visible())
    }
    @Test fun remoteUnfollowAcknowledgesOnlyItsAccountAndPhoneCanFollowAgain() {
        val r=Rig();r.add("13579");r.pull();r.local.remove("13579")
        r.state.enqueue("100",RoomBookmark("13579"),false);r.pull()
        assertTrue(r.visible().isEmpty())
        r.api.follows["13579"]=fakeFollow("13579");r.pull()
        assertEquals(listOf("13579"),r.visible())
    }
    @Test fun unresolvedAliasUnfollowMustResolveBeforeAcknowledgingANumericSnapshot() {
        val r=Rig();r.api.canonical="13579";r.api.follows["13579"]=fakeFollow("13579")
        r.state.enqueue("100",RoomBookmark("room_alias","主播"),false);r.pull()
        assertTrue("An unresolved alias is not proof that the account has unfollowed its canonical room",r.api.follows.isEmpty())
        assertTrue(r.visible().isEmpty());assertTrue(r.state.pending("100").isEmpty())
    }
    @Test fun failedAliasResolutionKeepsTheUnfollowPendingAndTheLocalAliasHidden() {
        val r=Rig();r.api.canonical="13579";r.api.failWrites=true;r.local.upsert(RoomBookmark("room_alias","主播"))
        r.state.enqueue("100",RoomBookmark("room_alias","主播"),false);r.pull()
        assertEquals(1,DesktopAccountState(r.dir.resolve("following.json")).pending("100").size)
        assertTrue(r.visible().isEmpty())
        r.api.failWrites=false;r.pull();assertTrue(r.state.pending("100").isEmpty())
    }
    @Test fun resolvingAnOlderAliasFollowCannotReplayAfterTheNewerCanonicalUnfollow() {
        val r=Rig();r.api.canonical="13579";r.api.follows["13579"]=fakeFollow("13579")
        r.state.enqueue("100",RoomBookmark("room_alias"),true)
        r.state.enqueue("100",RoomBookmark("13579"),false)
        val other=r.state.enqueue("200",RoomBookmark("room_alias"),true)
        r.pull();r.pull()
        assertTrue("Retry must preserve the newer explicit unfollow",r.api.follows.isEmpty())
        assertTrue(r.state.pending("100").isEmpty())
        assertEquals(listOf(other),DesktopAccountState(r.dir.resolve("following.json")).pending("200"))
    }
    @Test fun resolvingAnOlderAliasUnfollowCannotReplayAfterTheNewerCanonicalFollow() {
        val r=Rig();r.api.canonical="13579"
        r.state.enqueue("100",RoomBookmark("room_alias"),false)
        r.state.enqueue("100",RoomBookmark("13579"),true)
        r.pull();r.pull()
        assertEquals(setOf("13579"),r.api.follows.keys)
        assertTrue(r.state.pending("100").isEmpty())
    }
    @Test fun knownAliasesShareOneLatestIntentAndAnOlderResponseCannotAcknowledgeIt() {
        val r=Rig();r.api.canonical="13579";r.state.rememberCanonical("100","room_alias","13579")
        r.state.enqueue("100",RoomBookmark("room_alias"),true);val old=r.sync.load("100")
        val latest=r.state.enqueue("100",RoomBookmark("13579"),false)
        r.sync.commit(old)
        assertEquals(listOf(latest),r.state.pending("100"))
        r.pull();assertTrue(r.api.follows.isEmpty());assertTrue(r.state.pending("100").isEmpty())
    }
    @Test fun repeatedExplicitAliasFollowRemainsNewerThanAnUnresolvedCanonicalUnfollow() {
        val r=Rig();r.api.canonical="13579"
        r.state.enqueue("100",RoomBookmark("room_alias"),true)
        r.state.enqueue("100",RoomBookmark("13579"),false)
        r.state.enqueue("100",RoomBookmark("room_alias"),true)
        r.pull();r.pull()
        assertEquals("The last explicit follow must win after resolving aliases",setOf("13579"),r.api.follows.keys)
        assertTrue(r.state.pending("100").isEmpty())
    }
    @Test fun corruptFollowingStatePreservesEvidenceAndLocalRoomsThenAllowsNewDurableChanges() {
        val dir=Files.createTempDirectory("huya-corrupt-following");val file=dir.resolve("following.json")
        val damaged="{broken-following-state";Files.writeString(file,damaged)
        val state=DesktopAccountState(file)
        assertEquals(listOf("13579"),state.visible("local",listOf(RoomBookmark("13579","本机收藏"))).map {it.id})
        assertTrue(Files.list(dir).use {paths->paths.filter {it!=file}.anyMatch {Files.readString(it)==damaged}})
        state.enqueue("100",RoomBookmark("24680","新收藏"),true)
        assertEquals("24680",DesktopAccountState(file).pending("100").single().room.id)
    }
}

internal fun fakeFollow(id:String)=HuyaFollow(id,"主播","直播标题","",true,"500")
internal class FakeDesktopAccountService:AccountService {
    var uid="100";var canonical="";var failWrites=false;var ignoreWrites=false
    val follows=linkedMapOf<String,HuyaFollow>()
    val writes=mutableListOf<Pair<String,Boolean>>()
    override fun checkAccount()=HuyaAccount(uid,"真实昵称")
    override fun fetchFollowing()=follows.values.toList()
    override fun setFollowing(roomId:String,following:Boolean,expectedAccountUid:String):String {
        check(uid==expectedAccountUid)
        if(failWrites)throw IOException("offline")
        writes+=roomId to following
        val id=canonical.ifBlank {roomId}
        if(!ignoreWrites) {if(following)follows[id]=fakeFollow(id) else follows.remove(id)}
        return id
    }
    override fun createQrLogin()=HuyaQrChallenge("test-qr",byteArrayOf())
    override fun pollQrLogin(qrId:String)=HuyaQrPoll(2,"登录成功",HuyaAccount(uid,"真实昵称"))
    override fun logout(){};override fun cancelRequests(){};override fun close(){}
}
