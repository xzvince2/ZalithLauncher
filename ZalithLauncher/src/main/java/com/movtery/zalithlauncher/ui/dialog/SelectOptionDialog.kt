package com.movtery.zalithlauncher.ui.dialog

import android.content.Context
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.movtery.zalithlauncher.R
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileItemBean
import com.movtery.zalithlauncher.ui.subassembly.filelist.FileRecyclerViewCreator

/** A list of choices in the launcher's own popup style, optionally with an on/off setting below */
class SelectOptionDialog @JvmOverloads constructor(
    context: Context,
    private val title: Int,
    private val options: Array<CharSequence>,
    private val listener: Listener,
    private val switchText: Int? = null,
    private val switchChecked: Boolean = false,
    private val onSwitch: Toggle? = null
) : AbstractSelectDialog(context) {

    override fun initDialog(recyclerView: RecyclerView) {
        setTitleText(title)
        switchText?.let { text ->
            binding.optionSwitch.apply {
                setText(text)
                isChecked = switchChecked
                visibility = View.VISIBLE
                setOnCheckedChangeListener { _, checked -> onSwitch?.onToggle(checked) }
            }
        }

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

    fun interface Toggle {
        fun onToggle(checked: Boolean)
    }

    fun interface Listener {
        fun onSelected(position: Int)
    }
}
