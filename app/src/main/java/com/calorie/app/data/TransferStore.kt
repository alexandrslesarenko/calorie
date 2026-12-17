package com.calorie.app.data

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import com.calorie.app.BuildConfig
import com.calorie.app.logic.Backup
import com.calorie.app.logic.Provider
import com.calorie.app.logic.Transfer
import com.calorie.app.logic.TransferPart
import com.calorie.app.logic.TransferPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a transfer changed here, for the closing message. */
data class TransferResult(
    val entries: Int, val weights: Int, val dishes: Int, val skipped: Int,
    val parts: Set<TransferPart>, val keys: Set<Provider>, val language: String?,
)

/** Packing everything of this phone for another one and taking it in on the other. */
object TransferStore {
    /** The whole state of the app here, as JSON; sealed by the server with the key of the QR code. */
    suspend fun pack(ctx: Context, withKeys: Boolean): ByteArray = withContext(Dispatchers.IO) {
        val p = TransferPayload(
            version = BuildConfig.VERSION_NAME,
            created = System.currentTimeMillis(),
            backup = BackupStore.snapshot(ctx).copy(profile = null),
            prefs = Prefs(ctx).all().mapNotNull { (k, v) -> v?.let { k to it } }.toMap(),
            keys = if (withKeys) keys(ctx) else emptyMap(),
            language = language(ctx),
        )
        Transfer.toJson(p).toByteArray(Charsets.UTF_8)
    }

    /**
     * Takes the chosen parts. replace - the diary and dishes here give way to the sender's;
     * otherwise only what is not here yet is added (as the "add" import). Settings of a chosen
     * part always become the sender's. The language is returned, not set: setting it recreates
     * the activity, which the caller does when the result has been shown.
     */
    suspend fun apply(ctx: Context, p: TransferPayload, parts: Set<TransferPart>, replace: Boolean): TransferResult = withContext(Dispatchers.IO) {
        val dao = FoodDb.get(ctx).dao()
        val journal = TransferPart.JOURNAL in parts
        val dishes = TransferPart.DISHES in parts
        val b = p.backup
        var skipped = 0
        val result = if (replace) {
            val ids = b.dishes.map { it.id }.toSet()
            val photos = if (dishes) b.photos.filterKeys { it in ids }.map { (id, jpeg) -> DishPhoto(id, jpeg) } else emptyList()
            dao.transferIn(
                journal, dishes,
                if (journal) b.entries else emptyList(), if (journal) b.weights else emptyList(), if (journal) b.targets else emptyList(),
                if (dishes) b.dishes else emptyList(), photos,
            )
            Triple(if (journal) b.entries.size else 0, if (journal) b.weights.size else 0, if (dishes) b.dishes.size else 0)
        } else {
            val m = Backup.merge(BackupStore.snapshot(ctx), b)
            dao.transferIn(
                false, false,
                if (journal) m.entries else emptyList(), if (journal) m.weights else emptyList(), if (journal) m.targets else emptyList(),
                if (dishes) m.dishes else emptyList(), if (dishes) m.photos.map { (id, jpeg) -> DishPhoto(id, jpeg) } else emptyList(),
            )
            if (journal) skipped = m.skippedEntries
            Triple(if (journal) m.entries.size else 0, if (journal) m.weights.size else 0, if (dishes) m.dishes.size else 0)
        }

        val prefs = Prefs(ctx)
        val exportWas = prefs.hcExport
        val keys = if (TransferPart.AI in parts) p.keys.keys else emptySet()
        prefs.apply(Transfer.prefsPlan(prefs.all().keys, p.prefs, parts, keys))
        keys.forEach { k -> ApiKeyStore.save(ctx, p.keys.getValue(k), k) }
        // The sender's record of what went to Health Connect stays there: here the next pass
        // sends everything again.
        if (prefs.hcExport) HealthConnectExport.owe(ctx) else if (exportWas) HealthConnectExport.forget(ctx)

        val language = p.language.takeIf { TransferPart.SETTINGS in parts }
        TransferResult(result.first, result.second, result.third, skipped, parts, keys, language)
    }

    /** The API keys stored here. */
    fun keys(ctx: Context): Map<Provider, String> =
        Provider.entries.mapNotNull { p -> ApiKeyStore.load(ctx, p)?.let { p to it } }.toMap()

    /** The app language as LocaleManager stores it; empty - the system one (always so before Android 13). */
    fun language(ctx: Context): String =
        if (Build.VERSION.SDK_INT < 33) "" else ctx.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags()

    /** true - the language changed, and the system recreates the activity by itself. */
    fun setLanguage(ctx: Context, tags: String): Boolean {
        if (Build.VERSION.SDK_INT < 33 || language(ctx) == tags) return false
        ctx.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(tags)
        return true
    }
}
