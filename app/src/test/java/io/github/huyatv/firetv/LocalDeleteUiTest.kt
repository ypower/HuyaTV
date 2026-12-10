package io.github.huyatv.firetv

import android.view.View
import android.view.ViewGroup
import io.github.huyatv.firetv.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class) @Config(sdk=[28])
class LocalDeleteUiTest {
    private fun cards(view:View):List<CoverCard> = if(view is CoverCard)listOf(view)else if(view is ViewGroup)(0 until view.childCount).flatMap {cards(view.getChildAt(it))}else emptyList()
    @Test fun cloudOnlyRoomCanBeDeletedLocallyWithoutUnfollowingAndStaysDeletedOnResume() {
        val context=RuntimeEnvironment.getApplication()
        RoomStore(context).apply {rooms().forEach {remove(it.id)}}
        val cloud=CloudFavorites(context).apply {replace("100",listOf(SavedRoom("13579","主播")))}
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity=controller.get()
        cards(activity.window.decorView).single().performLongClick()
        val dialog=ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("从本机删除",dialog.listView.adapter.getItem(2))
        dialog.listView.performItemClick(null,2,2)
        assertTrue(cards(activity.window.decorView).isEmpty())
        assertEquals("13579",cloud.rooms().single().id)
        cloud.replace("100",listOf(SavedRoom("13579","仍关注")))
        controller.pause().resume()
        assertTrue(cards(activity.window.decorView).isEmpty())
        controller.pause().stop().destroy()
    }
}
