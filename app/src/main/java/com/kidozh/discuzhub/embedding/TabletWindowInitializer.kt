package com.kidozh.discuzhub.embedding

import android.content.Context
import androidx.startup.Initializer
import androidx.window.embedding.RuleController
import androidx.window.embedding.SplitController
import com.kidozh.discuzhub.R

class TabletWindowInitializer : Initializer<SplitController> {
    override fun create(context: Context): SplitController {
        RuleController.getInstance(context).setRules(RuleController.parseRules(context, R.xml.main_split_config))
        return SplitController.getInstance(context)
    }

    override fun dependencies(): List<Class<out Initializer<*>>> {
        return emptyList()
    }
}