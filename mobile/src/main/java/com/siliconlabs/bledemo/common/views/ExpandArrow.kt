package com.siliconlabs.bledemo.common.views

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.siliconlabs.bledemo.R

class ExpandArrow
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = R.attr.materialButtonStyle,
    ) : MaterialButton(context, attrs, defStyleAttr) {
        init {
            backgroundTintList =
                ColorStateList.valueOf(
                    ContextCompat.getColor(context, android.R.color.transparent),
                )
            iconTint =
                ColorStateList.valueOf(
                    ContextCompat.getColor(context, R.color.grey),
                )
            setIconResource(R.drawable.ic_arrow_down_on)
        }

        fun setState(shouldShowDetails: Boolean) {
            setIconResource(
                if (shouldShowDetails) {
                    R.drawable.ic_arrow_up_on
                } else {
                    R.drawable.ic_arrow_down_on
                },
            )
        }
    }
