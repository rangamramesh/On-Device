package com.ramesh.ondeviceai.data

import android.content.Context

/** Where the app expects the model file (see README: copy it there with adb). */
object ModelFiles {
    fun defaultModelPath(context: Context): String = "${context.filesDir.absolutePath}/llm/model.litertlm"
}
