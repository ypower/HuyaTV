package io.github.huyatv.firetv.data

import java.io.IOException
import java.io.InterruptedIOException

data class FavoriteAttempt(val change:FavoriteChange,val canonicalRoomId:String,val targetConfirmed:Boolean=true)
data class FavoriteSyncResult(val owner:String,val follows:List<HuyaFollow>,val attempts:List<FavoriteAttempt>,val writeErrors:Int)

class FavoritesSynchronizer(private val client:AccountService,private val local:RoomStore,private val cloud:CloudFavorites,private val changes:FavoriteChanges) {
    /** Network phase only. A stale activity cannot commit this result after logout/account switch. */
    fun load(owner:String,cancelled:()->Boolean={false}):FavoriteSyncResult {
        fun active() {if(cancelled() || Thread.currentThread().isInterrupted)throw InterruptedIOException("收藏同步已取消")}
        active()
        if(client.checkAccount()?.uid!=owner)throw IOException("账号已变化，请重新同步收藏")
        val original=client.fetchFollowing();val present=original.map {it.roomId}.toSet()
        val attempts=mutableListOf<FavoriteAttempt>();var errors=0;var wrote=false
        for(change in changes.pending(owner)) {
            active();if(!changes.isCurrent(change))continue
            var canonical=changes.canonical(owner,change.room.id);var targetConfirmed=true
            try {
                // An unresolved alias absent from a numeric snapshot does not prove unfollowing.
                if(!change.following || (canonical in present)!=change.following) {
                    canonical=client.setFollowing(canonical,change.following,owner);wrote=true
                }
            } catch(error:Exception) {if(error is InterruptedIOException)throw error;errors++;wrote=true;targetConfirmed=false}
            attempts+=FavoriteAttempt(change,canonical,targetConfirmed)
        }
        active()
        if(client.checkAccount()?.uid!=owner)throw IOException("账号已变化，请重新同步收藏")
        val current=if(wrote)client.fetchFollowing()else original
        active()
        return FavoriteSyncResult(owner,current,attempts,errors)
    }
    /** Called on the UI thread only after the caller validates its generation token. */
    fun commit(result:FavoriteSyncResult) {
        val remote=result.follows.associateBy {it.roomId}
        for(attempt in result.attempts) {
            val action=attempt.change;val id=attempt.canonicalRoomId
            changes.rememberCanonical(result.owner,action.room.id,id)
            if(!attempt.targetConfirmed || remote.containsKey(id)!=action.following || !changes.acknowledge(action))continue
            if(action.following) {
                if(local.rooms().any {it.id==action.room.id || it.id==id}) {
                    if(action.room.id!=id) {local.remove(action.room.id);local.add(id,remote[id]?.nickname?.ifBlank {action.room.name} ?: action.room.name)}
                    changes.link(result.owner,id,true)
                }
            } else changes.link(result.owner,id,false)
        }
        val pendingAdd=changes.pending(result.owner).filter {it.following}.map {it.room.id}.toSet()
        changes.linked(result.owner).filterNot {it in remote || it in pendingAdd || changes.isPrivate(result.owner,it)}.forEach {id->
            local.remove(id);changes.link(result.owner,id,false)
        }
        cloud.replace(result.owner,result.follows.map {SavedRoom(it.roomId,it.nickname.ifBlank {it.title}.ifBlank {it.roomId})})
    }
}
