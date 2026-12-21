package com.siliconlabs.bledemo.features.demo.matter_demo.utils

import androidx.fragment.app.Fragment
import com.siliconlabs.bledemo.features.demo.matter_demo.activities.MatterDemoActivity

/**
 * If the live Activity Log overlay is showing, closes it and consumes the back event.
 * Use at the start of every Matter device fragment [OnBackPressedCallback] so system back
 * does not [FragmentManager.popBackStack] the log while demo content stays hidden.
 */
fun Fragment.consumeMatterActivityLogBack(): Boolean {
    return (activity as? MatterDemoActivity)?.consumeActivityLogBack() == true
}
