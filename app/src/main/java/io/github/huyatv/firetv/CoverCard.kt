package io.github.huyatv.firetv

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.*

/** One focus target per card keeps the three-column grid predictable with a TV remote. */
class CoverCard(context:Context,title:String,detail:String,action:()->Unit):LinearLayout(context) {
    val image=ImageView(context).apply { scaleType=ImageView.ScaleType.CENTER_INSIDE; setBackgroundColor(Color.rgb(23,38,64)); setImageResource(R.mipmap.ic_launcher) }
    private val heading=TvUi.label(context,title,19f).apply { maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END; setTypeface(typeface,Typeface.BOLD) }
    private val subtitle=TvUi.label(context,detail,13f).apply { maxLines=1; ellipsize=android.text.TextUtils.TruncateAt.END; setTextColor(Color.rgb(157,176,201)) }
    private val badge=TvUi.label(context,"",11f).apply { setTextColor(Color.WHITE); setPadding(d(9),d(4),d(9),d(4)); background=TvUi.rounded(context,0xd9101b30.toInt()); visibility=View.GONE }
    private fun d(n:Int)=TvUi.dp(context,n)
    init {
        orientation=VERTICAL; isFocusable=true; isClickable=true; clipToOutline=true
        background=frame(false); setPadding(d(3),d(3),d(3),d(3))
        val picture=object:FrameLayout(context) {
            override fun onMeasure(w:Int,h:Int) { super.onMeasure(w,View.MeasureSpec.makeMeasureSpec((View.MeasureSpec.getSize(w)*9/16),View.MeasureSpec.EXACTLY)) }
        }
        picture.addView(image,FrameLayout.LayoutParams(-1,-1))
        picture.addView(badge,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.START).apply { leftMargin=d(10);topMargin=d(10) })
        addView(picture,LayoutParams(-1,-2))
        val copy=TvUi.column(context).apply { setPadding(d(13),d(10),d(13),d(12)) }
        copy.addView(heading); copy.addView(subtitle); addView(copy,LayoutParams(-1,-2))
        setOnFocusChangeListener { _,focused -> background=frame(focused); elevation=if(focused) d(6).toFloat() else 0f }
        setOnClickListener { action() }; contentDescription="$title，$detail"
    }
    private fun frame(focused:Boolean)=GradientDrawable().apply { setColor(if(focused) Color.rgb(35,48,71) else Color.rgb(18,29,48));cornerRadius=d(13).toFloat();setStroke(d(3),if(focused) Color.rgb(255,180,84) else Color.TRANSPARENT) }
    fun update(title:String,detail:String,state:String="") { heading.text=title;subtitle.text=detail;badge.text=state;badge.visibility=if(state.isBlank()) View.GONE else View.VISIBLE;contentDescription="$title，$detail，$state" }
}
