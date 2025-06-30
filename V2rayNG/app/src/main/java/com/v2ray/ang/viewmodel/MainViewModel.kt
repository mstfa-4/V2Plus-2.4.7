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
import com.v2ray.ang.service.V2RayServiceManager
import com.v2ray.ang.util.MessageUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import java.util.Collections

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private var serverList = MmkvManager.decodeServerList()
    var subscriptionId: String = "" // همیشه پیش‌فرض
    var keywordFilter = ""
    val serversCache = mutableListOf<ServersCache>()
    val isRunning by lazy { MutableLiveData<Boolean>() }
    val updateListAction by lazy { MutableLiveData<Int>() }
    val updateTestResultAction by lazy { MutableLiveData<String>() }
    private val tcpingTestScope by lazy { CoroutineScope(Dispatchers.IO) }

    // Variables for managing ping test state
    private var totalServersToTest = 0
    private var testedServerCount = 0
    private val testCompletionLock = Any()
    private var fastServerFound = false
    private var bestServerGuid: String? = null
    private var lowestPing = Long.MAX_VALUE

    fun startListenBroadcast() {
        isRunning.value = false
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
                                if(totalServersToTest > 0) { // Check if we are in a testing cycle
                                    testedServerCount++
                                    Log.d(AppConfig.TAG, "TCPing test completed for a server. Count: $testedServerCount/$totalServersToTest")
                                    if (testedServerCount >= totalServersToTest) {
                                        allDone = true
                                        totalServersToTest = 0 // Reset for next potential batch test
                                        testedServerCount = 0
                                    }
                                }
                            }
                            if (allDone) {
                                Log.d(AppConfig.TAG, "All TCPing tests completed. Attempting auto-selection.")
                                // autoSelectLowestPingServer() // This method is removed
                            }
                        }
                    }
                } else {
                     // If serverAddress or serverPort is null, count it as tested to avoid deadlock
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
                        // autoSelectLowestPingServer() // This method is removed
                    }
                }
            }
        }
    }

    fun testAllRealPing() {
        MessageUtil.sendMsg2TestService(getApplication(), AppConfig.MSG_MEASURE_CONFIG_CANCEL, "")
        MmkvManager.clearAllTestDelayResults(serversCache.map { it.guid }.toList())
        updateListAction.value = -1 // Refresh the whole list visually

        // Reset our new variables
        fastServerFound = false
        bestServerGuid = null
        lowestPing = Long.MAX_VALUE

        val serversCopy = serversCache.toList()
        synchronized(testCompletionLock) { // Synchronize access to counters
            totalServersToTest = serversCopy.size
            testedServerCount = 0
            if (totalServersToTest == 0) { // No servers to test
                 Log.d(AppConfig.TAG, "No servers to test for real ping.")
                 return
            }
        }
        Log.d(AppConfig.TAG, "Starting real ping for $totalServersToTest servers.")
        viewModelScope.launch(Dispatchers.Default) {
            for (item in serversCopy) {
                if (fastServerFound) break // Stop sending new test requests if a fast server is found
                MessageUtil.sendMsg2TestService(getApplication(), AppConfig.MSG_MEASURE_CONFIG, item.guid)
            }
        }
    }

    fun testAndSelectBestServer() {
        // Show a "testing" state if needed
        updateTestResultAction.postValue("Testing all servers...")

        // This will trigger the ping tests
        testAllRealPing()

        // The logic to select the best server after testing is now in the
        // MSG_MEASURE_CONFIG_SUCCESS case in the BroadcastReceiver.
    }

    fun testCurrentServerRealPing() {
        MessageUtil.sendMsg2Service(getApplication(), AppConfig.MSG_MEASURE_DELAY, "")
    }

    fun subscriptionIdChanged(id: String) {
        // همیشه به حالت پیش‌فرض بدون اشتراک
        subscriptionId = ""
        MmkvManager.encodeSettings(AppConfig.CACHE_SUBSCRIPTION_ID, subscriptionId)
        reloadServerList()
    }

    fun getSubscriptions(context: Context): Pair<MutableList<String>?, MutableList<String>?> {
        // برای مخفی کردن کامل منوی اشتراک‌ها، null برگردانید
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
                    isRunning.value = true
                }
                AppConfig.MSG_STATE_NOT_RUNNING -> {
                    isRunning.value = false
                }
                AppConfig.MSG_STATE_START_SUCCESS -> {
                    getApplication<AngApplication>().toastSuccess(R.string.toast_services_success)
                    isRunning.value = true
                }
                AppConfig.MSG_STATE_START_FAILURE -> {
                    getApplication<AngApplication>().toastError(R.string.toast_services_failure)
                    isRunning.value = false
                }
                AppConfig.MSG_STATE_STOP_SUCCESS -> {
                    isRunning.value = false
                }
                AppConfig.MSG_MEASURE_DELAY_SUCCESS -> {
                    updateTestResultAction.value = intent.getStringExtra("content")
                }
                AppConfig.MSG_MEASURE_CONFIG_SUCCESS -> {
                    if (fastServerFound) return // Stop processing if a fast server has already been connected

                    val resultPair = intent.serializable<Pair<String, Long>>("content") ?: return
                    val guid = resultPair.first
                    val delay = resultPair.second
                    MmkvManager.encodeServerTestDelayMillis(guid, delay)
                    updateListAction.value = getPosition(guid)

                    // If a server with ping under 350ms is found
                    if (delay in 0..349) {
                        fastServerFound = true
                        Log.d(AppConfig.TAG, "Fast server found: $guid with ping $delay ms. Connecting.")
                        MmkvManager.setSelectServer(guid)
                        V2RayServiceManager.startVService(getApplication())
                        // Cancel other ongoing tests
                        MessageUtil.sendMsg2TestService(getApplication(), AppConfig.MSG_MEASURE_CONFIG_CANCEL, "")
                        synchronized(testCompletionLock) {
                            totalServersToTest = 0
                            testedServerCount = 0
                        }
                        return
                    }

                    // This part runs if no server under 350ms has been found yet
                    var allDone = false
                    synchronized(testCompletionLock) {
                        if (totalServersToTest > 0) {
                            testedServerCount++
                             Log.d(AppConfig.TAG, "Ping test completed for a server. Count: $testedServerCount/$totalServersToTest")
                            if (delay >= 0 && delay < lowestPing) {
                                lowestPing = delay
                                bestServerGuid = guid
                            }

                            if (testedServerCount >= totalServersToTest) {
                                allDone = true
                                totalServersToTest = 0
                                testedServerCount = 0
                            }
                        }
                    }

                    if (allDone) {
                        Log.d(AppConfig.TAG, "All ping tests completed. No server under 350ms found.")
                        if (bestServerGuid != null) {
                            Log.d(AppConfig.TAG, "Connecting to the fastest server: $bestServerGuid with ping $lowestPing ms.")
                            MmkvManager.setSelectServer(bestServerGuid!!)
                            V2RayServiceManager.startVService(getApplication())
                        } else {
                             Log.d(AppConfig.TAG, "No connectable server found.")
                             getApplication<AngApplication>().toastError(R.string.connection_test_fail)
                        }
                    }
                }
            }
        }
    }

    fun resetServers() {
        serverList.forEach {
            MmkvManager.removeServer(it)
        }
        serverList.clear()
        serversCache.clear()
        reloadServerList()
    }
}
