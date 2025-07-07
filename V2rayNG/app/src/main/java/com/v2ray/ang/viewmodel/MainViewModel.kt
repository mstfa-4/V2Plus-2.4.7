package com.v2ray.ang.viewmodel

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.AssetManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.ProfileItem
import com.v2ray.ang.dto.ServersCache
import com.v2ray.ang.extension.serializable
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.util.MessageUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import java.util.Collections

/**
 * Enum for managing the VPN connection state.
 */
enum class VpnState {
    DISCONNECTED,
    TESTING,
    CONNECTED
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private var serverList = MmkvManager.decodeServerList()
    var subscriptionId: String = ""
    var keywordFilter = ""
    val serversCache = mutableListOf<ServersCache>()

    // LiveData for managing VPN state, replacing the old isRunning boolean
    val vpnState by lazy { MutableLiveData<VpnState>(VpnState.DISCONNECTED) }

    val updateListAction by lazy { MutableLiveData<Int>() }
    val updateTestResultAction by lazy { MutableLiveData<String>() }

    // LiveData to signal MainActivity to start the VPN connection process
    val startVpnConnection by lazy { MutableLiveData<Boolean>() }

    private val tcpingTestScope by lazy { CoroutineScope(Dispatchers.IO) }

    // Variables for managing ping test state
    private var totalServersToTest = 0
    private var testedServerCount = 0
    private val testCompletionLock = Any()
    private var isEarlyWinnerFound = false // Flag to stop testing after finding a suitable server

    fun startListenBroadcast() {
        vpnState.value = VpnState.DISCONNECTED
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_ACTIVITY)
        ContextCompat.registerReceiver(getApplication(), mMsgReceiver, mFilter, Utils.receiverFlags())
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_REGISTER_CLIENT, "")
    }

    override fun onCleared() {
        getApplication<AngApplication>().unregisterReceiver(mMsgReceiver)
        tcpingTestScope.coroutineContext[Job]?.cancelChildren()
        SpeedtestManager.closeAllTcpSockets()
        Log.i(AppConfig.TAG, "Main ViewModel is cleared")
        super.onCleared()
    }

    fun reloadServerList() {
        serverList = MmkvManager.decodeServerList()
        updateCache()
        updateListAction.postValue(-1)
        Log.d(AppConfig.TAG, "Reloaded server list with ${serversCache.size} servers")
    }

    fun removeServer(guid: String) {
        serverList.remove(guid)
        MmkvManager.removeServer(guid)
        val index = getPosition(guid)
        if (index >= 0) {
            serversCache.removeAt(index)
        }
    }

    fun swapServer(fromPosition: Int, toPosition: Int) {
        if (subscriptionId.isEmpty()) {
            Collections.swap(serverList, fromPosition, toPosition)
        } else {
            val fromPosition2 = serverList.indexOf(serversCache[fromPosition].guid)
            val toPosition2 = serverList.indexOf(serversCache[toPosition].guid)
            Collections.swap(serverList, fromPosition2, toPosition2)
        }
        Collections.swap(serversCache, fromPosition, toPosition)
        MmkvManager.encodeServerList(serverList)
    }

    /**
     * Creates an intelligent selection configuration containing all currently filtered servers.
     */
    fun createIntelligentSelectionAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val key = AngConfigManager.createIntelligentSelection(
                getApplication<AngApplication>(),
                serversCache.map { it.guid }.toList(),
                subscriptionId
            )

            launch(Dispatchers.Main) {
                if (key.isNullOrEmpty()) {
                    getApplication<AngApplication>().toastError(R.string.toast_failure)
                } else {
                    getApplication<AngApplication>().toastSuccess(R.string.toast_success)
                    MmkvManager.setSelectServer(key)
                    reloadServerList()
                }
            }
        }
    }

    @Synchronized
    fun updateCache() {
        serversCache.clear()
        for (guid in serverList) {
            val profile = MmkvManager.decodeServerConfig(guid) ?: continue
            if (subscriptionId.isNotEmpty() && subscriptionId != profile.subscriptionId) {
                continue
            }
            if (keywordFilter.isEmpty() || profile.remarks.lowercase().contains(keywordFilter.lowercase())) {
                serversCache.add(ServersCache(guid, profile))
            }
        }
        Log.d(AppConfig.TAG, "Updated cache with ${serversCache.size} servers")
    }

    fun updateConfigViaSubAll(): Int {
        if (subscriptionId.isEmpty()) {
            return AngConfigManager.updateConfigViaSubAll()
        } else {
            val subItem = MmkvManager.decodeSubscription(subscriptionId) ?: return 0
            return AngConfigManager.updateConfigViaSub(Pair(subscriptionId, subItem))
        }
    }

    fun exportAllServer(): Int {
        val serverListCopy =
            if (subscriptionId.isEmpty() && keywordFilter.isEmpty()) {
                serverList
            } else {
                serversCache.map { it.guid }.toList()
            }
        return AngConfigManager.shareNonCustomConfigsToClipboard(
            getApplication<AngApplication>(),
            serverListCopy
        )
    }

    fun testAllTcping() {
        tcpingTestScope.coroutineContext[Job]?.cancelChildren()
        SpeedtestManager.closeAllTcpSockets()
        MmkvManager.clearAllTestDelayResults(serversCache.map { it.guid }.toList())

        val serversCopy = serversCache.toList()
        synchronized(testCompletionLock) {
            totalServersToTest = serversCopy.size
            testedServerCount = 0
            if (totalServersToTest == 0) {
                Log.d(AppConfig.TAG, "No servers to test for tcping.")
                return
            }
        }
        Log.d(AppConfig.TAG, "Starting tcping for $totalServersToTest servers.")

        for (item in serversCopy) {
            item.profile.let { outbound ->
                val serverAddress = outbound.server
                val serverPort = outbound.serverPort
                if (serverAddress != null && serverPort != null) {
                    tcpingTestScope.launch {
                        val testResult = SpeedtestManager.tcping(serverAddress, serverPort.toInt())
                        launch(Dispatchers.Main) {
                            MmkvManager.encodeServerTestDelayMillis(item.guid, testResult)
                            updateListAction.value = getPosition(item.guid)

                            var allDone = false
                            synchronized(testCompletionLock) {
                                if(totalServersToTest > 0) {
                                    testedServerCount++
                                    Log.d(AppConfig.TAG, "TCPing test completed for a server. Count: $testedServerCount/$totalServersToTest")
                                    if (testedServerCount >= totalServersToTest) {
                                        allDone = true
                                        totalServersToTest = 0
                                        testedServerCount = 0
                                    }
                                }
                            }
                            if (allDone) {
                                Log.d(AppConfig.TAG, "All TCPing tests completed. Attempting auto-selection.")
                                finalServerSelection()
                            }
                        }
                    }
                } else {
                    var allDone = false
                    synchronized(testCompletionLock) {
                         if(totalServersToTest > 0) {
                            testedServerCount++
                             Log.d(AppConfig.TAG, "Skipped TCPing for a server (null address/port). Count: $testedServerCount/$totalServersToTest")
                            if (testedServerCount >= totalServersToTest) {
                                allDone = true
                                totalServersToTest = 0
                                testedServerCount = 0
                            }
                        }
                    }
                    if (allDone) {
                        Log.d(AppConfig.TAG, "All TCPing tests (including skips) completed. Attempting auto-selection.")
                        finalServerSelection()
                    }
                }
            }
        }
    }

    /**
     * Starts the process of testing all servers via real ping.
     * This method now handles the new "TESTING" state.
     */
    fun testAllRealPing() {
        MessageUtil.sendMsg2TestService(getApplication(), AppConfig.MSG_MEASURE_CONFIG_CANCEL, "")
        MmkvManager.clearAllTestDelayResults(serversCache.map { it.guid }.toList())
        updateListAction.value = -1 // Refresh the whole list visually

        val serversCopy = serversCache.toList()
        synchronized(testCompletionLock) {
            totalServersToTest = serversCopy.size
            testedServerCount = 0
            isEarlyWinnerFound = false // Reset the flag before starting a new test
            if (totalServersToTest == 0) {
                Log.d(AppConfig.TAG, "No servers to test for real ping.")
                vpnState.postValue(VpnState.DISCONNECTED) // Revert to disconnected state
                return
            }
        }
        Log.d(AppConfig.TAG, "Starting real ping for $totalServersToTest servers.")
        vpnState.postValue(VpnState.TESTING) // Set state to TESTING
        viewModelScope.launch(Dispatchers.Default) {
            for (item in serversCopy) {
                // If a suitable server is found, stop sending more test requests
                if (isEarlyWinnerFound) break
                MessageUtil.sendMsg2TestService(getApplication(), AppConfig.MSG_MEASURE_CONFIG, item.guid)
            }
        }
    }

    /**
     * Selects the server with the lowest ping after all tests are completed (fallback).
     */
    private fun finalServerSelection() {
        val bestServerGuid = findLowestPingServer()
        if (bestServerGuid != null) {
            Log.d(AppConfig.TAG, "Final server selected: $bestServerGuid")
            MmkvManager.setSelectServer(bestServerGuid)
            updateListAction.postValue(getPosition(bestServerGuid))
            startVpnConnection.postValue(true) // Signal MainActivity to connect
        } else {
            Log.d(AppConfig.TAG, "No valid server found after testing.")
            vpnState.postValue(VpnState.DISCONNECTED) // No server found
        }
    }

    /**
     * Finds the GUID of the server with the lowest positive ping.
     */
    private fun findLowestPingServer(): String? {
        var lowestPing = Long.MAX_VALUE
        var bestServerGuid: String? = null

        for (serverCacheItem in serversCache) {
            val affInfo = MmkvManager.decodeServerAffiliationInfo(serverCacheItem.guid)
            val currentPing = affInfo?.testDelayMillis ?: Long.MAX_VALUE
            if (currentPing in 0 until lowestPing) {
                lowestPing = currentPing
                bestServerGuid = serverCacheItem.guid
            }
        }
        return bestServerGuid
    }

    fun testCurrentServerRealPing() {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_MEASURE_DELAY, "")
    }

    fun subscriptionIdChanged(id: String) {
        subscriptionId = ""
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, subscriptionId)
        reloadServerList()
    }

    fun getSubscriptions(context: Context): Pair<MutableList<String>?, MutableList<String>?> {
        return null to null
    }

    fun getPosition(guid: String): Int {
        serversCache.forEachIndexed { index, it ->
            if (it.guid == guid)
                return index
        }
        return -1
    }

    fun removeDuplicateServer(): Int {
        val serversCacheCopy = mutableListOf<Pair<String, ProfileItem>>()
        for (it in serversCache) {
            val config = MmkvManager.decodeServerConfig(it.guid) ?: continue
            serversCacheCopy.add(Pair(it.guid, config))
        }

        val deleteServer = mutableListOf<String>()
        serversCacheCopy.forEachIndexed { index, it ->
            val outbound = it.second
            serversCacheCopy.forEachIndexed { index2, it2 ->
                if (index2 > index) {
                    val outbound2 = it2.second
                    if (outbound.equals(outbound2) && !deleteServer.contains(it2.first)) {
                        deleteServer.add(it2.first)
                    }
                }
            }
        }
        for (it in deleteServer) {
            MmkvManager.removeServer(it)
        }
        return deleteServer.count()
    }

    fun removeAllServer(): Int {
        val count =
            if (subscriptionId.isEmpty() && keywordFilter.isEmpty()) {
                MmkvManager.removeAllServer()
            } else {
                val serversCopy = serversCache.toList()
                for (item in serversCopy) {
                    MmkvManager.removeServer(item.guid)
                }
                serversCache.toList().count()
            }
        serverList.clear()
        serversCache.clear()
        reloadServerList()
        return count
    }

    fun removeInvalidServer(): Int {
        var count = 0
        if (subscriptionId.isEmpty() && keywordFilter.isEmpty()) {
            count += MmkvManager.removeInvalidServer("")
        } else {
            val serversCopy = serversCache.toList()
            for (item in serversCopy) {
                count += MmkvManager.removeInvalidServer(item.guid)
            }
        }
        return count
    }

    fun sortByTestResults() {
        data class ServerDelay(var guid: String, var testDelayMillis: Long)

        val serverDelays = mutableListOf<ServerDelay>()
        val serverList = MmkvManager.decodeServerList()
        serverList.forEach { key ->
            val delay = MmkvManager.decodeServerAffiliationInfo(key)?.testDelayMillis ?: 0L
            serverDelays.add(ServerDelay(key, if (delay <= 0L) 999999 else delay))
        }
        serverDelays.sortBy { it.testDelayMillis }

        serverDelays.forEach {
            serverList.remove(it.guid)
            serverList.add(it.guid)
        }

        MmkvManager.encodeServerList(serverList)
    }

    fun initAssets(assets: AssetManager) {
        viewModelScope.launch(Dispatchers.Default) {
            SettingsManager.initAssets(getApplication<AngApplication>(), assets)
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == keywordFilter) {
            return
        }
        keywordFilter = keyword
        MmkvManager.encodeSettings(AppConfig.CACHE_KEYWORD_FILTER, keywordFilter)
        reloadServerList()
    }

    private val mMsgReceiver = object : BroadcastReceiver() {
    override fun onReceive(ctx: Context?, intent: Intent?) {
        when (intent?.getIntExtra("key", 0)) {
            AppConfig.MSG_STATE_RUNNING -> {
                vpnState.value = VpnState.CONNECTED
            }
            AppConfig.MSG_STATE_NOT_RUNNING -> {
                vpnState.value = VpnState.DISCONNECTED
            }
            AppConfig.MSG_STATE_START_SUCCESS -> {
                getApplication<AngApplication>().toastSuccess(R.string.toast_services_success)
                vpnState.value = VpnState.CONNECTED
            }
            AppConfig.MSG_STATE_START_FAILURE -> {
                getApplication<AngApplication>().toastError(R.string.toast_services_failure)
                vpnState.value = VpnState.DISCONNECTED
            }
            AppConfig.MSG_STATE_STOP_SUCCESS -> {
                vpnState.value = VpnState.DISCONNECTED
            }
            AppConfig.MSG_MEASURE_DELAY_SUCCESS -> {
                updateTestResultAction.value = intent.getStringExtra("content")
            }
            AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> {
                // اگر سرور مناسب پیدا شده باشد، نتایج بعدی نادیده گرفته می‌شوند
                if (isEarlyWinnerFound) return

                val resultPair = intent.serializable<Pair<String, Long>>("content") ?: return
                MmkvManager.encodeServerTestDelayMillis(resultPair.first, resultPair.second)
                updateListAction.value = getPosition(resultPair.first) // به‌روزرسانی UI برای این سرور

                // منطق جدید: اگر سرور پینگ معتبری داشت، بلافاصله انتخاب شود
                if (resultPair.second != -1L) {
                    isEarlyWinnerFound = true
                    Log.d(AppConfig.TAG, "First available server found: ${resultPair.first} with ping ${resultPair.second}ms")
                    // لغو تست‌های در حال انجام دیگر
                    MessageUtil.sendMsg2TestService(getApplication(), AppConfig.MSG_MEASURE_CONFIG_CANCEL, "")
                    // انتخاب این سرور
                    MmkvManager.setSelectServer(resultPair.first)
                    // ارسال سیگنال برای شروع اتصال
                    startVpnConnection.postValue(true)
                    return // توقف پردازش بیشتر
                }

                var allDone = false
                synchronized(testCompletionLock) {
                    if (totalServersToTest > 0) {
                        testedServerCount++
                        Log.d(AppConfig.TAG, "Ping test completed for a server (ping was -1). Count: $testedServerCount/$totalServersToTest")
                        if (testedServerCount >= totalServersToTest) {
                            allDone = true
                            totalServersToTest = 0
                            testedServerCount = 0
                        }
                    }
                }

                // اگر تمام سرورها تست شدند و هیچکدام پینگ معتبری نداشتند
                if (allDone) {
                    Log.d(AppConfig.TAG, "All servers tested, none had a valid ping. Connecting to the last server.")
                    val lastServerGuid = serversCache.lastOrNull()?.guid
                    if (lastServerGuid != null) {
                        MmkvManager.setSelectServer(lastServerGuid)
                        updateListAction.postValue(getPosition(lastServerGuid))
                        startVpnConnection.postValue(true) // ارسال سیگنال برای اتصال
                    } else {
                        Log.d(AppConfig.TAG, "No servers in the list to connect to.")
                        vpnState.postValue(VpnState.DISCONNECTED)
                    }
                }
            }
        }
    }
}
}
}
