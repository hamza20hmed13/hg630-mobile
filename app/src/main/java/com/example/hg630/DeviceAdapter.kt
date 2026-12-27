package com.example.hg630

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class DeviceAdapter(
    private val onToggle: (Device, Boolean) -> Unit,
    private val onTimer: (Device) -> Unit,
    private val onRename: (Device) -> Unit,
    private val onDetails: (Device) -> Unit
) : RecyclerView.Adapter<DeviceAdapter.VH>() {

    private var items: List<Pair<Device, Boolean>> = emptyList()

    fun submit(list: List<Pair<Device, Boolean>>) {
        items = list
        notifyDataSetChanged()
    }

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: TextView = v.findViewById(R.id.icon)
        val name: TextView = v.findViewById(R.id.name)
        val mac: TextView = v.findViewById(R.id.mac)
        val status: TextView = v.findViewById(R.id.status)
        val renameBtn: Button = v.findViewById(R.id.btnRename)
        val detailsBtn: Button = v.findViewById(R.id.btnDetails)
        val timerBtn: Button = v.findViewById(R.id.btnTimer)
        val toggleBtn: Button = v.findViewById(R.id.btnToggle)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_device, parent, false)
        return VH(v)
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val (d, allowed) = items[position]
        holder.name.text = Prefs.names[d.mac] ?: d.hostName.ifEmpty { d.mac }
        holder.mac.text = d.mac
        holder.icon.text = iconFor(d.hostName)
        holder.status.text = if (d.active) "● متصل" else "○ غير متصل"
        holder.status.setTextColor(if (d.active) Color.parseColor("#1f8a4c") else Color.GRAY)

        holder.renameBtn.setOnClickListener { onRename(d) }
        holder.detailsBtn.setOnClickListener { onDetails(d) }
        holder.timerBtn.setOnClickListener { onTimer(d) }
        holder.toggleBtn.text = if (allowed) "🚫 حظر" else "✅ سماح"
        holder.toggleBtn.setOnClickListener { onToggle(d, !allowed) }
    }

    private fun iconFor(host: String): String {
        val h = host.lowercase()
        return when {
            "desktop" in h || "laptop" in h -> "💻"
            "tv" in h -> "📺"
            listOf("galaxy", "a0", "a1", "a3", "a5", "s24", "oppo", "oneplus", "phone", "redmi")
                .any { it in h } -> "📱"
            else -> "📶"
        }
    }
}
