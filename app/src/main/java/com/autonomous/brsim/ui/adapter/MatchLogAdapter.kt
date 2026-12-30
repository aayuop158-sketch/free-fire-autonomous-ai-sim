package com.autonomous.brsim.ui.adapter

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.TextView
import com.autonomous.brsim.R
import com.autonomous.brsim.core.model.MatchRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MatchLogAdapter : BaseAdapter() {
    private val items = ArrayList<MatchRecord>()
    private val dateFmt = SimpleDateFormat("HH:mm:ss • dd/MM", Locale.US)

    fun submitList(newItems: List<MatchRecord>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): MatchRecord = items[position]
    override fun getItemId(position: Int): Long = items[position].id

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: LayoutInflater.from(parent.context)
            .inflate(R.layout.item_match_log, parent, false)

        val r = items[position]
        val tvBadge = view.findViewById<TextView>(R.id.tvMatchBadge)
        val tvTitle = view.findViewById<TextView>(R.id.tvMatchTitle)
        val tvScore = view.findViewById<TextView>(R.id.tvMatchScore)
        val tvStats = view.findViewById<TextView>(R.id.tvMatchStats)
        val tvMeta = view.findViewById<TextView>(R.id.tvMatchMeta)

        when {
            r.won -> {
                tvBadge.text = "WIN"
                tvBadge.setTextColor(Color.parseColor("#00E676"))
                tvTitle.text = "انتصار! المركز #1 من ${r.totalAgents}"
            }
            r.placement <= 3 -> {
                tvBadge.text = "#${r.placement}"
                tvBadge.setTextColor(Color.parseColor("#00F0FF"))
                tvTitle.text = "أداء متميز — المركز #${r.placement} من ${r.totalAgents}"
            }
            else -> {
                tvBadge.text = "#${r.placement}"
                tvBadge.setTextColor(Color.parseColor(if (r.eliminatedByZone) "#FFB800" else "#FF2A85"))
                val reason = if (r.eliminatedByZone) " (بسبب الزون)" else ""
                tvTitle.text = "المركز #${r.placement} من ${r.totalAgents}$reason"
            }
        }

        val deltaSign = if (r.rewardDelta >= 0f) "+" else ""
        val deltaPct = (r.rewardDelta * 100f).toInt()
        tvScore.text = "${r.score} نقطة ($deltaSign$deltaPct%)"
        tvScore.setTextColor(
            Color.parseColor(if (r.rewardDelta >= 0f) "#00E676" else "#FF5252")
        )

        tvStats.text = "إقصاء: ${r.kills}  |  ضرر: ${r.damageDealt}  |  دقة: ${r.accuracyPct}%  |  بقاء: ${r.survivalSeconds}ث"
        tvMeta.text = "الجيل #${r.generation}  •  عتاد: ${r.lootCollected}  •  ${dateFmt.format(Date(r.timestampMs))}"

        return view
    }
}
