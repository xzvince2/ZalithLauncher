package com.movtery.zalithlauncher.ui.dialog

import android.content.Context
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileItemBean
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileRecyclerViewCreator

/** A list of choices in the launcher's own popup style */
class SelectOptionDialog(
    context: Context,
    private val title: Int,
    private val options: Array<CharSequence>,
    private val listener: Listener
) : AbstractSelectDialog(context) {

    override fun initDialog(recyclerView: RecyclerView) {
        setTitleText(title)

        val icon = ContextCompat.getDrawable(context, R.drawable.ic_setting_launcher)
        val items = options.map { FileItemBean(it.toString(), icon) }

        FileRecyclerViewCreator(
            context,
            recyclerView,
            { position: Int, _: FileItemBean ->
                // Dismiss first: the choice may open another popup or close the app
                dismiss()
                listener.onSelected(position)
            },
            null,
            items.toMutableList()
        )
    }

    fun interface Listener {
        fun onSelected(position: Int)
    }
}
