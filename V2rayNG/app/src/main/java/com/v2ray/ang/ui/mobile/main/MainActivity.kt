package com.v2ray.ang.ui.mobile.main

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.helper.QRCodeScanContract
import com.v2ray.ang.ui.ActivationActivity
import com.v2ray.ang.ui.mobile.AboutActivity
import com.v2ray.ang.ui.mobile.BackupActivity
import com.v2ray.ang.ui.mobile.CheckUpdateActivity
import com.v2ray.ang.ui.mobile.LogcatActivity
import com.v2ray.ang.ui.mobile.PerAppProxyActivity
import com.v2ray.ang.ui.mobile.RoutingSettingActivity
import com.v2ray.ang.ui.mobile.SettingsActivity
import com.v2ray.ang.ui.mobile.SubSettingActivity
import com.v2ray.ang.ui.mobile.UserAssetActivity
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.ui.mobile.main.component.MainScreen
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.mobile.server.ServerGroupActivity
import com.v2ray.ang.ui.mobile.server.ServerHttpActivity
import com.v2ray.ang.ui.mobile.server.ServerHysteria2Activity
import com.v2ray.ang.ui.mobile.server.ServerMasqueActivity
import com.v2ray.ang.ui.mobile.server.ServerProxyChainActivity
import com.v2ray.ang.ui.mobile.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.mobile.server.ServerSocksActivity
import com.v2ray.ang.ui.mobile.server.ServerTrojanActivity
import com.v2ray.ang.ui.mobile.server.ServerVlessActivity
import com.v2ray.ang.ui.mobile.server.ServerVmessActivity
import com.v2ray.ang.ui.mobile.server.ServerWireguardActivity
import com.v2ray.ang.ui.WebViewDialogFragment
import com.v2ray.ang.util.Base64Util
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.launch

open class MainActivity : HelperBaseComponentActivity() {

    protected val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application)
    }

    // === V2Plus: subscription updater state ===
    private var isUpdatingServers = false

    private val qrScanner = registerForActivityResult(QRCodeScanContract()) { text ->
        if (text != null) mainViewModel.onAction(MainAction.ImportBatchConfig(text))
    }

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startV2Ray()
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val restartService = data.getBooleanExtra(
                ProfileEditorResult.EXTRA_RESTART_SERVICE, false
            )
            val selectedProfileSaved = action == ProfileEditorResult.ACTION_SAVED &&
                    data.getStringExtra(ProfileEditorResult.EXTRA_GUID) == mainViewModel.uiState.value.selectedGuid
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService || selectedProfileSaved) LauncherManager.restartService(this)
        }

    protected val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val restartService = SettingsChangeManager.consumeRestartService()
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // === V2Plus: activation gate - the app is locked until a valid license is entered ===
        if (!MmkvManager.isAppActivated()) {
            startActivity(Intent(this, ActivationActivity::class.java))
            finish()
            return
        }

        mainViewModel.onAction(MainAction.Initialize)

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
        handleRefreshIntent(intent)

        // === V2Plus: open URL from FCM notification click ===
        handleOpenUrl(intent)

        // === V2Plus: make sure the built-in subscription exists ===
        addV2PlusSubscription()

        // === V2Plus: smart-connect signals from the ViewModel ===
        lifecycleScope.launch {
            mainViewModel.connectRequests.collect { guid ->
                LogUtil.d(AppConfig.TAG, "V2Plus smart connect request for $guid")
                mainViewModel.onAction(MainAction.RefreshGroups)
                requestServiceStart()
            }
        }

        // === V2Plus: track subscription-update loading state ===
        lifecycleScope.launch {
            mainViewModel.isLoading.collect { loading ->
                if (!loading) isUpdatingServers = false
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleRefreshIntent(intent)
        // === V2Plus: open URL from FCM notification click ===
        handleOpenUrl(intent)
    }

    // === V2Plus: start behavior - stop any running service, then refresh the server list ===
    override fun onStart() {
        super.onStart()
        if (isCoreServiceRunning()) {
            LauncherManager.stopService(this)
            mainViewModel.onAction(MainAction.RefreshGroups)
        }
        updateServerList()
    }

    // === V2Plus: stop the VPN service when the app task is removed ===
    override fun onDestroy() {
        if (isCoreServiceRunning()) {
            LauncherManager.stopService(this)
        }
        super.onDestroy()
    }

    // ---------- V2Plus helpers ----------

    private fun handleOpenUrl(intent: Intent?) {
        intent?.getStringExtra("openUrl")?.let { url ->
            if (url.startsWith("http")) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Cannot open URL", e)
                }
            }
        }
    }

    /** Registers the built-in V2Plus license subscription once. */
    private fun addV2PlusSubscription() {
        val userToken = getString(R.string.user_token)
        val existingSubscriptions = MmkvManager.decodeSubscriptions()
        if (existingSubscriptions.none { it.subscription.url == userToken }) {
            val subscriptionId = Utils.getUuid()
            val subscriptionItem = SubscriptionItem(
                remarks = "$userToken Subscription",
                url = userToken,
                enabled = true
            )
            MmkvManager.encodeSubscription(subscriptionId, subscriptionItem)
            LogUtil.d(AppConfig.TAG, "Added V2Plus subscription with ID: $subscriptionId")
        } else {
            LogUtil.d(AppConfig.TAG, "V2Plus subscription already exists")
        }
    }

    /**
     * V2Plus "Refresh Servers": fetches every enabled subscription from its server
     * and rebuilds the server list (the upstream subscription updater replaces each
     * subscription's profiles, which is the modern equivalent of the V2Plus
     * remove-all + re-import flow).
     */
    private fun updateServerList() {
        if (isUpdatingServers) {
            toast("در حال به‌روزرسانی سرورها، لطفاً صبر کنید")
            return
        }
        isUpdatingServers = true
        mainViewModel.updateSubscriptionsOnly(null)
    }

    private fun isCoreServiceRunning(): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        @Suppress("DEPRECATION")
        for (service in manager.getRunningServices(Integer.MAX_VALUE)) {
            if (service.service.className == "com.v2ray.ang.service.CoreVpnService") {
                return true
            }
        }
        return false
    }

    /** Opens a V2Plus web page (drawer entries) inside the in-app WebView dialog. */
    private fun openWebViewDialog(url: String) {
        WebViewDialogFragment.newInstance(url).show(supportFragmentManager, "WebViewDialog")
    }

    // ---------- End V2Plus helpers ----------

    private fun handleRefreshIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT, false) == true) {
            intent.removeExtra(AppConfig.EXTRA_REFRESH_AFTER_IMPORT)
            mainViewModel.onAction(MainAction.RefreshGroups)
        }
    }

    @Composable
    override fun ScreenContent() {
        BackHandler { moveTaskToBack(false) }
        MainContent(mainViewModel, ::handleMainAction, ::navigateTo)
    }

    @Composable
    protected open fun MainContent(
        mainViewModel: MainViewModel,
        onAction: (MainAction) -> Unit,
        onNavigate: (MainDestination) -> Unit
    ) {
        // === V2Plus: pass the refresh + web-dialog callbacks into the screen ===
        MainScreen(
            mainViewModel = mainViewModel,
            onAction = onAction,
            onNavigate = onNavigate,
            onRefreshServers = ::updateServerList,
            onOpenWebUrl = ::openWebViewDialog
        )
    }

    private fun handleMainAction(action: MainAction) {
        when (action) {
            MainAction.ToggleService -> handleFabAction()
            MainAction.TestCurrentServer -> handleLayoutTestClick()
            MainAction.ImportQRcode -> qrScanner.launch(Unit)
            MainAction.ImportConfigLocal -> importConfigLocal()
            is MainAction.ImportManually -> importManually(action.type)
            MainAction.RestartService -> LauncherManager.restartServiceOrStart(this, ::requestServiceStart)
            MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
            MainAction.Exit -> {
                LauncherManager.stopService(this)
                finishAndRemoveTask()
            }

            is MainAction.SelectServer -> setSelectServer(action.guid)
            is MainAction.EditServer -> editServer(action.guid, action.profile)
            else -> mainViewModel.onAction(action)
        }
    }

    private fun navigateTo(destination: MainDestination) {
        val intent = when (destination) {
            MainDestination.Subscriptions -> Intent(this, SubSettingActivity::class.java)
            MainDestination.PerAppProxy -> Intent(this, PerAppProxyActivity::class.java)
            MainDestination.Routing -> Intent(this, RoutingSettingActivity::class.java)
            MainDestination.UserAssets -> Intent(this, UserAssetActivity::class.java)
            MainDestination.Settings -> Intent(this, SettingsActivity::class.java)
            MainDestination.Logcat -> Intent(this, LogcatActivity::class.java)
            MainDestination.CheckUpdate -> Intent(this, CheckUpdateActivity::class.java)
            MainDestination.BackupRestore -> Intent(this, BackupActivity::class.java)
            MainDestination.About -> Intent(this, AboutActivity::class.java)
            MainDestination.Promotion -> {
                Utils.openUri(
                    this,
                    "${Base64Util.decode(AppConfig.APP_PROMOTION_URL)}?t=${System.currentTimeMillis()}"
                )
                return
            }
        }
        settingsActivityLauncher.launch(intent)
    }

    /**
     * V2Plus smart connect: tapping the connect button while disconnected starts a
     * real-ping test over all servers and automatically connects to the first one
     * that answers (falls back to the last server when none answers).
     */
    private fun handleFabAction() {
        val state = mainViewModel.uiState.value
        when {
            state.isRunning -> LauncherManager.stopService(this)
            state.isTesting -> toast("در حال تست سرورها، لطفاً صبر کنید...")
            else -> {
                val servers = mainViewModel.serversForGroup(state.selectedGroupId).value
                if (servers.isEmpty()) {
                    toast("هیچ سروری برای تست وجود ندارد. لطفاً لیست را به‌روزرسانی کنید.")
                } else {
                    mainViewModel.testAllRealPingThenConnect()
                }
            }
        }
    }

    private fun requestServiceStart() {
        if (!com.v2ray.ang.handler.SettingsManager.isVpnMode()) {
            startV2Ray()
            return
        }
        val intent = android.net.VpnService.prepare(this)
        if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)
    }

    private fun handleLayoutTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun startV2Ray() {
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.CINNAMON_BUN
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        LauncherManager.startService(this)
    }

    private fun importManually(createConfigType: Int) {
        val intent = when (createConfigType) {
            EConfigType.POLICYGROUP.value -> Intent(this, ServerGroupActivity::class.java)
            EConfigType.PROXYCHAIN.value -> Intent(this, ServerProxyChainActivity::class.java)
            EConfigType.VMESS.value -> Intent(this, ServerVmessActivity::class.java)
            EConfigType.VLESS.value -> Intent(this, ServerVlessActivity::class.java)
            EConfigType.SHADOWSOCKS.value -> Intent(this, ServerShadowsocksActivity::class.java)
            EConfigType.SOCKS.value -> Intent(this, ServerSocksActivity::class.java)
            EConfigType.HTTP.value -> Intent(this, ServerHttpActivity::class.java)
            EConfigType.TROJAN.value -> Intent(this, ServerTrojanActivity::class.java)
            EConfigType.WIREGUARD.value -> Intent(this, ServerWireguardActivity::class.java)
            EConfigType.HYSTERIA2.value -> Intent(this, ServerHysteria2Activity::class.java)
            EConfigType.MASQUE.value -> Intent(this, ServerMasqueActivity::class.java)
            else -> Intent(this, ServerHttpActivity::class.java).apply {
                putExtra("createConfigType", createConfigType)
            }
        }.apply {
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun importConfigLocal() {
        launchFileChooser { uri ->
            if (uri == null) return@launchFileChooser
            try {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                    mainViewModel.onAction(MainAction.ImportBatchConfig(reader.readText()))
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to read content from URI", e)
            }
        }
    }

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
            EConfigType.HYSTERIA2 -> ServerHysteria2Activity::class.java
            EConfigType.MASQUE -> ServerMasqueActivity::class.java
            else -> ServerHttpActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun setSelectServer(guid: String) {
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid != selected) {
            mainViewModel.updateSelectedGuid(guid)
            LauncherManager.restartService(this)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
