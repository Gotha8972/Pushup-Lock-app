package com.example.pushuplock.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.pushuplock.R
import com.example.pushuplock.data.AppInfo
import com.example.pushuplock.data.SharedPreferencesManager

class AppAdapter(
    private var appList: List<AppInfo> = emptyList(),
    private var mode: Mode = Mode.BLOCKED,
    private val onSelectionChanged: () -> Unit = {}
) : RecyclerView.Adapter<AppAdapter.AppViewHolder>() {

    enum class Mode {
        BLOCKED,
        ALWAYS_ALLOWED
    }

    inner class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val imgIcon: ImageView = itemView.findViewById(R.id.img_app_icon)
        val tvName: TextView = itemView.findViewById(R.id.tv_app_name)
        val tvSubtitle: TextView = itemView.findViewById(R.id.tv_app_subtitle)
        val cbSelected: CompoundButton = itemView.findViewById(R.id.cb_app_selected)
    }

    fun update(items: List<AppInfo>, newMode: Mode) {
        appList = items
        mode = newMode
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_app_selection, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        val app = appList[position]
        val context = holder.itemView.context
        holder.tvName.text = app.name
        holder.imgIcon.setImageDrawable(app.icon)

        holder.cbSelected.setOnCheckedChangeListener(null)

        when (mode) {
            Mode.BLOCKED -> {
                if (app.isAlwaysAllowed) {
                    holder.cbSelected.isEnabled = false
                    holder.cbSelected.isChecked = false
                    holder.tvSubtitle.visibility = View.VISIBLE
                    holder.tvSubtitle.text = "Always allowed (takes precedence)"
                    holder.tvSubtitle.setTextColor(
                        ContextCompat.getColor(context, R.color.status_active_text)
                    )
                } else {
                    holder.cbSelected.isEnabled = true
                    holder.cbSelected.isChecked = app.isBlocked
                    holder.tvSubtitle.visibility = View.GONE
                }

                holder.cbSelected.setOnCheckedChangeListener { _, isChecked ->
                    if (!app.isAlwaysAllowed) {
                        app.isBlocked = isChecked
                        onSelectionChanged()
                    }
                }
            }
            Mode.ALWAYS_ALLOWED -> {
                holder.cbSelected.isEnabled = true
                holder.cbSelected.isChecked = app.isAlwaysAllowed

                if (app.packageName == SharedPreferencesManager.GOOGLE_PAY_INDIA_PACKAGE) {
                    holder.tvSubtitle.visibility = View.VISIBLE
                    holder.tvSubtitle.text = "Default payment exclusion"
                    holder.tvSubtitle.setTextColor(
                        ContextCompat.getColor(context, R.color.status_active_text)
                    )
                } else if (app.isBlocked && !app.isAlwaysAllowed) {
                    holder.tvSubtitle.visibility = View.VISIBLE
                    holder.tvSubtitle.text = "Currently blocked — enabling overrides blocking"
                    holder.tvSubtitle.setTextColor(
                        ContextCompat.getColor(context, R.color.status_warning_text)
                    )
                } else {
                    holder.tvSubtitle.visibility = View.GONE
                }

                holder.cbSelected.setOnCheckedChangeListener { _, isChecked ->
                    app.isAlwaysAllowed = isChecked
                    if (isChecked) {
                        app.isBlocked = false
                    }
                    onSelectionChanged()
                }
            }
        }

        holder.itemView.setOnClickListener {
            if (holder.cbSelected.isEnabled) {
                holder.cbSelected.isChecked = !holder.cbSelected.isChecked
            }
        }
    }

    override fun getItemCount(): Int = appList.size
}
