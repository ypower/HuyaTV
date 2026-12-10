package io.github.huyatv.firetv

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import io.github.huyatv.firetv.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[28],qualifiers="w960dp-h540dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HomeLayoutTest {
    @Test fun playerControlsAndDanmakuFitTheTvViewportWithDefaultOff() {
        val context=RuntimeEnvironment.getApplication()
        val intent=android.content.Intent(context,PlayerActivity::class.java).putExtra("room","13579")
        val controller=Robolectric.buildActivity(PlayerActivity::class.java,intent).create()
        val activity=controller.get()
        val root=activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        root.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(540,View.MeasureSpec.EXACTLY));root.layout(0,0,960,540)
        val button=activity.findViewById<android.widget.Button>(R.id.danmaku_button)
        val position=IntArray(2);button.getLocationInWindow(position)
        assertEquals("弹幕：关",button.text.toString());assertTrue(position[0]+button.width<=960)
        val overlay=activity.findViewById<DanmakuOverlay>(R.id.danmaku_overlay)
        assertEquals(View.GONE,overlay.visibility)
        // Render a clearly labelled layout sample, using the real Android Canvas overlay.
        button.text="弹幕：示例"
        activity.findViewById<View>(R.id.playback_status).parent.let {(it as View).visibility=View.GONE}
        overlay.visibility=View.VISIBLE
        root.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(540,View.MeasureSpec.EXACTLY));root.layout(0,0,960,540)
        overlay.running=true;overlay.configure(io.github.huyatv.firetv.core.DanmakuDensity.RICH,io.github.huyatv.firetv.core.DanmakuArea.BOTTOM)
        overlay.offer(io.github.huyatv.firetv.core.DanmakuMessage("弹幕位置示例 · 底部"))
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(1500))
        val bitmap=Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        File("build/tv-danmaku-test5.png").outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        controller.destroy()
    }
    @Test fun firstPosterRowFitsTvViewportAndManualSyncStaysVisible() {
        val context=RuntimeEnvironment.getApplication()
        CloudFavorites(context).clear()
        val store=RoomStore(context)
        store.rooms().forEach {store.remove(it.id)}
        listOf("485503" to "彡彡九户外","13579" to "小飒电竞丶董小飒","29385237" to "乐一解说").forEach {store.add(it.first,it.second)}
        val controller=Robolectric.buildActivity(MainActivity::class.java).create()
        val activity=controller.get()
        MainActivity::class.java.getDeclaredMethod("cancelLoad").apply {isAccessible=true}.invoke(activity)
        val scroll=activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ScrollView
        fun cards(root:View):List<CoverCard> = if(root is CoverCard)listOf(root) else if(root is ViewGroup)(0 until root.childCount).flatMap {cards(root.getChildAt(it))} else emptyList()
        val rows=cards(scroll)
        val labels=listOf("乐一解说","小飒电竞丶董小飒","彡彡九户外")
        val details=listOf("［直播］单局限时赛｜斯诺克 台球","董导 主打一个陪伴","户外直播")
        rows.forEachIndexed {i,card ->
            card.update(labels[i],details[i],if(i==0)"轮播中" else "直播中")
            File("../../huya-research/home4covers/${listOf("29385237","13579","485503")[i]}.jpg").takeIf {it.isFile}?.let {file->
                card.image.setImageBitmap(BitmapFactory.decodeFile(file.absolutePath));card.image.scaleType=android.widget.ImageView.ScaleType.CENTER_CROP
            }
        }
        scroll.measure(View.MeasureSpec.makeMeasureSpec(960,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(540,View.MeasureSpec.EXACTLY))
        scroll.layout(0,0,960,540)
        assertEquals(3,rows.size)
        val position=IntArray(2);rows[0].getLocationInWindow(position)
        assertTrue("First TV poster row must be fully visible",position[1]+rows[0].height<=540)
        assertEquals(View.VISIBLE,activity.findViewById<View>(R.id.sync_favorites).visibility)
        val bitmap=Bitmap.createBitmap(960,540,Bitmap.Config.ARGB_8888)
        scroll.draw(Canvas(bitmap))
        val output=File("build/tv-home-test4.png").apply {parentFile.mkdirs()}
        output.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        println("TV_HOME_RENDER=${output.absolutePath}")
        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
