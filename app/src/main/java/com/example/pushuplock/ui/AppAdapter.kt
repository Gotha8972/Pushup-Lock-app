package com.example.pushuplock.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.pushuplock.R
import com.example.pushuplock.data.AppInfo

class AppAdapter(private val appList: List<AppInfo>) : RecyclerView.Adapter<AppAdapter.AppViewHolder>() {

    inner class AppViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val imgIcon: ImageView = itemView.findViewById(R.id.img_app_icon)
        val tvName: TextView = itemView.findViewById(R.id.tv_app_name)
        val cbSelected: CheckBox = itemView.findViewById(R.id.cb_app_selected)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_app_selection, parent, false)
        return AppViewHolder(view)
    }

    override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
        val app = appList[position]
        holder.tvName.text = app.name
        holder.imgIcon.setImageDrawable(app.icon)
        
        // Remove listener to prevent recycling issues
        holder.cbSelected.setOnCheckedChangeListener(null)
        holder.cbSelected.isChecked = app.isSelected
        
        holder.cbSelected.setOnCheckedChangeListener { _, isChecked ->
            app.isSelected = isChecked
        }
    }

    override fun getItemCount(): Int = appList.size
}
