package com.pdfreader.app.quran

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.pdfreader.app.sync.SyncKey

/**
 * Cross-device sync of the Quran progress through the app's Firebase Realtime Database, next to the books:
 *   booky/<private key>/quran = { json, at, device }      (the key: see SyncKey)
 * Push is debounced (a burst of scrolling makes one write). Pull merges with [QuranState.merge], so the
 * two phones can both be used offline and nothing is lost when they meet.
 */
object QuranSync {

    private const val TAG = "QuranSync"
    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var listener: ValueEventListener? = null
    private var listenPath: String? = null

    /** Empty for a guest and until the key is known: the Quran data then stays on this phone. */
    private fun user(ctx: Context) = SyncKey.cached(ctx).orEmpty()
    private fun device(ctx: Context): String {
        val p = ctx.getSharedPreferences("quran_sync", Context.MODE_PRIVATE)
        return p.getString("device", null) ?: java.util.UUID.randomUUID().toString().also { p.edit().putString("device", it).apply() }
    }
    private fun ref(user: String) = FirebaseDatabase.getInstance().getReference("${SyncKey.ROOT}/$user/quran")

    fun schedulePush(ctx: Context) {
        val app = ctx.applicationContext
        pending?.let { main.removeCallbacks(it) }
        pending = Runnable { pushNow(app) }.also { main.postDelayed(it, 4000) }
    }

    fun cancelPending() { pending?.let { main.removeCallbacks(it) }; pending = null }

    fun pushNow(ctx: Context) {
        val u = user(ctx); if (u.isEmpty()) return
        runCatching {
            ref(u).setValue(mapOf("json" to QuranStore.get(ctx).toJson(), "at" to ServerValue.TIMESTAMP, "device" to device(ctx)))
                .addOnFailureListener { Log.w(TAG, "push failed: ${it.message}") }
        }.onFailure { Log.w(TAG, "push error", it) }
    }

    /** Fetches once and merges; [done] gets true when something new arrived. */
    fun pull(ctx: Context, done: (Boolean) -> Unit = {}) {
        val u = user(ctx); if (u.isEmpty()) { done(false); return }
        runCatching {
            ref(u).get()
                .addOnSuccessListener { snap -> done(apply(ctx, snap)) }
                .addOnFailureListener { done(false) }
        }.onFailure { done(false) }
    }

    /** Live updates while a Quran screen is open. */
    fun listen(ctx: Context, onChange: () -> Unit) {
        val u = user(ctx); if (u.isEmpty()) return
        stopListening()
        val app = ctx.applicationContext
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) { if (apply(app, snapshot)) onChange() }
            override fun onCancelled(error: DatabaseError) { Log.w(TAG, "listen cancelled: ${error.message}") }
        }
        runCatching { ref(u).addValueEventListener(l); listener = l; listenPath = u }
    }

    fun stopListening() {
        val l = listener ?: return
        listenPath?.let { runCatching { ref(it).removeEventListener(l) } }
        listener = null; listenPath = null
    }

    private fun apply(ctx: Context, snap: DataSnapshot): Boolean {
        if (snap.child("device").getValue(String::class.java) == device(ctx)) return false   // our own write
        val store = QuranStore.get(ctx)
        val remote = store.parse(snap.child("json").getValue(String::class.java)) ?: return false
        val changed = store.mergeRemote(remote)
        // The cloud may be missing things only this phone has: send the merged copy back. Data-class
        // equality (not JSON text) so two phones never ping-pong over map ordering.
        if (store.state != remote) schedulePush(ctx)
        return changed
    }
}
