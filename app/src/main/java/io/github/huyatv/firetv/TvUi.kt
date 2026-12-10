package io.github.huyatv.firetv

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object TvUi {
    val background=Color.rgb(11,16,32)
    fun dp(context:Context,value:Int)=(value*context.resources.displayMetrics.density).toInt()
    fun label(context:Context,value:String,size:Float=18f)=TextView(context).apply {
        text=value; textSize=size; setTextColor(Color.rgb(226,232,240)); setLineSpacing(dp(context,3).toFloat(),1f)
    }
    fun title(context:Context,value:String)=label(context,value,28f).apply { setTypeface(typeface,Typeface.BOLD); setPadding(0,0,0,dp(context,10)) }
    fun column(context:Context)=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    fun row(context:Context)=LinearLayout(context).apply { orientation=LinearLayout.HORIZONTAL; gravity=android.view.Gravity.CENTER_VERTICAL }
    fun rounded(context:Context,color:Int)=GradientDrawable().apply { setColor(color); cornerRadius=dp(context,10).toFloat() }
    fun button(context:Context,value:String,action:()->Unit)=Button(context).apply {
        text=value; textSize=15f; isAllCaps=false; isFocusable=true
        minHeight=dp(context,44); minimumHeight=dp(context,44)
        setPadding(dp(context,16),dp(context,8),dp(context,16),dp(context,8))
        background=StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused),rounded(context,Color.rgb(255,180,84)))
            addState(intArrayOf(android.R.attr.state_pressed),rounded(context,Color.rgb(255,180,84)))
            addState(intArrayOf(),rounded(context,Color.rgb(26,41,62)))
        }
        setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused),intArrayOf()),intArrayOf(Color.rgb(11,16,32),Color.WHITE)))
        setOnClickListener { action() }
        layoutParams=LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT,LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd=dp(context,8); topMargin=dp(context,6); bottomMargin=dp(context,6) }
    }
    fun spacer(context:Context,height:Int)=View(context).apply { layoutParams=LinearLayout.LayoutParams(1,dp(context,height)) }
}
