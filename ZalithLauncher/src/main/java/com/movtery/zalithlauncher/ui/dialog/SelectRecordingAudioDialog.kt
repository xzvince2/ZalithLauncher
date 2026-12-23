package com.movtery.zalithlauncher.ui.dialog

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileItemBean
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileRecyclerViewCreator

class SelectRecordingAudioDialog(
    context: Context,
    private val listener: Listener
) : AbstractSelectDialog(context) {

    override fun initDialog(recyclerView: RecyclerView) {
        setTitleText(R.string.record_audio_title)

        val icon = ContextCompat.getDrawable(context, R.drawable.ic_setting_video)
        val items = mutableListOf(
            FileItemBean(context.getString(R.string.record_audio_internal), icon),
            FileItemBean(context.getString(R.string.record_audio_mic), icon)
        )

        FileRecyclerViewCreator(
            context,
            recyclerView,
            { position: Int, _: FileItemBean ->
                listener.onSelected(position == 1)
                dismiss()
            },
            null,
            items
        )
    }

    fun interface Listener {
        fun onSelected(withMic: Boolean)
    }
}
