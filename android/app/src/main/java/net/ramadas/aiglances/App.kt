package net.ramadas.aiglances

import android.app.Application
import androidx.datastore.core.DataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.ramadas.aiglances.data.AppState
import net.ramadas.aiglances.data.CredentialStore
import net.ramadas.aiglances.data.KeystoreCredentialStore
import net.ramadas.aiglances.data.ProviderId
import net.ramadas.aiglances.data.UsageError
import net.ramadas.aiglances.data.WidgetConfig
import net.ramadas.aiglances.data.createStateStore
import net.ramadas.aiglances.refresh.RefreshJobs
import net.ramadas.aiglances.refresh.RefreshPolicy
import net.ramadas.aiglances.refresh.UsageRepository
import net.ramadas.aiglances.widget.DoubleTaps
import net.ramadas.aiglances.widget.WidgetUpdater

/** Holds the few objects that live as long as the process. All are created on first use. */
class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store: DataStore<AppState> by lazy { createStateStore(this) }
    val credentials: CredentialStore by lazy { KeystoreCredentialStore(this) }
    val jobs by lazy { RefreshJobs(this) }
    val updater by lazy { WidgetUpdater(this) }
    val doubleTaps by lazy { DoubleTaps() }
    val usage by lazy { UsageRepository(store, credentials, createHttp(this), scope, isOnline = jobs::awaitOnline) }

    /** Refreshes [ids] and redraws every widget that shows them. */
    suspend fun refresh(ids: Collection<ProviderId>, force: Boolean = false) {
        if (ids.isEmpty()) return
        val before = store.data.first()
        val outcome = runCatching { usage.refresh(ids, force = force) }
        // Whatever happened, a widget that says it is being refreshed has to stop saying so.
        val state = store.data.first()
        // An answer from the server is about all of its providers, and can add or remove some.
        val all = ids.any { before.accounts[it]?.fromServer == true }
        updater.update(state, if (all) state.widgets.keys else state.widgetsWith(ids))
        outcome.getOrThrow()
        if (state.accounts.keys != before.accounts.keys) jobs.update(state)
        if (ids.any { state.usage[it]?.error == UsageError.OFFLINE } && state.widgets.isNotEmpty()) {
            jobs.refreshWhenOnline(force)
        }
    }

    /**
     * Refreshes [ids] as soon as possible, and returns once that runs. Only a job gets past what Android blocks in the
     * background. Without any connection there is nothing to wait for: the widgets say so at once.
     */
    suspend fun refreshNow(ids: Collection<ProviderId>, force: Boolean = false) {
        if (!jobs.hasNetwork || !jobs.refreshNow(ids, force)) refresh(ids, force)
    }

    /** Refreshes what the widget [id] shows, which says so until that is done. */
    suspend fun refreshWidget(id: Int) {
        val state = store.data.first()
        val providers = state.widgets[id]?.providers?.filter { it in state.accounts }.orEmpty()
        if (providers.isEmpty()) return
        updater.update(state, listOf(id), refreshing = true)
        refreshNow(providers, force = true)
    }

    /** Refreshes everything that is connected. With [force], the server reads its providers again instead of using its cache. */
    suspend fun refreshAll(force: Boolean = false) {
        var state = store.data.first()
        val ids = state.accounts.keys
        // Without any provider from the server, nothing else asks whether it has one now.
        if (state.server != null && state.accounts.values.none { it.fromServer }) {
            usage.refreshServer(force)
            accountsChanged()
            state = store.data.first()
        }
        if (force) updater.update(state, state.widgetsWith(ids), refreshing = true)
        refresh(ids, force)
    }

    /** Call after connecting or disconnecting a provider or the server. */
    suspend fun accountsChanged() {
        val state = store.data.first()
        updater.update(state, state.widgets.keys)
        jobs.update(state)
    }

    /** Also ends the demo. The server from before it then comes back, and its figures may be old. */
    suspend fun disconnectServer() {
        usage.disconnectServer()
        accountsChanged()
        if (store.data.first().server != null) refreshAll()
    }

    /** Ends the demo without touching a real server if it has already ended. */
    suspend fun leaveDemo() {
        usage.leaveDemo()
        accountsChanged()
        if (store.data.first().server != null) refreshAll()
    }

    /** Null shows the amount used instead of a percentage. */
    suspend fun setAllowance(id: ProviderId, allowance: Int?) {
        store.updateData { state ->
            val account = state.accounts[id] ?: return@updateData state
            state.copy(accounts = state.accounts + (id to account.copy(monthlyAllowance = allowance)))
        }
        refresh(listOf(id))
    }

    suspend fun saveWidget(id: Int, config: WidgetConfig) {
        val state = store.updateData { it.copy(widgets = it.widgets + (id to config)) }
        updater.update(state, setOf(id))
        jobs.update(state)
        // A provider no widget showed until now may not have been refreshed for a long time.
        val due = RefreshPolicy.due(state, jobs.isBatterySaver, System.currentTimeMillis()).intersect(config.providers.toSet())
        if (due.isNotEmpty()) scope.launch { refreshNow(due) }
    }

    /** Takes the widget off the home screen as well. */
    suspend fun deleteWidget(id: Int) {
        updater.delete(id)
        removeWidgets(listOf(id))
    }

    /** For widgets that are gone already. */
    suspend fun removeWidgets(ids: Collection<Int>) {
        jobs.update(store.updateData { it.copy(widgets = it.widgets - ids.toSet()) })
    }
}
