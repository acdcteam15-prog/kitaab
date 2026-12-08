package com.pdfreader.app.ui.stats

import com.pdfreader.app.ui.base.L

import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.pdfreader.app.KitaabApplication
import com.pdfreader.app.R
import com.pdfreader.app.data.model.SyncEvent
import com.pdfreader.app.data.repository.ProgressRepository
import com.pdfreader.app.databinding.ActivitySyncLogBinding
import com.pdfreader.app.databinding.ItemSyncLogBinding
import com.pdfreader.app.utils.PreferenceManager
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

/**
 * Sync History: every push, pull, conflict and error, newest first, updating live.
 * Lets you see exactly what happened between the two devices.
 */
class SyncLogActivity : com.pdfreader.app.ui.base.BaseActivity() {

    private lateinit var binding: ActivitySyncLogBinding
    private lateinit var prefs: PreferenceManager
    private lateinit var repo: ProgressRepository
    private val adapter = SyncEventAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySyncLogBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = PreferenceManager(this)
        repo  = ProgressRepository(this)
        setSupportActionBar(binding.toolbar)
        supportActionBar?.apply { title = L.t("☁ Sync History", "☁ سجل المزامنة"); setDisplayHomeAsUpEnabled(true) }

        binding.rvSyncLog.layoutManager = LinearLayoutManager(this)
        binding.rvSyncLog.adapter = adapter

        lifecycleScope.launch {
            repo.syncEventsFlow(prefs.currentUser).collectLatest { events ->
                adapter.submitList(events)
                supportActionBar?.subtitle = if (events.isEmpty()) L.t("No sync activity yet", "لا نشاط مزامنة بعد") else L.t("${events.size} events", "${events.size} حدثًا")
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.add(0, 1, 0, L.t("Sync now", "مزامنة الآن")).setIcon(android.R.drawable.ic_popup_sync)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        menu.add(0, 2, 1, L.t("Clear history", "مسح السجل"))
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            android.R.id.home -> onBackPressedDispatcher.onBackPressed()
            1 -> (application as KitaabApplication).requestSync(L.t("manual (history)", "يدوي (السجل)"))
            2 -> com.pdfreader.app.ui.base.SheetDialog.Builder(this).setTitle(L.t("Clear sync history?", "مسح سجل المزامنة؟"))
                .setPositiveButton(L.t("Clear", "مسح")) { _, _ -> lifecycleScope.launch { repo.clearSyncHistory(prefs.currentUser) } }
                .setNegativeButton(L.t("Cancel", "إلغاء"), null).show()
        }
        return true
    }
}

class SyncEventAdapter : ListAdapter<SyncEvent, SyncEventAdapter.VH>(Diff()) {

    private val sdf = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault())

    inner class VH(val b: ItemSyncLogBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(ItemSyncLogBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val e = getItem(position)
        val ctx = holder.b.root.context
        val (label, color) = when (e.type) {
            "PUSH"     -> L.t("⬆ Sent", "⬆ أُرسل")       to com.pdfreader.app.ui.base.ThemeColors.get(ctx, R.attr.kBrand)
            "PULL"     -> L.t("⬇ Received", "⬇ استُلم")   to com.pdfreader.app.ui.base.ThemeColors.get(ctx, R.attr.kSuccess)
            "CONFLICT" -> L.t("⚖ Merged", "⚖ تم الدمج")     to com.pdfreader.app.ui.base.ThemeColors.get(ctx, R.attr.kAccentDark)
            "ERROR"    -> L.t("⚠ Failed", "⚠ فشل")     to ctx.getColor(android.R.color.holo_red_light)
            else       -> L.t("↻ Sync", "↻ مزامنة")       to com.pdfreader.app.ui.base.ThemeColors.get(ctx, R.attr.kTextSecondary)
        }
        holder.b.tvSyncBookName.text = e.bookName.ifEmpty { if (e.type == "ERROR") L.t("Sync error", "خطأ مزامنة") else L.t("Library", "المكتبة") }
            .removePrefix("Emailing ").replace('_', ' ')
        holder.b.tvSyncPage.text   = e.detail
        holder.b.tvSyncStatus.text = label
        holder.b.tvSyncStatus.setTextColor(color)
        holder.b.tvSyncTime.text   = sdf.format(Date(e.time))
    }

    class Diff : DiffUtil.ItemCallback<SyncEvent>() {
        override fun areItemsTheSame(a: SyncEvent, b: SyncEvent) = a.id == b.id
        override fun areContentsTheSame(a: SyncEvent, b: SyncEvent) = a == b
    }
}
