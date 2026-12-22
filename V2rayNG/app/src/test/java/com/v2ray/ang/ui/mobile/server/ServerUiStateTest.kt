package com.v2ray.ang.ui.mobile.server

import androidx.compose.runtime.saveable.SaverScope
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.NetworkType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ServerUiStateTest {
    @Test
    fun saverRestoresUnfinishedAndTemporarilyHiddenFields() {
        val state = ServerUiState.fromProfileItem(ProfileItem.create(EConfigType.VLESS)).apply {
            mtu = ""
            kcpMtu = "12"
            kcpTti = ""
            publicKeyReality = "unfinished-public-key"
            xdriveService = "draft-service"
            xdriveSecrets = "unfinished-secret"
            xdriveExtra = "unfinished-extra"
            browserDialerMode = "draft-mode"
            network = NetworkType.TCP.type
        }

        assertNull(state.toProfileItem(ProfileItem.create(EConfigType.VLESS)).xdriveSecrets)

        val saved = with(ServerUiState.Saver) {
            SaverScope { true }.save(state)
        }
        val restored = ServerUiState.Saver.restore(requireNotNull(saved))

        assertEquals("", restored?.mtu)
        assertEquals("12", restored?.kcpMtu)
        assertEquals("", restored?.kcpTti)
        assertEquals("unfinished-public-key", restored?.publicKeyReality)
        assertEquals("draft-service", restored?.xdriveService)
        assertEquals("unfinished-secret", restored?.xdriveSecrets)
        assertEquals("unfinished-extra", restored?.xdriveExtra)
        assertEquals("draft-mode", restored?.browserDialerMode)
    }
}
