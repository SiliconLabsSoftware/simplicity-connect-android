package com.siliconlabs.bledemo.features.demo.cbap.ui.adapters

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import androidx.viewpager.widget.ViewPager

// Custom ViewPager that disables swipe gestures for page switching
class NonSwipeViewPager : ViewPager {
    // Standard constructor
    constructor(context: Context) : super(context)

    // Constructor with XML attributes
    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs)

    // Prevent swiping to switch between pages
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        return false
    }

    // Prevent touch events from triggering page changes
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        return false
    }
}

