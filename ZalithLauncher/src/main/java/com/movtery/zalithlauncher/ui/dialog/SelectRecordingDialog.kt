package com.movtery.zalithlauncher.ui.dialog

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.feature.record.ScreenRecorder
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileItemBean
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileRecyclerViewCreator

class SelectRecordingDialog(
    context: Context,
    private val listener: Listener
) : AbstractSelectDialog(context) {

    override fun initDialog(recyclerView: RecyclerView) {
        setTitleText(R.string.record_start)

        val options = listOf(30, 60).flatMap { fps -> ScreenRecorder.QUALITIES.map { fps to it } }
        val icon = ContextCompat.getDrawable(context, R.drawable.ic_setting_video)
        val items = options.map { (fps, quality) -> FileItemBean("$fps FPS - ${quality.label}", icon) }

        FileRecyclerViewCreator(
            context,
            recyclerView,
            { position: Int, _: FileItemBean ->
                val (fps, quality) = options[position]
                listener.onSelected(fps, quality)
                dismiss()
            },
            null,
            items.toMutableList()
        )
    }

    fun interface Listener {
        fun onSelected(fps: Int, quality: ScreenRecorder.Quality)
    }
}
